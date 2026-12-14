#!/usr/bin/env node
/**
 * Computes the semantic versioning level of the API changes a pull request
 * makes, for the +0.0.1 / +0.1.0 / +1.0.0 label of the api-diff-labeling job.
 *
 * The API is compared against the latest release of the target branch, the
 * reference version, and not against the target branch itself, so that a
 * change to API that was never released does not count as a breaking change.
 * Comparing only the pull request against the release would label it with
 * every change merged since that release, though, so both the merge base and
 * the pull request are compared against the release, and only the changes
 * found for the pull request and not for the merge base count.
 *
 * The reference version is the highest stable, beta or rc release of Flow on
 * Maven Central whose major.minor version is not above the one of the target
 * branch: the latest patch release on a maintenance branch, the latest beta or
 * rc of the version under development on main, or the latest release of the
 * previous minor version while main only has alphas. Alphas are not on Maven
 * Central and their API is not stable enough to compare against.
 *
 * Usage:
 *   node scripts/apiDiff.js modules
 *     Prints the comma separated modules to compare, for `mvn -pl`.
 *   node scripts/apiDiff.js reference-version --branch-version=<version>
 *     Prints the reference version for a branch at the given version.
 *   node scripts/apiDiff.js compare --reference=<version> --base-dir=<dir>
 *       --base-version=<version> --head-version=<version> --out=<dir>
 *     Compares the jars built in <base-dir> (the merge base) and in the
 *     current directory (the pull request) against the reference version.
 *     Writes the japicmp reports and summary.md to <out> and appends
 *     `level=<x.y.z>` to $GITHUB_OUTPUT (printed if not set).
 *
 * If a build wrote the compile classpath of a module with
 *   mvn dependency:build-classpath -Dmdep.includeScope=compile
 *       -Dmdep.outputFile=target/apidiff-classpath.txt
 * japicmp gets it as the classpath of both jars it compares, as with the
 * japicmp Maven plugin before, so that it can follow superclasses and
 * interfaces into other jars. The merge base jar is compared with the
 * classpath of the merge base build, the pull request jar with that of the
 * pull request build.
 *
 * Artifacts are downloaded from Maven Central, or from the repository that the
 * API_DIFF_MAVEN_REPOSITORY environment variable names, such as a mirror.
 */
const crypto = require('crypto');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawnSync } = require('child_process');
const { parseArgs } = require('util');

const MAVEN_REPOSITORY = (process.env.API_DIFF_MAVEN_REPOSITORY || 'https://repo1.maven.org/maven2').replace(/\/$/, '');
const JAPICMP_VERSION = '0.22.0';
// SHA-256 of japicmp-0.22.0-jar-with-dependencies.jar, whose SHA-1 matches
// the one Maven Central publishes for it
const JAPICMP_SHA256 = 'aa2a4d65323771d9b2f7702c1f33791ff4f848583d7299a8c1bf1373e5e2f64c';
const CLASSPATH_FILE = 'apidiff-classpath.txt';
// Statuses that Maven Central and its mirrors answer while overloaded or
// rate limiting, as for the Maven builds in validation.yml
const RETRIED_STATUSES = new Set([403, 429, 500, 502, 503, 504]);
// The retries of one file take at most about two minutes, as the job has
// little time left after its builds, see validation.yml
const DOWNLOAD_ATTEMPTS = 4;
const DOWNLOAD_TIMEOUT_MS = 25_000;
const DOWNLOAD_BACKOFF_MS = 2_000;
// The module whose releases decide the reference version. Every Flow release
// publishes it.
const REFERENCE_ARTIFACT = 'flow-server';

const PATCH = '0.0.1';
const MINOR = '0.1.0';
const MAJOR = '1.0.0';

function readSource(file) {
  return fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : null;
}

/**
 * Reads a tag of the project itself, not of its parent, its dependencies or
 * anything else the pom nests.
 */
function readProjectValue(pom, tag) {
  const own = pom.replace(
    /<(parent|properties|dependencyManagement|dependencies|build|profiles|reporting|repositories|pluginRepositories)>[\s\S]*?<\/\1>/g,
    ''
  );
  return own.match(new RegExp(`<${tag}>([^<]*)</${tag}>`))?.[1];
}

/**
 * Top-level modules that produce a jar and do not opt out with the
 * flow.apicmp.skip property.
 */
function findComparedModules(readSource) {
  const root = readSource('pom.xml');
  return [...root.matchAll(/<module>([^<]*)<\/module>/g)]
    .map((match) => match[1])
    .filter((module) => {
      const pom = readSource(`${module}/pom.xml`);
      return (
        pom !== null &&
        !/<packaging>pom<\/packaging>/.test(pom) &&
        !/<flow\.apicmp\.skip>true<\/flow\.apicmp\.skip>/.test(pom)
      );
    });
}

/** Sort key of a stable, beta or rc version, or null for any other version. */
function parseReleaseVersion(version) {
  const match = version.match(/^(\d+)\.(\d+)\.(\d+)(?:-(beta|rc)(\d+))?$/);
  if (!match) {
    return null;
  }
  // A beta sorts before an rc, and both before the release
  const stage = ['beta', 'rc', undefined].indexOf(match[4]);
  return [+match[1], +match[2], +match[3], stage, +(match[5] || 0)];
}

function compareKeys(a, b) {
  for (let i = 0; i < a.length; i++) {
    if (a[i] !== b[i]) {
      return a[i] - b[i];
    }
  }
  return 0;
}

/** Picks the reference version among the published versions, see the top of the file. */
function selectReferenceVersion(branchVersion, publishedVersions) {
  const [major, minor] = branchVersion.split(/[.-]/).map(Number);
  const candidates = publishedVersions
    .map((version) => ({ version, key: parseReleaseVersion(version) }))
    .filter(({ key }) => key && compareKeys(key.slice(0, 2), [major, minor]) <= 0)
    .sort((a, b) => compareKeys(a.key, b.key));
  if (!candidates.length) {
    throw new Error(`No release found for branch version ${branchVersion}`);
  }
  return candidates.at(-1).version;
}

function decodeEntities(value) {
  return value.replace(
    /&(lt|gt|quot|apos|amp);/g,
    (_, name) => ({ lt: '<', gt: '>', quot: '"', apos: "'", amp: '&' })[name]
  );
}

/**
 * Parses the elements and attributes of an XML document; japicmp reports have
 * no text content.
 *
 * Tags are found with a regular expression that ends a tag at the first `>`,
 * so it relies on japicmp always escaping `<` and `>` in attribute values,
 * which it does: a generic type is written as nested genericType elements, so
 * a type attribute only holds the erased name, and the free text of an
 * annotation value is escaped. The check against japicmp's own semantic
 * version in compare() is there to catch a report where this is not true. Only the five
 * named entities are decoded: the attributes this script reads hold Java
 * names, which never need a numeric character reference.
 */
function parseXml(xml) {
  const root = { tag: '#document', attrs: {}, children: [] };
  const stack = [root];
  for (const [, closing, tag, attrText, selfClosing] of xml.matchAll(/<(\/?)([A-Za-z][\w.-]*)([^>]*?)(\/?)>/g)) {
    if (closing) {
      stack.pop();
      continue;
    }
    const attrs = {};
    for (const [, name, value] of attrText.matchAll(/([\w:.-]+)="([^"]*)"/g)) {
      attrs[name] = decodeEntities(value);
    }
    const node = { tag, attrs, children: [] };
    stack.at(-1).children.push(node);
    if (!selfClosing) {
      stack.push(node);
    }
  }
  return root;
}

function listChildren(node, tag) {
  return node.children.filter((child) => child.tag === tag).flatMap((child) => child.children);
}

/** Names the element a change is reported for, or returns null for an element that is part of its owner. */
function describeElement(node, owner) {
  const parameters = () =>
    listChildren(node, 'parameters')
      .map((parameter) => parameter.attrs.type)
      .join(', ');
  switch (node.tag) {
    case 'class':
      return node.attrs.fullyQualifiedName;
    case 'method':
      return `${owner}#${node.attrs.name}(${parameters()})`;
    case 'constructor':
      return `${owner}#<init>(${parameters()})`;
    case 'field':
      return `${owner}#${node.attrs.name}`;
    case 'interface':
      return `${owner} implements ${node.attrs.fullyQualifiedName}`;
    case 'superclass':
      return `${owner} superclass`;
    case 'annotation':
      return `@${node.attrs.fullyQualifiedName} on ${owner}`;
    default:
      return null;
  }
}

const STATUS_TAGS = new Set(['class', 'method', 'constructor', 'field', 'interface', 'superclass']);

/**
 * Reads the level japicmp gives each type of compatibility change, which the
 * XML report does not include, with ChangeTypeLevels.java.
 */
function readChangeTypeLevels(japicmp) {
  const result = spawnSync('java', ['-cp', japicmp, path.join(__dirname, 'ChangeTypeLevels.java')], {
    encoding: 'utf8',
    stdio: ['ignore', 'pipe', 'inherit']
  });
  if (result.status !== 0) {
    throw new Error('Reading the japicmp compatibility change levels failed');
  }
  const levels = { PATCH, MINOR, MAJOR };
  return new Map(
    result.stdout
      .trim()
      .split('\n')
      .map((line) => {
        const [type, level] = line.split('=');
        if (!levels[level]) {
          throw new Error(`Unknown semantic version level in "${line}"`);
        }
        return [type, levels[level]];
      })
  );
}

/**
 * Lists the changes of a japicmp XML report as a map from a description of the
 * change to its level. A description names the element and the kind of the
 * change, but not the old and new values, so that a change to an element that
 * the merge base already changed since the release is not counted again.
 *
 * The levels are the ones japicmp uses for its semantic version: each type of
 * compatibility change has the level that changeTypeLevels gives it, and a
 * change without a compatibility change, like a new class or field, is a patch.
 */
function collectChanges(xml, changeTypeLevels) {
  const findLevel = (type) => {
    const level = changeTypeLevels.get(type);
    if (!level) {
      throw new Error(`No level known for the japicmp compatibility change ${type}`);
    }
    return level;
  };
  const changes = new Map();
  const add = (description, level) => {
    if (changes.get(description) !== MAJOR) {
      changes.set(description, level);
    }
  };
  const visit = (node, owner) => {
    const element = describeElement(node, owner) || owner;
    const status = node.attrs.changeStatus;
    const compatibilityChanges = listChildren(node, 'compatibilityChanges');
    compatibilityChanges.forEach((change) => add(`${element}: ${change.attrs.type}`, findLevel(change.attrs.type)));
    // Some changes, like a new field, have no compatibility change. A
    // modified class only reports that one of its elements changed.
    if (
      STATUS_TAGS.has(node.tag) &&
      !compatibilityChanges.length &&
      (status === 'NEW' || status === 'REMOVED' || (status === 'MODIFIED' && node.tag !== 'class'))
    ) {
      add(`${element}: ${status}`, PATCH);
    }
    // A new or removed element is one change, whatever it contains
    if (status !== 'NEW' && status !== 'REMOVED') {
      node.children.forEach((child) => visit(child, element));
    }
  };
  visit(parseXml(xml), null);
  return changes;
}

function findHighestLevel(levels) {
  return [...levels].reduce((highest, level) => (level > highest ? level : highest), PATCH);
}

/**
 * Checks the changes the script read from a japicmp report against the
 * semantic version japicmp itself writes to the HTML report of the same
 * comparison. A mismatch means that the XML parsing or the level of a change
 * type is wrong, for example after a japicmp upgrade, and so may be the label.
 * Returns a description of the mismatch, or null if the levels agree.
 */
function checkAgainstJapicmp(changes, html) {
  const japicmpLevel = html.match(/id="semver-version">\s*(\d+\.\d+\.\d+)/)?.[1];
  if (!japicmpLevel) {
    return 'The japicmp HTML report has no semantic version to check the changes against.';
  }
  // japicmp reports 0.0.0 when nothing changed
  const level = changes.size ? findHighestLevel(changes.values()) : '0.0.0';
  if (level === japicmpLevel) {
    return null;
  }
  return `The changes read from the japicmp report add up to +${level}, but japicmp reports +${japicmpLevel}. The label may be wrong.`;
}

/** The changes found against the reference for the pull request and not for the merge base. */
function findPullRequestChanges(baseChanges, headChanges) {
  return new Map([...headChanges].filter(([description]) => !baseChanges.has(description)));
}

/**
 * Fetches a URL and reads a successful response with read, and tries again
 * after a growing delay when the request or the reading times out or fails on
 * the network, or when the response has one of RETRIED_STATUSES. Returns the
 * last status, with what read returned for a successful response; throws the
 * last error if no attempt got that far.
 */
async function fetchWithRetry(
  url,
  read,
  { fetchUrl = fetch, sleep = (ms) => new Promise((r) => setTimeout(r, ms)) } = {}
) {
  for (let attempt = 1; ; attempt++) {
    let failure;
    try {
      // The timeout also covers reading the body
      const response = await fetchUrl(url, { signal: AbortSignal.timeout(DOWNLOAD_TIMEOUT_MS) });
      if (!RETRIED_STATUSES.has(response.status) || attempt === DOWNLOAD_ATTEMPTS) {
        return { status: response.status, body: response.ok ? await read(response) : null };
      }
      failure = `HTTP ${response.status}`;
    } catch (error) {
      if (attempt === DOWNLOAD_ATTEMPTS) {
        throw error;
      }
      failure = error.message;
    }
    const delay = DOWNLOAD_BACKOFF_MS * 2 ** (attempt - 1);
    console.error(`Fetching ${url} failed with ${failure}, trying again in ${delay / 1000} s`);
    await sleep(delay);
  }
}

/** Downloads a file, or returns null if the repository does not have it. */
async function download(url, file, sha256) {
  const { status, body: content } = await fetchWithRetry(url, async (response) =>
    Buffer.from(await response.arrayBuffer())
  );
  if (status === 404) {
    return null;
  }
  if (!content) {
    throw new Error(`Downloading ${url} failed with HTTP ${status}`);
  }
  if (sha256 && crypto.createHash('sha256').update(content).digest('hex') !== sha256) {
    throw new Error(`${url} does not have the expected SHA-256 checksum`);
  }
  fs.writeFileSync(file, content);
  return file;
}

function buildArtifactUrl(groupId, artifactId, version, classifier) {
  const suffix = classifier ? `-${classifier}` : '';
  return `${MAVEN_REPOSITORY}/${groupId.replace(/\./g, '/')}/${artifactId}/${version}/${artifactId}-${version}${suffix}.jar`;
}

/**
 * The classpath a build wrote for a module, see the top of the file. Without
 * it, japicmp still runs, but cannot follow the module's types into other
 * jars, so a warning is added.
 */
function readClasspath(dir, module, warnings) {
  const file = path.join(dir, module, 'target', CLASSPATH_FILE);
  const classpath = readSource(file)?.trim();
  if (!classpath) {
    warnings.push(`${file} is missing or empty, so japicmp compared ${module} without its dependencies.`);
  }
  return classpath || null;
}

function runJapicmp(japicmp, changeTypeLevels, classpath, oldJar, newJar, xmlFile, htmlFile) {
  // Classes that are still missing, such as optional dependencies of a
  // dependency, must not stop the comparison
  const args = ['-jar', japicmp, '-o', oldJar, '-n', newJar, '-m', '--ignore-missing-classes', '-x', xmlFile];
  if (classpath) {
    args.push('--old-classpath', classpath, '--new-classpath', classpath);
  }
  if (htmlFile) {
    args.push('--html-file', htmlFile);
  }
  // The text report on standard output repeats the XML report
  const result = spawnSync('java', args, { stdio: ['ignore', 'ignore', 'inherit'] });
  if (result.status !== 0) {
    throw new Error(`japicmp failed comparing ${newJar} against ${oldJar}`);
  }
  return collectChanges(fs.readFileSync(xmlFile, 'utf8'), changeTypeLevels);
}

function formatSummary(reference, results, level) {
  const lines = [`### API changes against ${reference}: +${level}`, ''];
  for (const { module, note, warnings = [], added, reverted } of results) {
    if (!note && !warnings.length && !added.size && !reverted.size) {
      continue;
    }
    lines.push(`#### ${module}`, '');
    warnings.forEach((warning) => lines.push(`> [!WARNING]\n> ${warning}`, ''));
    if (note) {
      lines.push(note, '');
    }
    if (added.size) {
      lines.push('Changes this pull request makes:', '');
      [...added].sort().forEach(([description, changeLevel]) => lines.push(`- \`${description}\` (+${changeLevel})`));
      lines.push('');
    }
    if (reverted.size) {
      lines.push(`Changes merged after ${reference} that this pull request takes back, not counted:`, '');
      [...reverted].sort().forEach(([description]) => lines.push(`- \`${description}\``));
      lines.push('');
    }
  }
  if (lines.length === 2) {
    lines.push('No API changes.');
  }
  return lines.join('\n') + '\n';
}

async function compare(options) {
  // A new directory for each run, so that no file left by an earlier run or
  // by another user is used. Kept out of the reports, which the workflow
  // uploads.
  const downloads = fs.mkdtempSync(path.join(os.tmpdir(), 'flow-api-diff-'));
  try {
    await compareModules(options, downloads);
  } finally {
    fs.rmSync(downloads, { recursive: true, force: true });
  }
}

async function compareModules(options, downloads) {
  const out = path.resolve(options.out);
  const japicmp = await download(
    buildArtifactUrl('com.github.siom79.japicmp', 'japicmp', JAPICMP_VERSION, 'jar-with-dependencies'),
    path.join(downloads, `japicmp-${JAPICMP_VERSION}.jar`),
    JAPICMP_SHA256
  );
  if (!japicmp) {
    throw new Error(`japicmp ${JAPICMP_VERSION} was not found in ${MAVEN_REPOSITORY}`);
  }
  const changeTypeLevels = readChangeTypeLevels(japicmp);

  const results = [];
  for (const module of findComparedModules(readSource)) {
    const pom = readSource(`${module}/pom.xml`);
    const artifactId = readProjectValue(pom, 'artifactId');
    // A project without a groupId of its own inherits the one of its parent
    const groupId = readProjectValue(pom, 'groupId') || pom.match(/<parent>[\s\S]*?<groupId>([^<]*)</)[1];
    const findJar = (dir, version) => {
      const file = path.join(dir, module, 'target', `${artifactId}-${version}.jar`);
      return fs.existsSync(file) ? file : null;
    };
    const headJar = findJar('.', options['head-version']);
    if (!headJar) {
      throw new Error(`${module} has not been built for version ${options['head-version']}`);
    }
    const baseJar = findJar(options['base-dir'], options['base-version']);
    // A module added after the reference release is compared against the merge base
    const referenceJar =
      (await download(
        buildArtifactUrl(groupId, artifactId, options.reference),
        path.join(downloads, `${artifactId}-${options.reference}.jar`)
      )) || baseJar;
    const reportDir = path.join(out, module);
    fs.mkdirSync(reportDir, { recursive: true });

    if (!referenceJar) {
      results.push({ module, note: 'New module.', added: new Map([[`${module}: NEW`, MINOR]]), reverted: new Map() });
      continue;
    }
    // Warnings rather than failures, so that the label is still updated
    const warnings = [];
    const baseChanges = baseJar
      ? runJapicmp(
          japicmp,
          changeTypeLevels,
          readClasspath(options['base-dir'], module, warnings),
          referenceJar,
          baseJar,
          path.join(reportDir, 'base.xml')
        )
      : new Map();
    const headHtml = path.join(reportDir, 'japicmp.html');
    const headChanges = runJapicmp(
      japicmp,
      changeTypeLevels,
      readClasspath('.', module, warnings),
      referenceJar,
      headJar,
      path.join(reportDir, 'japicmp.xml'),
      headHtml
    );
    const mismatch = checkAgainstJapicmp(headChanges, fs.readFileSync(headHtml, 'utf8'));
    if (mismatch) {
      warnings.push(mismatch);
    }
    warnings.forEach((warning) => console.log(`::warning title=API diff ${module}::${warning}`));
    results.push({
      module,
      warnings,
      note: referenceJar === baseJar ? `Not released in ${options.reference}, compared against the merge base.` : null,
      added: findPullRequestChanges(baseChanges, headChanges),
      reverted: findPullRequestChanges(headChanges, baseChanges)
    });
  }

  const level = findHighestLevel(results.flatMap(({ added }) => [...added.values()]));
  const summary = formatSummary(options.reference, results, level);
  fs.writeFileSync(path.join(out, 'summary.md'), summary);
  console.log(summary);
  const output = `level=${level}\n`;
  if (process.env.GITHUB_OUTPUT) {
    fs.appendFileSync(process.env.GITHUB_OUTPUT, output);
  } else {
    process.stdout.write(output);
  }
}

async function printReferenceVersion(branchVersion) {
  // A mirror may list the latest release a few days late. The reference is
  // then an older release, which still works: both the merge base and the
  // pull request are compared against the same one.
  const url = `${MAVEN_REPOSITORY}/com/vaadin/${REFERENCE_ARTIFACT}/maven-metadata.xml`;
  const { status, body: metadata } = await fetchWithRetry(url, (response) => response.text());
  if (metadata === null) {
    throw new Error(`Downloading ${url} failed with HTTP ${status}`);
  }
  const versions = [...metadata.matchAll(/<version>([^<]*)<\/version>/g)].map((match) => match[1]);
  console.log(selectReferenceVersion(branchVersion, versions));
}

async function main() {
  const { positionals, values } = parseArgs({
    allowPositionals: true,
    options: Object.fromEntries(
      ['branch-version', 'reference', 'base-dir', 'base-version', 'head-version', 'out'].map((name) => [
        name,
        { type: 'string' }
      ])
    )
  });
  switch (positionals[0]) {
    case 'modules':
      console.log(findComparedModules(readSource).join(','));
      break;
    case 'reference-version':
      await printReferenceVersion(values['branch-version']);
      break;
    case 'compare':
      await compare(values);
      break;
    default:
      console.error('Usage: node scripts/apiDiff.js modules | reference-version | compare, see the top of the file');
      process.exit(1);
  }
}

if (require.main === module) {
  main().catch((error) => {
    console.error(error.message);
    process.exit(1);
  });
}

module.exports = {
  findComparedModules,
  selectReferenceVersion,
  collectChanges,
  findPullRequestChanges,
  findHighestLevel,
  checkAgainstJapicmp,
  fetchWithRetry,
  readClasspath
};
