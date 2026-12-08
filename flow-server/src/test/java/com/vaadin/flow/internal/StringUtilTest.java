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
package com.vaadin.flow.internal;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StringUtilTest {

    @Test
    void commentRemoval_handlesCommentsCorrectly() {
        String singleLineBlock = StringUtil
                .removeComments("return html'/* single line block comment*/';");

        assertEquals("return html'';", singleLineBlock);

        String blockComment = StringUtil
                .removeComments("return html'/* block with new lines\n"
                        + "* still in my/their block */';");
        assertEquals("return html'';", blockComment);

        String newLineSingleBlock = StringUtil
                .removeComments("return html'/* not here \n*/';");
        assertEquals("return html'';", newLineSingleBlock);

        String noComments = "<vaadin-text-field label=\"Nats Url(s)\" placeholder=\"nats://server:port\" id=\"natsUrlTxt\" style=\"width:100%\"></vaadin-text-field>`";
        assertEquals(noComments, StringUtil.removeComments(noComments));

        String lineComment = StringUtil
                .removeComments("return html'// this line comment\n';");
        assertEquals("return html'\n';", lineComment);

        String mixedComments = StringUtil.removeComments(
                "return html'/* not here \n*/\nCode;// neither this\n"
                        + "/* this should // be fine\n* to remove / */';");
        assertEquals("return html'\nCode;\n';", mixedComments);
    }

    @Test
    void commentRemoval_emojiInString_removalDoesnotThrowResultIsTheSame() {
        String initialTemplate = "import { html } from '@polymer/polymer/lib/utils/html-tag.js';\n"
                + "class EmployeeForm extends PolymerElement {\n"
                + "  static get template() {\n" + "    return html`\n"
                + "   <div style=\"width: 100%; height: 100%;\" class=\"scroll-div\"> \n"
                + "    <iron-pages selected=\"[[page]]\"> \n" + "     <page>\n"
                + "🚧 Training: Coming soon 🚧\n" + "</page> \n"
                + "    </iron-pages> \n" + "   </div> \n" + "`;\n" + "  }\n"
                + "\n";
        String template = StringUtil.removeComments(initialTemplate);
        assertEquals(initialTemplate, template);
    }

    @Test
    void removeComments_commentsWithAsterisksInside_commentIsRemoved() {
        String result = StringUtil.removeComments("/* comment **/ ;");
        assertEquals(" ;", result);
    }

    @Test
    void removeJsComments_handlesApostropheAsInString() {
        String httpImport = "import 'http://localhost:56445/files/transformed/@vaadin/vaadin-text-field/vaadin-text-field.js';";

        assertEquals(httpImport, StringUtil.removeComments(httpImport, true),
                "Nothing shoiuld be removed for import");

        String result = StringUtil.removeComments("/* comment **/ ;", true);
        assertEquals(" ;", result);

        String singleLineBlock = StringUtil.removeComments(
                "return html`/* single line block comment*/`;", true);

        assertEquals("return html``;", singleLineBlock);

        String blockComment = StringUtil
                .removeComments("return html`/* block with new lines\n"
                        + "* still in my/their block */`;", true);
        assertEquals("return html``;", blockComment);

        String newLineSingleBlock = StringUtil
                .removeComments("return html`/* not here \n*/`;", true);
        assertEquals("return html``;", newLineSingleBlock);

        String noComments = "<vaadin-text-field label=\"Nats Url(s)\" placeholder=\"nats://server:port\" id=\"natsUrlTxt\" style=\"width:100%\"></vaadin-text-field>`";
        assertEquals(noComments, StringUtil.removeComments(noComments, true));

        String lineComment = StringUtil
                .removeComments("return html`// this line comment\n`;", true);
        assertEquals("return html`\n`;", lineComment);

        String mixedComments = StringUtil.removeComments(
                "return html`/* not here \n*/\nCode;// neither this\n"
                        + "/* this should // be fine\n* to remove / */`;",
                true);
        assertEquals("return html`\nCode;\n`;", mixedComments);
    }

    @Test
    void stripSuffix() {
        assertEquals("foo", StringUtil.stripSuffix("foo", "bar"));
        assertEquals("foo", StringUtil.stripSuffix("foobar", "bar"));
        assertEquals("foobar", StringUtil.stripSuffix("foobarbar", "bar"));
        assertEquals("", StringUtil.stripSuffix("", "bar"));
    }

    static Stream<Arguments> javaScript() {
        return Stream.of(Arguments.of("a // b\nc", "a     \nc"),
                Arguments.of("a /* b\n */ c", "a     \n    c"),
                Arguments.of("a /* 'b", "a      "),
                Arguments.of("a('b', \"c\")", "a(' ', \" \")"),
                Arguments.of("'a // b' + c", "'      ' + c"),
                Arguments.of("'a\\'b' + c", "'    ' + c"),
                Arguments.of("`a\\`b` + c", "`    ` + c"),
                // A line break ends a string that is not closed
                Arguments.of("'a\nb", "' \nb"),
                Arguments.of("`a\n${b('c')}d` + e", "` \n${b(' ')} ` + e"),
                Arguments.of("`${`${a}`}` + b", "`${`${a}`}` + b"),
                Arguments.of("`${ {a: 1}.a }` + b", "`${ {a: 1}.a }` + b"));
    }

    @ParameterizedTest
    @MethodSource("javaScript")
    void blankCommentsAndStrings_keepsOnlyCode(String code, String expected) {
        assertEquals(expected, StringUtil.blankCommentsAndStrings(code));
    }
}
