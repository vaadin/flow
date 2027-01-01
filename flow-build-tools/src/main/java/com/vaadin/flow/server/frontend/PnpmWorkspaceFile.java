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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.JacksonUtils;

/**
 * Reads and writes the {@code overrides} block of a project's
 * {@code pnpm-workspace.yaml}, the location pnpm 10+ uses for dependency
 * overrides.
 * <p>
 * This file belongs to the user: it holds arbitrary pnpm settings, comments and
 * layout, and everything Flow does not manage has to survive an edit unchanged.
 * Writing the file through a YAML serializer would throw away every comment and
 * reformat the rest of the configuration, so the file is edited as text
 * instead: only the lines of the override entries Flow adds, changes or removes
 * differ afterwards. A changed entry keeps its key as written and its trailing
 * comment.
 * <p>
 * Jackson's YAML parser is still what decides what the file means. It validates
 * the file before an edit, and the edited text is parsed again and compared
 * with what was intended before it is written, so an edit that would change
 * anything else is never written.
 * <p>
 * Shapes that cannot be edited this way are left alone with a warning naming
 * the cause: losing version locking is preferable to corrupting the file. Those
 * are a file that does not hold a single YAML mapping, and an {@code overrides}
 * value that is not an indented block of entries under a plain
 * {@code overrides:} line, such as an alias, an anchor or a flow mapping
 * written with {@code {}}. See {@link #canPersist()} for what callers have to
 * do about it.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
class PnpmWorkspaceFile {

    static final String WORKSPACE_FILE = "pnpm-workspace.yaml";
    private static final String OVERRIDES = "overrides";
    private static final YAMLMapper YAML = YAMLMapper.builder().build();

    /**
     * Indentation for a new overrides block when the file has no nested block
     * to take it from, matching what pnpm itself writes.
     */
    private static final String DEFAULT_INDENT = "  ";

    private static final String DOUBLE_QUOTED = "\"(?:[^\"\\\\]|\\\\.)*\"";
    private static final String SINGLE_QUOTED = "'(?:[^']|'')*'";

    /**
     * The line that opens the overrides block: the key at the top level with
     * nothing but an optional comment after it.
     */
    private static final Pattern HEADER = Pattern
            .compile("overrides[ \\t]*:(?:[ \\t]+#.*)?[ \\t]*");

    /**
     * A {@code key: value} line of the overrides block. A plain scalar may hold
     * {@code #} and {@code :} as long as they do not start a comment or end the
     * key, which is the case after whitespace. The {@code value} group is only
     * set for a scalar Flow can replace; any other value, such as one with an
     * anchor or a flow mapping, still matches without it.
     */
    private static final Pattern ENTRY = Pattern.compile("(?<indent>[ ]+)"
            + "(?<key>" + DOUBLE_QUOTED + "|" + SINGLE_QUOTED
            + "|[^\\s#'\"&*!|>\\[\\]{},%@`?:-](?:[^\\s:]|:(?=\\S)|[ \\t]+[^\\s#:])*)"
            + "[ \\t]*:" + "(?:[ \\t]+(?<value>" + DOUBLE_QUOTED + "|"
            + SINGLE_QUOTED
            + "|[^\\s#'\"&*!|>\\[\\]{},%@`](?:\\S|[ \\t]+[^\\s#])*)"
            + "(?:[ \\t]+#.*)?|[ \\t]+\\S.*)?[ \\t]*");

    private static final Pattern COMMENT_OR_BLANK = Pattern
            .compile("[ \\t]*(?:#.*)?");

    /**
     * A top-level key whose value is a nested block, which is where the
     * indentation of a new overrides block is taken from.
     */
    private static final Pattern NESTED_BLOCK_KEY = Pattern
            .compile("[^\\s#-].*:(?:[ \\t]+#.*)?[ \\t]*");

    private static final String EDIT_CHANGES_MORE = "editing it as text would "
            + "change more than the overrides";

    /**
     * A key for checking that an entry can be added, unlikely to be in use.
     */
    private static final String PROBE_KEY = "vaadin-flow-edit-check";

    private static final Set<String> NULL_VALUES = Set.of("~", "null", "Null",
            "NULL");

    private final File file;

    /**
     * Content as found on disk, empty when there is no file.
     */
    private final String originalContent;

    /**
     * The parsed file, or {@code null} when it holds content that cannot be
     * edited safely.
     */
    private final Layout layout;

    /**
     * Why the file cannot be edited, for the warning that says so, or
     * {@code null} while it can be.
     */
    private final String unsupportedReason;

    private Map<String, String> overrides;

    PnpmWorkspaceFile(File projectRoot) throws IOException {
        this.file = new File(projectRoot, WORKSPACE_FILE);
        this.originalContent = file.isFile()
                ? Files.readString(file.toPath(), StandardCharsets.UTF_8)
                : "";
        Layout parsed;
        String reason;
        try {
            parsed = Layout.parse(originalContent);
            parsed.checkEditable();
            reason = null;
        } catch (UnsupportedContentException e) {
            log().debug("Cannot edit {}", file, e);
            parsed = null;
            reason = e.getMessage();
        }
        this.layout = parsed;
        this.unsupportedReason = reason;
        this.overrides = getOverrides();
    }

    /**
     * Returns the overrides the file held when it was read, as a flat
     * {@code key -> version} map. Entries Flow does not manage, such as a
     * nested mapping, are not included. Writing through
     * {@link #setOverrides(Map)} does not change what this returns; read a new
     * instance for that.
     */
    Map<String, String> getOverrides() {
        return layout == null ? new LinkedHashMap<>() : layout.versions();
    }

    /**
     * Tells whether {@link #save()} is able to write the overrides at all. It
     * is {@code false} for a file holding content that cannot be edited without
     * risking the user's content, including one where adding or removing an
     * entry would change anything else, in which case the overrides Flow
     * computed can never be stored. Callers have to treat that as "nothing to
     * do" rather than as a pending change, as a pending change would have them
     * redo the work on every build.
     */
    boolean canPersist() {
        return layout != null;
    }

    /**
     * Sets the overrides Flow manages, to be written by {@link #save()}.
     * Entries of the file that are not in the map are removed, unless they are
     * entries Flow does not manage, which are always kept as they are. An empty
     * map thus removes every managed entry, and the whole block once nothing
     * else is left in it.
     */
    void setOverrides(Map<String, String> overrides) {
        this.overrides = new LinkedHashMap<>(overrides);
    }

    /**
     * Writes the overrides set through {@link #setOverrides(Map)} when they
     * differ from what the file holds. When nothing but comments would be left
     * in the file, it is deleted, because an empty {@code pnpm-workspace.yaml}
     * carries no configuration.
     * <p>
     * Nothing is written when the file cannot be edited safely, as
     * {@link #canPersist()} tells, which is logged as a warning. The edited
     * text is checked again before it is written, so an edit that would not
     * parse back to the intended content is not written either.
     *
     * @return {@code true} if the file was written or deleted
     */
    boolean save() throws IOException {
        if (layout == null) {
            warnNotWritten(unsupportedReason);
            return false;
        }
        Set<String> unlockable = new LinkedHashSet<>();
        Map<String, String> expected = new LinkedHashMap<>();
        List<String> lines = layout.edit(overrides, unlockable, expected);
        if (!unlockable.isEmpty()) {
            log().warn(
                    """
                            Not locking the version of {} in {}, as the file already has an \
                            entry for it that is not a plain version and that Flow leaves \
                            untouched. Removing that entry lets Flow manage the version \
                            again.""",
                    unlockable, file);
        }
        // Only the text decides whether there is anything to write. The same
        // configuration in another layout, such as unquoted where Flow quotes,
        // is not a change: reporting one marks package.json as modified, which
        // runs a package install on every dev-mode start.
        if (lines.equals(layout.lines)) {
            return false;
        }
        String content = layout.render(lines);
        if (!layout.matchesAfterEdit(content, expected)) {
            warnNotWritten(EDIT_CHANGES_MORE);
            return false;
        }
        if (lines.stream()
                .allMatch(line -> COMMENT_OR_BLANK.matcher(line).matches())) {
            if (file.isFile()) {
                FileIOUtils.delete(file);
                return true;
            }
            return false;
        }
        Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
        return true;
    }

    private void warnNotWritten(String reason) {
        log().warn(
                """
                        Cannot write dependency overrides to {}, as {}. The file is left \
                        as it is rather than rewritten, so platform versions are not \
                        locked for transitive dependencies. Changing the file as \
                        described, or maintaining the overrides manually, locks them \
                        again.""",
                file, reason);
    }

    private static Logger log() {
        return LoggerFactory.getLogger(PnpmWorkspaceFile.class);
    }

    /**
     * Thrown while parsing a file Flow must not edit, with the cause as its
     * message, phrased to complete "Cannot write dependency overrides, as".
     */
    private static final class UnsupportedContentException extends Exception {
        UnsupportedContentException(String reason) {
            super(reason);
        }
    }

    /**
     * One entry of the overrides block, spanning the lines from {@code start}
     * up to {@code end}, exclusive; more than one when its value is a nested
     * block.
     *
     * @param version
     *            the version of an entry Flow manages, a plain
     *            {@code key: version} pair, or {@code null} for any other
     *            entry, which Flow leaves as it is
     */
    private record Entry(String key, String version, int start, int end) {
    }

    /**
     * The lines of the file and where its overrides block sits in them.
     *
     * @param header
     *            the line of the {@code overrides:} key, or {@code -1} when
     *            there is none
     * @param blockEnd
     *            the line after the last one of the overrides block
     * @param entryIndent
     *            the indentation of the block's entries, or of a new block
     */
    private record Layout(String byteOrderMark, List<String> lines,
            String lineBreak, ObjectNode document, int header, int blockEnd,
            String entryIndent, List<Entry> entries) {

        static Layout parse(String content) throws UnsupportedContentException {
            String byteOrderMark = content.startsWith("\uFEFF") ? "\uFEFF" : "";
            String text = content.substring(byteOrderMark.length());
            String lineBreak = text.contains("\r\n") ? "\r\n" : "\n";
            List<String> lines = new ArrayList<>(
                    Arrays.asList(text.split("\r?\n", -1)));
            // A final line break ends the last line rather than starting an
            // empty one, and is written back when the lines are joined.
            lines.removeLast();
            if (!text.isEmpty() && !text.endsWith("\n")) {
                lines.add(text.substring(text.lastIndexOf('\n') + 1));
            }
            ObjectNode document = readDocument(text);

            int header = -1;
            for (int index = 0; index < lines.size(); index++) {
                if (HEADER.matcher(lines.get(index)).matches()) {
                    if (header >= 0) {
                        throw unsupportedBlock();
                    }
                    header = index;
                }
            }
            JsonNode block = document.get(OVERRIDES);
            if ((block == null) != (header < 0)) {
                throw unsupportedBlock();
            }
            if (header < 0) {
                return new Layout(byteOrderMark, lines, lineBreak, document, -1,
                        -1, nestedIndent(lines), List.of());
            }
            if (!block.isObject() && !block.isNull()) {
                throw unsupportedBlock();
            }

            int blockEnd = header + 1;
            for (int index = header + 1; index < lines.size(); index++) {
                String line = lines.get(index);
                if (line.isBlank()) {
                    continue;
                }
                if (!Character.isWhitespace(line.charAt(0))) {
                    break;
                }
                blockEnd = index + 1;
            }

            String entryIndent = null;
            List<Integer> starts = new ArrayList<>();
            for (int index = header + 1; index < blockEnd; index++) {
                String line = lines.get(index);
                if (COMMENT_OR_BLANK.matcher(line).matches()) {
                    continue;
                }
                String indent = line.substring(0,
                        line.length() - line.stripLeading().length());
                if (entryIndent == null) {
                    entryIndent = indent;
                }
                if (indent.equals(entryIndent)) {
                    starts.add(index);
                } else if (!indent.startsWith(entryIndent)) {
                    throw unsupportedBlock();
                }
            }

            List<Entry> entries = new ArrayList<>();
            Set<String> keys = new LinkedHashSet<>();
            for (int position = 0; position < starts.size(); position++) {
                int start = starts.get(position);
                int end = position + 1 < starts.size()
                        ? starts.get(position + 1)
                        : blockEnd;
                // Comments after an entry belong to what follows it, so that
                // a new entry goes right after the last one.
                while (end > start + 1 && COMMENT_OR_BLANK
                        .matcher(lines.get(end - 1)).matches()) {
                    end--;
                }
                Matcher entry = ENTRY.matcher(lines.get(start));
                String key = entry.matches() ? unquote(entry.group("key"))
                        : null;
                if (key == null || !keys.add(key)) {
                    throw unsupportedBlock();
                }
                entries.add(new Entry(key,
                        managedVersion(entry.group("value"), start, end, lines),
                        start, end));
            }
            // What the lines say has to agree with what the parser read, so
            // that an edit to the lines is an edit to the entries they hold.
            Set<String> parsedKeys = block.isObject()
                    ? new LinkedHashSet<>(
                            JacksonUtils.getKeys((ObjectNode) block))
                    : Set.of();
            if (!keys.equals(parsedKeys)) {
                throw unsupportedBlock();
            }
            return new Layout(byteOrderMark, lines, lineBreak, document, header,
                    blockEnd,
                    entryIndent != null ? entryIndent : nestedIndent(lines),
                    entries);
        }

        private static ObjectNode readDocument(String text)
                throws UnsupportedContentException {
            JsonNode document;
            try {
                document = YAML.readTree(text);
            } catch (JacksonException e) {
                log().debug("Failed to parse the workspace file", e);
                throw new UnsupportedContentException(
                        "it is not a single valid YAML document, such as a "
                                + "stream of several documents separated by "
                                + "'---', or YAML with a syntax error");
            }
            if (document == null || document.isMissingNode()) {
                // Nothing but comments, or no content at all.
                return JacksonUtils.createObjectNode();
            }
            if (document instanceof ObjectNode object) {
                return object;
            }
            throw new UnsupportedContentException(
                    "its top level is not a mapping of settings");
        }

        private static UnsupportedContentException unsupportedBlock() {
            return new UnsupportedContentException(
                    "its overrides are not written as an indented block of "
                            + "'key: version' entries under a plain "
                            + "'overrides:' line, which an alias, an anchor or "
                            + "a {} mapping causes");
        }

        /**
         * The version of an entry Flow manages, or {@code null} for an entry
         * whose value is not a single-line scalar, such as a nested mapping.
         */
        private static String managedVersion(String value, int start, int end,
                List<String> lines) {
            if (value == null || NULL_VALUES.contains(value)) {
                return null;
            }
            for (int index = start + 1; index < end; index++) {
                if (!COMMENT_OR_BLANK.matcher(lines.get(index)).matches()) {
                    // A plain scalar continued on the next line.
                    return null;
                }
            }
            return unquote(value);
        }

        /**
         * The value of a scalar as written, or {@code null} for a double quoted
         * one using escapes, which are not worth decoding here.
         */
        private static String unquote(String scalar) {
            if (scalar.startsWith("\"")) {
                return scalar.contains("\\") ? null
                        : scalar.substring(1, scalar.length() - 1);
            }
            if (scalar.startsWith("'")) {
                return scalar.substring(1, scalar.length() - 1).replace("''",
                        "'");
            }
            return scalar;
        }

        /**
         * The indentation of the first nested block in the file.
         */
        private static String nestedIndent(List<String> lines) {
            for (int index = 0; index < lines.size() - 1; index++) {
                if (!NESTED_BLOCK_KEY.matcher(lines.get(index)).matches()) {
                    continue;
                }
                for (int next = index + 1; next < lines.size(); next++) {
                    String line = lines.get(next);
                    if (COMMENT_OR_BLANK.matcher(line).matches()) {
                        continue;
                    }
                    String indent = line.substring(0,
                            line.length() - line.stripLeading().length());
                    if (!indent.isEmpty() && indent.isBlank()
                            && !indent.contains("\t")) {
                        return indent;
                    }
                    break;
                }
            }
            return DEFAULT_INDENT;
        }

        /**
         * Checks that adding an entry and removing every entry Flow manages
         * both change nothing but the overrides. Not doing this up front would
         * have callers find out only when saving, after they moved overrides
         * out of package.json for the file to hold.
         */
        void checkEditable() throws UnsupportedContentException {
            Map<String, String> added = versions();
            added.put(PROBE_KEY, "0.0.0");
            for (Map<String, String> probe : List.of(added,
                    Map.<String, String> of())) {
                Map<String, String> expected = new LinkedHashMap<>();
                List<String> edited = edit(probe, new LinkedHashSet<>(),
                        expected);
                if (!matchesAfterEdit(render(edited), expected)) {
                    throw new UnsupportedContentException(EDIT_CHANGES_MORE);
                }
            }
        }

        Map<String, String> versions() {
            Map<String, String> versions = new LinkedHashMap<>();
            for (Entry entry : entries) {
                if (entry.version() != null) {
                    versions.put(entry.key(), entry.version());
                }
            }
            return versions;
        }

        /**
         * Returns the lines of the file with the given overrides merged into
         * the overrides block. Entries that keep their version are left as they
         * are; only changed versions are replaced, removed keys dropped and new
         * keys appended to the block.
         *
         * @param unlockable
         *            collects the keys Flow was asked to override but holds
         *            back from, because the user wrote that entry in a shape
         *            Flow does not manage
         * @param expected
         *            collects the versions the overrides block holds after the
         *            edit
         */
        List<String> edit(Map<String, String> wanted, Set<String> unlockable,
                Map<String, String> expected) {
            List<String> block = new ArrayList<>();
            Set<String> present = new LinkedHashSet<>();
            boolean keptEntry = false;
            int next = header + 1;
            for (Entry entry : entries) {
                block.addAll(lines.subList(next, entry.start()));
                next = entry.end();
                String version = wanted.get(entry.key());
                if (entry.version() == null) {
                    present.add(entry.key());
                    if (version != null) {
                        unlockable.add(entry.key());
                    }
                    block.addAll(lines.subList(entry.start(), entry.end()));
                    keptEntry = true;
                    continue;
                }
                if (version == null) {
                    continue;
                }
                present.add(entry.key());
                expected.put(entry.key(), version);
                keptEntry = true;
                String line = lines.get(entry.start());
                if (version.equals(entry.version())) {
                    block.add(line);
                } else {
                    Matcher matcher = ENTRY.matcher(line);
                    matcher.matches();
                    block.add(line.substring(0, matcher.start("value"))
                            + quote(version)
                            + line.substring(matcher.end("value")));
                }
                block.addAll(lines.subList(entry.start() + 1, entry.end()));
            }
            List<String> tail = header >= 0 ? lines.subList(next, blockEnd)
                    : List.of();
            if (entries.isEmpty()) {
                // Only comments, which lead into the entries to add.
                block.addAll(tail);
            }
            for (Map.Entry<String, String> override : wanted.entrySet()) {
                if (!present.contains(override.getKey())) {
                    block.add(entryIndent + quote(override.getKey()) + ": "
                            + quote(override.getValue()));
                    expected.put(override.getKey(), override.getValue());
                    keptEntry = true;
                }
            }
            if (!entries.isEmpty()) {
                block.addAll(tail);
            }

            List<String> result = new ArrayList<>();
            if (header < 0) {
                result.addAll(lines);
                if (keptEntry) {
                    result.add(OVERRIDES + ":");
                    result.addAll(block);
                }
                return result;
            }
            result.addAll(lines.subList(0, header));
            if (keptEntry) {
                result.add(lines.get(header));
                result.addAll(block);
            }
            result.addAll(lines.subList(blockEnd, lines.size()));
            return result;
        }

        /**
         * Wraps an override key or version Flow writes in double quotes.
         * Package names starting with {@code @} have to be quoted to be valid
         * YAML, and versions have to be quoted to stay strings instead of being
         * read back as numbers.
         */
        private static String quote(String value) {
            return JacksonUtils.getMapper().writeValueAsString(value);
        }

        String render(List<String> edited) {
            return edited.isEmpty() ? byteOrderMark
                    : byteOrderMark + String.join(lineBreak, edited)
                            + lineBreak;
        }

        /**
         * Tells whether the edited file holds the expected overrides and is
         * otherwise identical in content to the original one.
         */
        boolean matchesAfterEdit(String content, Map<String, String> expected) {
            Layout edited;
            try {
                edited = parse(content);
            } catch (UnsupportedContentException e) {
                return false;
            }
            ObjectNode before = document.deepCopy();
            ObjectNode after = edited.document().deepCopy();
            JsonNode blockBefore = before.remove(OVERRIDES);
            JsonNode blockAfter = after.remove(OVERRIDES);
            if (!before.equals(after) || !edited.versions().equals(expected)) {
                return false;
            }
            // Entries Flow does not manage come back with the same content.
            for (Entry entry : entries) {
                if (entry.version() == null && !blockBefore.get(entry.key())
                        .equals(blockAfter.get(entry.key()))) {
                    return false;
                }
            }
            return true;
        }
    }
}
