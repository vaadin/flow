#!/usr/bin/env node
// Tells whether the uncommitted changes to Java files in the working tree only
// add, change or remove Javadoc @since tags. The @since reconciliation workflow
// lets its pull request merge without a human review only when this holds.
//
//   node .github/scripts/check-since-only.mjs
//
// Exit 0 means only @since tags changed. Exit 1 means something else changed,
// and every file that did is printed. The comparison is tested by
// check-since-only.test.mjs.
//
// The check compares each changed file with its committed version after
// removing @since lines, bare ` *` lines and the Javadoc comments that are
// left empty by that from both. Looking at diff lines one by one is not
// enough: an added or removed `/**` or `*/` line looks harmless on its own but
// can turn the code that follows it into a comment.

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import { pathToFileURL } from 'node:url';

// A line that starts with `* @since` and does not end the comment is Javadoc
// whatever follows the tag: as code it would not compile.
const SINCE = /^\s*\*\s*@since\b(?!.*\*\/).*$/;
const BARE = /^\s*\*\s*$/;
const OPEN = /^\s*\/\*\*\s*$/;
const CLOSE = /^\s*\*\/\s*$/;

function normalize(text) {
    const lines = text
        .split('\n')
        .filter((line) => !SINCE.test(line) && !BARE.test(line));
    const result = [];
    for (const line of lines) {
        if (CLOSE.test(line) && result.length > 0 && OPEN.test(result.at(-1))) {
            result.pop();
        } else {
            result.push(line);
        }
    }
    return result.join('\n');
}

/**
 * Tells whether the two versions of a Java source file differ only in their
 * Javadoc {@code @since} tags and the comment lines that carry nothing but
 * such a tag.
 */
export function onlySinceChanged(before, after) {
    return normalize(before) === normalize(after);
}

function git(...args) {
    return execFileSync('git', args, { encoding: 'utf8', maxBuffer: 1 << 28 });
}

function main() {
    const unexpected = [];
    for (const file of git('ls-files', '--others', '--exclude-standard', '--', '*.java')
        .split('\n')
        .filter(Boolean)) {
        unexpected.push(`${file} (new file)`);
    }
    for (const file of git('diff', 'HEAD', '--name-only', '--', '*.java')
        .split('\n')
        .filter(Boolean)) {
        if (!fs.existsSync(file)) {
            unexpected.push(`${file} (deleted)`);
            continue;
        }
        if (!onlySinceChanged(git('show', `HEAD:${file}`), fs.readFileSync(file, 'utf8'))) {
            unexpected.push(file);
        }
    }

    if (unexpected.length > 0) {
        console.log(unexpected.join('\n'));
        process.exit(1);
    }
}

// The real path, because import.meta.url resolves symbolic links and a script
// that does not run would exit with 0, which means "merge without a review".
if (import.meta.url === pathToFileURL(fs.realpathSync(process.argv[1])).href) {
    main();
}
