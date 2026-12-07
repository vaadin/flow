/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.server.frontend;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * Finds the dynamic imports in a piece of JavaScript whose module is a string
 * literal, such as <code>import('./addon/dyn.js')</code>, so that a build can
 * resolve the path the way it resolves the path of {@code @JsModule}.
 * <p>
 * This is a scanner, not a parser. It skips comments, strings, template
 * literals and regular expressions, so an <code>import(</code> in them is not
 * taken for one. It finds the <code>import</code> keyword, then <code>(</code>,
 * a string literal or a template literal without substitutions, then
 * <code>)</code> or <code>,</code>. An import whose module is computed is not
 * found, nor is a method named <code>import</code>.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
final class JsDynamicImports {

    /**
     * The module of a dynamic import, as written in the code.
     *
     * @param start
     *            the index of the opening quote of the literal
     * @param end
     *            the index after its closing quote
     * @param path
     *            the value of the literal
     */
    record Specifier(int start, int end, String path) {
    }

    // After these words, a slash starts a regular expression rather than a
    // division
    private static final Set<String> KEYWORDS_BEFORE_EXPRESSION = Set.of(
            "return", "typeof", "instanceof", "in", "of", "new", "delete",
            "void", "throw", "case", "do", "else", "yield", "await");

    // After these characters, a slash starts a regular expression
    private static final String PUNCTUATION_BEFORE_EXPRESSION = "(,=:[!&|?{};+-*%<>~^";

    private final String code;

    private final List<Specifier> found = new ArrayList<>();

    // The last character of code seen, a letter for a word or a value, or 0
    // at the start: tells a regular expression from a division
    private char previous;

    private @Nullable String previousWord;

    private JsDynamicImports(String code) {
        this.code = code;
    }

    /**
     * Finds the dynamic imports whose module is a literal in the given code.
     *
     * @param code
     *            the JavaScript to scan, not <code>null</code>
     * @return the modules of the imports, in the order of the code, empty when
     *         there is none
     */
    static List<Specifier> find(String code) {
        JsDynamicImports scanner = new JsDynamicImports(code);
        scanner.scanCode(0, false);
        return List.copyOf(scanner.found);
    }

    /**
     * Scans code from the given index to its end, or, inside a substitution of
     * a template literal, to the brace that closes it.
     *
     * @return the index after what was scanned
     */
    private int scanCode(int start, boolean untilClosingBrace) {
        int depth = 0;
        int index = start;
        while (index < code.length()) {
            char c = code.charAt(index);
            if (Character.isWhitespace(c)) {
                index++;
            } else if (startsComment(index)) {
                index = skipComment(index);
            } else if (c == '\'' || c == '"') {
                index = skipString(index);
                markValue();
            } else if (c == '`') {
                index = skipTemplate(index);
                markValue();
            } else if (c == '/' && startsRegularExpression()) {
                index = skipRegularExpression(index);
                markValue();
            } else if (Character.isJavaIdentifierStart(c)) {
                int end = index + 1;
                while (end < code.length()
                        && Character.isJavaIdentifierPart(code.charAt(end))) {
                    end++;
                }
                String word = code.substring(index, end);
                if ("import".equals(word) && previous != '.') {
                    findImport(end);
                }
                previous = 'a';
                previousWord = word;
                index = end;
            } else {
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    if (untilClosingBrace && depth == 0) {
                        return index + 1;
                    }
                    depth--;
                }
                previous = c;
                previousWord = null;
                index++;
            }
        }
        return index;
    }

    // Records the module of the import whose keyword ends at the given index,
    // when it is a literal. The scan goes on after the keyword, which skips
    // the literal as any other string.
    private void findImport(int afterKeyword) {
        int open = skipSpaceAndComments(afterKeyword);
        if (open >= code.length() || code.charAt(open) != '(') {
            return;
        }
        int start = skipSpaceAndComments(open + 1);
        if (start >= code.length()) {
            return;
        }
        char quote = code.charAt(start);
        int end;
        if (quote == '\'' || quote == '"') {
            end = skipString(start);
        } else if (quote == '`') {
            end = skipStaticTemplate(start);
            if (end < 0) {
                return;
            }
        } else {
            return;
        }
        if (end - start < 2 || code.charAt(end - 1) != quote) {
            return;
        }
        int after = skipSpaceAndComments(end);
        if (after < code.length()
                && (code.charAt(after) == ')' || code.charAt(after) == ',')) {
            found.add(new Specifier(start, end,
                    unescape(code.substring(start + 1, end - 1))));
        }
    }

    private boolean startsComment(int index) {
        return code.charAt(index) == '/' && index + 1 < code.length()
                && (code.charAt(index + 1) == '/'
                        || code.charAt(index + 1) == '*');
    }

    private int skipComment(int index) {
        if (code.charAt(index + 1) == '/') {
            int end = code.indexOf('\n', index);
            return end < 0 ? code.length() : end;
        }
        int end = code.indexOf("*/", index + 2);
        return end < 0 ? code.length() : end + 2;
    }

    private int skipSpaceAndComments(int start) {
        int index = start;
        while (index < code.length()) {
            if (Character.isWhitespace(code.charAt(index))) {
                index++;
            } else if (startsComment(index)) {
                index = skipComment(index);
            } else {
                break;
            }
        }
        return index;
    }

    // To after the closing quote, or to the end of the line when there is none
    private int skipString(int start) {
        char quote = code.charAt(start);
        int index = start + 1;
        while (index < code.length()) {
            char c = code.charAt(index);
            if (c == '\\') {
                index += 2;
            } else if (c == quote) {
                return index + 1;
            } else if (c == '\n') {
                return index;
            } else {
                index++;
            }
        }
        return code.length();
    }

    // To after the closing backtick of a template without substitutions, or -1
    // for one with a substitution, whose code the main scan goes through
    private int skipStaticTemplate(int start) {
        int index = start + 1;
        while (index < code.length()) {
            char c = code.charAt(index);
            if (c == '\\') {
                index += 2;
            } else if (c == '`') {
                return index + 1;
            } else if (c == '$' && index + 1 < code.length()
                    && code.charAt(index + 1) == '{') {
                return -1;
            } else {
                index++;
            }
        }
        return code.length();
    }

    // To after the closing backtick, scanning the code of each substitution
    private int skipTemplate(int start) {
        int index = start + 1;
        while (index < code.length()) {
            char c = code.charAt(index);
            if (c == '\\') {
                index += 2;
            } else if (c == '`') {
                return index + 1;
            } else if (c == '$' && index + 1 < code.length()
                    && code.charAt(index + 1) == '{') {
                index = scanCode(index + 2, true);
            } else {
                index++;
            }
        }
        return code.length();
    }

    private boolean startsRegularExpression() {
        if (previous == 0
                || PUNCTUATION_BEFORE_EXPRESSION.indexOf(previous) >= 0) {
            return true;
        }
        return previousWord != null
                && KEYWORDS_BEFORE_EXPRESSION.contains(previousWord);
    }

    // To after the flags, or to the end of the line when it is not closed
    private int skipRegularExpression(int start) {
        boolean inClass = false;
        int index = start + 1;
        while (index < code.length()) {
            char c = code.charAt(index);
            if (c == '\\') {
                index += 2;
                continue;
            }
            if (c == '\n') {
                return index;
            }
            if (c == '[') {
                inClass = true;
            } else if (c == ']') {
                inClass = false;
            } else if (c == '/' && !inClass) {
                index++;
                while (index < code.length()
                        && Character.isJavaIdentifierPart(code.charAt(index))) {
                    index++;
                }
                return index;
            }
            index++;
        }
        return code.length();
    }

    // What follows is a division, not a regular expression
    private void markValue() {
        previous = 'a';
        previousWord = null;
    }

    private static String unescape(String literal) {
        if (literal.indexOf('\\') < 0) {
            return literal;
        }
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < literal.length(); index++) {
            char c = literal.charAt(index);
            if (c == '\\' && index + 1 < literal.length()) {
                value.append(literal.charAt(++index));
            } else {
                value.append(c);
            }
        }
        return value.toString();
    }
}
