// Run with: node --test .github/scripts/check-since-only.test.mjs
import test from 'node:test';
import assert from 'node:assert';
import { execFileSync, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { onlySinceChanged } from './check-since-only.mjs';

const SCRIPT = fileURLToPath(new URL('./check-since-only.mjs', import.meta.url));

const BASE = `package com.example;

/**
 * A greeter.
 */
public class Greeter {

    /**
     * Greets.
     *
     * @return the greeting
     */
    public String greet() {
        return "hello";
    }

    public void wave() {
    }
}
`;

// Replaces the one occurrence of `from` in BASE, so a typo in a test fails
// loudly instead of comparing BASE with itself.
function edit(from, to) {
    assert.ok(BASE.includes(from), `fixture has no ${from}`);
    return BASE.replace(from, to);
}

const accepted = {
    'a tag added to an existing Javadoc': edit(
        '     * @return the greeting\n',
        '     * @return the greeting\n     * @since 25.4\n'),
    'a tag added after a new blank comment line': edit(
        ' * A greeter.\n',
        ' * A greeter.\n * \n * @since 25.4\n'),
    'a Javadoc added only to carry a tag': edit(
        '    public void wave() {',
        '    /**\n     * @since 25.4\n     */\n    public void wave() {'),
};

const rejected = {
    'a changed code line': edit('"hello"', '"bye"'),
    'a changed Javadoc sentence': edit('Greets.', 'Says hello.'),
    'a removed comment end, commenting out the code below it': edit(
        '     * @return the greeting\n     */\n',
        '     * @return the greeting\n'),
    'a comment wrapped around code': edit(
        '    public void wave() {\n    }\n',
        '    /**\n    public void wave() {\n    }\n     */\n'),
    'a tag line that ends the comment and adds code': edit(
        '     * @return the greeting\n',
        '     * @return the greeting\n     * @since 25.4 */ int x; /*\n'),
};

for (const [name, after] of Object.entries(accepted)) {
    test(`accepts ${name}`, () => {
        assert.strictEqual(onlySinceChanged(BASE, after), true);
    });
}

for (const [name, after] of Object.entries(rejected)) {
    test(`rejects ${name}`, () => {
        assert.strictEqual(onlySinceChanged(BASE, after), false);
    });
}

test('accepts a changed tag', () => {
    const tagged = edit(' * A greeter.\n', ' * A greeter.\n *\n * @since 1.0.\n');
    assert.strictEqual(onlySinceChanged(tagged, tagged.replace('1.0.', '25.4')), true);
});

test('checks the uncommitted changes of the repository it runs in', (t) => {
    const repo = fs.mkdtempSync(path.join(os.tmpdir(), 'since-only-'));
    t.after(() => fs.rmSync(repo, { recursive: true, force: true }));
    const git = (...args) => execFileSync('git', args, { cwd: repo });
    const write = (file, text) => fs.writeFileSync(path.join(repo, file), text);
    const run = () => spawnSync('node', [SCRIPT], { cwd: repo, encoding: 'utf8' });

    git('init', '-q');
    write('Greeter.java', BASE);
    write('Gone.java', BASE);
    git('add', '.');
    git('-c', 'user.name=test', '-c', 'user.email=test@example.com', 'commit', '-qm', 'base');

    write('Greeter.java', accepted['a Javadoc added only to carry a tag']);
    let result = run();
    assert.strictEqual(result.status, 0, result.stdout + result.stderr);

    write('Greeter.java', rejected['a changed code line']);
    write('New.java', BASE);
    fs.rmSync(path.join(repo, 'Gone.java'));
    result = run();
    assert.strictEqual(result.status, 1, result.stderr);
    assert.deepStrictEqual(result.stdout.trim().split('\n').sort(), [
        'Gone.java (deleted)',
        'Greeter.java',
        'New.java (new file)',
    ]);
});
