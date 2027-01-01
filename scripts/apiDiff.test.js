// Run with: node --test scripts/apiDiff.test.js
const test = require('node:test');
const assert = require('node:assert');
const {
  findComparedModules,
  selectReferenceVersion,
  collectChanges,
  findPullRequestChanges,
  checkAgainstJapicmp,
  fetchWithRetry,
  readClasspath
} = require('./apiDiff');
const fs = require('fs');
const os = require('os');
const path = require('path');

const PUBLISHED = [
  '24.10.14',
  '25.3.0-beta3',
  '25.3.0-rc2',
  '25.3.0',
  '25.3.3',
  '25.4.0-alpha2',
  '25.4.0-beta1',
  '25.4.0-rc1',
  '25.5.0-alpha1'
];

test('maintenance branch compares against its latest patch release', () => {
  assert.strictEqual(selectReferenceVersion('25.3-SNAPSHOT', PUBLISHED), '25.3.3');
});

test('branch under development compares against its latest beta or rc', () => {
  assert.strictEqual(selectReferenceVersion('25.4-SNAPSHOT', PUBLISHED), '25.4.0-rc1');
  assert.strictEqual(
    selectReferenceVersion(
      '25.4-SNAPSHOT',
      PUBLISHED.filter((v) => !v.includes('rc'))
    ),
    '25.4.0-beta1'
  );
});

test('branch with only alphas compares against the previous release', () => {
  assert.strictEqual(selectReferenceVersion('25.4-SNAPSHOT', PUBLISHED.slice(0, 6)), '25.3.3');
  assert.strictEqual(selectReferenceVersion('25.0-SNAPSHOT', PUBLISHED), '24.10.14');
});

test('a release is newer than its betas and rcs', () => {
  assert.strictEqual(selectReferenceVersion('25.4-SNAPSHOT', ['25.4.0-beta1', '25.4.0', '25.4.0-rc1']), '25.4.0');
});

test('modules without a jar or with flow.apicmp.skip are not compared', () => {
  const poms = {
    'pom.xml': '<modules><module>a</module><module>b</module><module>c</module><module>d</module></modules>',
    'a/pom.xml': '<packaging>jar</packaging>',
    'b/pom.xml': '<packaging>pom</packaging>',
    'c/pom.xml': '<properties><flow.apicmp.skip>true</flow.apicmp.skip></properties>',
    'd/pom.xml': '<artifactId>d</artifactId>'
  };
  assert.deepStrictEqual(
    findComparedModules((file) => poms[file] ?? null),
    ['a', 'd']
  );
});

const report = (...methods) => `<?xml version="1.0"?>
<japicmp>
  <classes>
    <class binaryCompatible="true" changeStatus="MODIFIED" fullyQualifiedName="com.example.Widget" sourceCompatible="true">
      <compatibilityChanges/>
      <fields/>
      <methods>${methods.join('')}</methods>
    </class>
  </classes>
</japicmp>`;
const method = (name, status, change, binaryCompatible, sourceCompatible = binaryCompatible) => `
        <method binaryCompatible="${binaryCompatible}" changeStatus="${status}" name="${name}" sourceCompatible="${sourceCompatible}">
          <compatibilityChanges>
            <compatibilityChange binaryCompatible="${binaryCompatible}" sourceCompatible="${sourceCompatible}" type="${change}"/>
          </compatibilityChanges>
          <parameters>
            <parameter changeStatus="${status}" type="java.util.Map">
              <newGenericTypes>
                <newGenericType genericWildCard="NONE" type="java.lang.String"><genericTypes/></newGenericType>
                <newGenericType genericWildCard="NONE" type="T"><genericTypes/></newGenericType>
              </newGenericTypes>
            </parameter>
          </parameters>
        </method>`;
// The levels japicmp gives the change types used here
const LEVELS = new Map([
  ['METHOD_ADDED_TO_PUBLIC_CLASS', '0.0.1'],
  ['ANNOTATION_DEPRECATED_ADDED', '0.1.0'],
  ['METHOD_ADDED_TO_INTERFACE', '0.1.0'],
  ['METHOD_REMOVED', '1.0.0']
]);
const added = (name) => method(name, 'NEW', 'METHOD_ADDED_TO_PUBLIC_CLASS', true);
const removed = (name) => method(name, 'REMOVED', 'METHOD_REMOVED', false);

test('removing a method added after the release is not a change', () => {
  const base = collectChanges(report(added('merged'), added('unreleased')), LEVELS);
  const head = collectChanges(report(added('merged')), LEVELS);
  assert.deepStrictEqual([...findPullRequestChanges(base, head)], []);
  assert.deepStrictEqual(
    [...findPullRequestChanges(head, base).keys()],
    ['com.example.Widget#unreleased(java.util.Map): METHOD_ADDED_TO_PUBLIC_CLASS']
  );
});

test('only the changes the pull request adds on top of the merge base count', () => {
  const base = collectChanges(report(added('merged')), LEVELS);
  const head = collectChanges(report(added('merged'), added('added'), removed('released')), LEVELS);
  assert.deepStrictEqual(
    [...findPullRequestChanges(base, head)],
    [
      ['com.example.Widget#added(java.util.Map): METHOD_ADDED_TO_PUBLIC_CLASS', '0.0.1'],
      ['com.example.Widget#released(java.util.Map): METHOD_REMOVED', '1.0.0']
    ]
  );
});

test('changes have the level of their type, whatever their compatibility', () => {
  const changes = collectChanges(
    report(
      method('added', 'NEW', 'METHOD_ADDED_TO_PUBLIC_CLASS', true),
      method('deprecated', 'MODIFIED', 'ANNOTATION_DEPRECATED_ADDED', true),
      method('abstract', 'NEW', 'METHOD_ADDED_TO_INTERFACE', true, false)
    ),
    LEVELS
  );
  assert.deepStrictEqual([...changes.values()], ['0.0.1', '0.1.0', '0.1.0']);
});

test('a change without a compatibility change is a patch, and a new class is one change', () => {
  const changes = collectChanges(
    `<?xml version="1.0"?>
<japicmp>
  <classes>
    <class changeStatus="NEW" fullyQualifiedName="com.example.Added">
      <compatibilityChanges/>
      <methods>${added('run')}</methods>
    </class>
    <class changeStatus="MODIFIED" fullyQualifiedName="com.example.Widget">
      <compatibilityChanges/>
      <fields>
        <field changeStatus="NEW" name="count"><compatibilityChanges/></field>
        <field changeStatus="MODIFIED" name="size"><compatibilityChanges/></field>
      </fields>
    </class>
  </classes>
</japicmp>`,
    LEVELS
  );
  assert.deepStrictEqual(
    [...changes],
    [
      ['com.example.Added: NEW', '0.0.1'],
      ['com.example.Widget#count: NEW', '0.0.1'],
      ['com.example.Widget#size: MODIFIED', '0.0.1']
    ]
  );
});

test('an escaped annotation value does not break the parsing', () => {
  // As japicmp 0.22.0 writes the value a>b <c>, escaped twice
  const annotated = `
        <method changeStatus="MODIFIED" name="annotated">
          <compatibilityChanges/>
          <annotations>
            <annotation changeStatus="MODIFIED" fullyQualifiedName="com.example.Note">
              <elements>
                <element changeStatus="MODIFIED" name="value">
                  <newElementValues>
                    <newElementValue type="String" value="a&amp;gt;b &amp;lt;c&amp;gt;"><values/></newElementValue>
                  </newElementValues>
                </element>
              </elements>
            </annotation>
          </annotations>
        </method>`;
  assert.deepStrictEqual(
    [...collectChanges(report(annotated, added('next')), LEVELS).keys()],
    ['com.example.Widget#annotated(): MODIFIED', 'com.example.Widget#next(java.util.Map): METHOD_ADDED_TO_PUBLIC_CLASS']
  );
});

test('the changes are checked against the semantic version japicmp reports', () => {
  const html = (level) => `<tr><td id="semver-version">
\t\t\t\t${level}
\t\t\t</td></tr>`;
  const changes = collectChanges(report(added('added'), removed('released')), LEVELS);
  assert.strictEqual(checkAgainstJapicmp(changes, html('1.0.0')), null);
  assert.match(checkAgainstJapicmp(changes, html('0.1.0')), /add up to \+1\.0\.0, but japicmp reports \+0\.1\.0/);
  // japicmp reports 0.0.0 when nothing changed, where the label is a patch
  assert.strictEqual(checkAgainstJapicmp(new Map(), html('0.0.0')), null);
  assert.match(checkAgainstJapicmp(new Map(), html('0.0.1')), /add up to \+0\.0\.0/);
  assert.match(checkAgainstJapicmp(changes, '<html></html>'), /no semantic version/);
});

// Answers the requests in order with the given statuses. An Error is thrown
// by the request, and the status 'broken' gives a 200 whose body fails to read.
function fakeFetch(...answers) {
  const calls = [];
  const fetchUrl = async (url, options) => {
    calls.push(options.signal instanceof AbortSignal);
    const answer = answers.shift();
    if (answer instanceof Error) {
      throw answer;
    }
    const status = answer === 'broken' ? 200 : answer;
    return {
      status,
      ok: status < 300,
      text: async () => {
        if (answer === 'broken') {
          throw new Error('terminated');
        }
        return `body ${calls.length}`;
      }
    };
  };
  const delays = [];
  return { calls, delays, options: { fetchUrl, sleep: async (ms) => delays.push(ms) } };
}
const readText = (response) => response.text();

test('a download is tried again after a rate limit, a server error or a network error', async (t) => {
  t.mock.method(console, 'error', () => {});
  const fake = fakeFetch(429, new Error('socket hang up'), 503, 200);
  assert.deepStrictEqual(await fetchWithRetry('https://repo/a.jar', readText, fake.options), {
    status: 200,
    body: 'body 4'
  });
  assert.deepStrictEqual(fake.calls, [true, true, true, true]);
  assert.deepStrictEqual(fake.delays, [2000, 4000, 8000]);
});

test('a download is tried again when reading the body fails', async (t) => {
  t.mock.method(console, 'error', () => {});
  const fake = fakeFetch('broken', 200);
  assert.deepStrictEqual(await fetchWithRetry('https://repo/a.jar', readText, fake.options), {
    status: 200,
    body: 'body 2'
  });
  assert.deepStrictEqual(fake.delays, [2000]);
});

test('a missing file is not downloaded again', async () => {
  const fake = fakeFetch(404);
  assert.deepStrictEqual(await fetchWithRetry('https://repo/a.jar', readText, fake.options), {
    status: 404,
    body: null
  });
  assert.deepStrictEqual(fake.delays, []);
});

test('a download gives up after four attempts', async (t) => {
  t.mock.method(console, 'error', () => {});
  const failing = fakeFetch(502, 502, 502, 502, 200);
  assert.deepStrictEqual(await fetchWithRetry('https://repo/a.jar', readText, failing.options), {
    status: 502,
    body: null
  });
  const throwing = fakeFetch(...[1, 2, 3, 4].map((i) => new Error(`timeout ${i}`)));
  await assert.rejects(fetchWithRetry('https://repo/a.jar', readText, throwing.options), /timeout 4/);
  const broken = fakeFetch('broken', 'broken', 'broken', 'broken');
  await assert.rejects(fetchWithRetry('https://repo/a.jar', readText, broken.options), /terminated/);
});

test('a missing or empty classpath file gives a warning', (t) => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'api-diff-test-'));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  fs.mkdirSync(path.join(dir, 'a', 'target'), { recursive: true });
  fs.writeFileSync(path.join(dir, 'a', 'target', 'apidiff-classpath.txt'), '/x.jar:/y.jar\n');
  fs.mkdirSync(path.join(dir, 'b', 'target'), { recursive: true });
  fs.writeFileSync(path.join(dir, 'b', 'target', 'apidiff-classpath.txt'), '\n');

  const warnings = [];
  assert.strictEqual(readClasspath(dir, 'a', warnings), '/x.jar:/y.jar');
  assert.deepStrictEqual(warnings, []);
  assert.strictEqual(readClasspath(dir, 'b', warnings), null);
  assert.strictEqual(readClasspath(dir, 'c', warnings), null);
  assert.strictEqual(warnings.length, 2);
  assert.match(warnings[0], /b\/target\/apidiff-classpath\.txt is missing or empty, so japicmp compared b without/);
  assert.match(warnings[1], /c\/target\/apidiff-classpath\.txt is missing or empty/);
});
