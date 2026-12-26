// Run with: node --test scripts/updateFrontendDependencies.test.js
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const SCRIPT = path.join(__dirname, 'update-frontend-dependencies.sh');
const DEPS = 'flow-server/src/main/resources/com/vaadin/flow/server/frontend/dependencies';

/**
 * Runs the script against a new Flow checkout on the given branch, from a
 * working directory outside that checkout. npx is stubbed to record where it
 * ran and with which arguments. Returns what the script printed and the
 * recorded npx calls of the update pass, which are the calls with -u.
 */
function runScript(branch) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'frontend-update-'));
  try {
    const repo = path.join(dir, 'repo');
    const depsFolder = path.join(repo, DEPS, 'default');
    fs.mkdirSync(depsFolder, { recursive: true });
    const git = (...args) => spawnSync('git', ['-C', repo, ...args], { encoding: 'utf8' });
    git('init', '-q', '-b', branch);
    git('-c', 'user.name=test', '-c', 'user.email=test@example.com', 'commit', '-q', '--allow-empty', '-m', 'init');

    const bin = path.join(dir, 'bin');
    const log = path.join(dir, 'npx.log');
    fs.mkdirSync(bin);
    fs.writeFileSync(path.join(bin, 'npx'), `#!/usr/bin/env bash\necho "$PWD|$*" >> "${log}"\n`, { mode: 0o755 });

    const { GITHUB_ENV, ...env } = process.env;
    const result = spawnSync('bash', [SCRIPT, repo], {
      cwd: dir,
      encoding: 'utf8',
      env: { ...env, PATH: `${bin}${path.delimiter}${process.env.PATH}` },
    });
    assert.strictEqual(result.status, 0, result.stderr);
    const calls = fs
      .readFileSync(log, 'utf8')
      .trim()
      .split('\n')
      .map((line) => {
        const [cwd, args] = line.split('|');
        return { cwd: fs.realpathSync(cwd), args };
      })
      .filter((call) => call.args.includes(' -u '));
    return { stdout: result.stdout, calls, depsFolder: fs.realpathSync(depsFolder) };
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
}

for (const [branch, target, reject] of [
  ['main', 'latest', '@babel/*'],
  ['25.0', 'minor', '@babel/*'],
  ['24.8', 'minor', '@babel/* @vaadin/common-frontend'],
  ['24.6', 'minor', '@babel/* @vaadin/common-frontend typescript'],
  ['24.5', 'minor', '@babel/* @vaadin/common-frontend typescript'],
  ['23.6', 'minor', '@babel/* @vaadin/common-frontend'],
]) {
  test(`updates the given checkout on ${branch} with its branch rules`, () => {
    const { stdout, calls, depsFolder } = runScript(branch);
    assert.match(stdout, new RegExp(`^Current branch: ${branch.replace('.', '\\.')}$`, 'm'));
    assert.deepStrictEqual(calls, [
      {
        cwd: depsFolder,
        args: `npm-check-updates@22.2.3 -u -t ${target} --cooldown 1 --reject ${reject}`,
      },
      {
        cwd: depsFolder,
        args: 'npm-check-updates@22.2.3 -u -t minor --cooldown 1 --filter @babel/*',
      },
    ]);
  });
}
