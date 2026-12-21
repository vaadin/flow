/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal;

import org.junit.Assert;
import org.junit.Test;

public class StringUtilTest {

    @Test
    public void commentRemoval_handlesCommentsCorrectly() {
        String singleLineBlock = StringUtil
                .removeComments("return html'/* single line block comment*/';");

        Assert.assertEquals("return html'';", singleLineBlock);

        String blockComment = StringUtil
                .removeComments("return html'/* block with new lines\n"
                        + "* still in my/their block */';");
        Assert.assertEquals("return html'';", blockComment);

        String newLineSingleBlock = StringUtil
                .removeComments("return html'/* not here \n*/';");
        Assert.assertEquals("return html'';", newLineSingleBlock);

        String noComments = "<vaadin-text-field label=\"Nats Url(s)\" placeholder=\"nats://server:port\" id=\"natsUrlTxt\" style=\"width:100%\"></vaadin-text-field>`";
        Assert.assertEquals(noComments, StringUtil.removeComments(noComments));

        String lineComment = StringUtil
                .removeComments("return html'// this line comment\n';");
        Assert.assertEquals("return html'\n';", lineComment);

        String mixedComments = StringUtil.removeComments(
                "return html'/* not here \n*/\nCode;// neither this\n"
                        + "/* this should // be fine\n* to remove / */';");
        Assert.assertEquals("return html'\nCode;\n';", mixedComments);
    }

    @Test
    public void commentRemoval_emojiInString_removalDoesnotThrowResultIsTheSame() {
        String initialTemplate = "import { html } from '@polymer/polymer/lib/utils/html-tag.js';\n"
                + "class EmployeeForm extends PolymerElement {\n"
                + "  static get template() {\n" + "    return html`\n"
                + "   <div style=\"width: 100%; height: 100%;\" class=\"scroll-div\"> \n"
                + "    <iron-pages selected=\"[[page]]\"> \n" + "     <page>\n"
                + "🚧 Training: Coming soon 🚧\n" + "</page> \n"
                + "    </iron-pages> \n" + "   </div> \n" + "`;\n" + "  }\n"
                + "\n";
        String template = StringUtil.removeComments(initialTemplate);
        Assert.assertEquals(initialTemplate, template);
    }

    @Test
    public void removeComments_commentsWithAsterisksInside_commentIsRemoved() {
        String result = StringUtil.removeComments("/* comment **/ ;");
        Assert.assertEquals(" ;", result);
    }

    @Test
    public void removeJsComments_handlesApostropheAsInString() {
        String httpImport = "import 'http://localhost:56445/files/transformed/@vaadin/vaadin-text-field/vaadin-text-field.js';";

        Assert.assertEquals("Nothing shoiuld be removed for import", httpImport,
                StringUtil.removeComments(httpImport, true));

        String result = StringUtil.removeComments("/* comment **/ ;", true);
        Assert.assertEquals(" ;", result);

        String singleLineBlock = StringUtil.removeComments(
                "return html`/* single line block comment*/`;", true);

        Assert.assertEquals("return html``;", singleLineBlock);

        String blockComment = StringUtil
                .removeComments("return html`/* block with new lines\n"
                        + "* still in my/their block */`;", true);
        Assert.assertEquals("return html``;", blockComment);

        String newLineSingleBlock = StringUtil
                .removeComments("return html`/* not here \n*/`;", true);
        Assert.assertEquals("return html``;", newLineSingleBlock);

        String noComments = "<vaadin-text-field label=\"Nats Url(s)\" placeholder=\"nats://server:port\" id=\"natsUrlTxt\" style=\"width:100%\"></vaadin-text-field>`";
        Assert.assertEquals(noComments,
                StringUtil.removeComments(noComments, true));

        String lineComment = StringUtil
                .removeComments("return html`// this line comment\n`;", true);
        Assert.assertEquals("return html`\n`;", lineComment);

        String mixedComments = StringUtil.removeComments(
                "return html`/* not here \n*/\nCode;// neither this\n"
                        + "/* this should // be fine\n* to remove / */`;",
                true);
        Assert.assertEquals("return html`\nCode;\n`;", mixedComments);
    }

    @Test
    public void stripSuffix() {
        Assert.assertEquals("foo", StringUtil.stripSuffix("foo", "bar"));
        Assert.assertEquals("foo", StringUtil.stripSuffix("foobar", "bar"));
        Assert.assertEquals("foobar",
                StringUtil.stripSuffix("foobarbar", "bar"));
        Assert.assertEquals("", StringUtil.stripSuffix("", "bar"));
    }
}
