// Run with: node --test .github/scripts/check-since-only.test.mjs
import test from 'node:test';
import assert from 'node:assert';
import { onlySinceChanged } from './check-since-only.mjs';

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

test('accepts a changed and a removed tag', () => {
    const tagged = edit(' * A greeter.\n', ' * A greeter.\n *\n * @since 1.0.\n');
    assert.strictEqual(onlySinceChanged(tagged, tagged.replace('1.0.', '25.4')), true);
    assert.strictEqual(onlySinceChanged(tagged, BASE), true);
});
