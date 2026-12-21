/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.html;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FieldSetTest extends ComponentTest {

    @Override
    protected void addProperties() {
        whitelistProperty("content");
        whitelistProperty("legend");
        whitelistProperty("legendText");
    }

    @Test
    void testConstructorParams() {
        FieldSet fieldset = new FieldSet("sample-legend");
        assertEquals("sample-legend", fieldset.getLegend().getText());
        assertEquals(0, fieldset.getContent().count());

        fieldset = new FieldSet(new Paragraph("sample-content"));
        assertNull(fieldset.getLegend());
        assertEquals("sample-content",
                ((Paragraph) fieldset.getContent().findFirst().get())
                        .getText());

        Paragraph content = new Paragraph("content");
        fieldset = new FieldSet("sample-legend", content);
        assertEquals("sample-legend", fieldset.getLegend().getText());
        assertEquals(content, fieldset.getContent().findFirst().get());
    }

    @Test
    void testSetLegendReplacesLegendText() {
        FieldSet fieldset = new FieldSet("legend1", new Paragraph("content"));
        assertEquals("legend1", fieldset.getLegend().getText());

        fieldset.setLegendText("legend2");
        assertEquals("legend2", fieldset.getLegend().getText());

        fieldset.setLegendText(null);
        assertNull(fieldset.getLegend());
    }

    @Test
    void testSetContentReplacesContent() {
        Paragraph content1 = new Paragraph("content1");
        Paragraph content2 = new Paragraph("content2");
        FieldSet fieldset = new FieldSet("text-legend", content1);
        assertEquals(content1, fieldset.getContent().findFirst().get());

        fieldset.remove(content1);
        fieldset.add(content2);
        assertEquals(content2, fieldset.getContent().findFirst().get());

        assertNull(content1.getElement().getParent());
    }

    @Test
    void testFieldSetLegendTextSetting() {
        String expectedText = "Test Legend";
        FieldSet fieldSet = new FieldSet(expectedText);
        assertEquals(expectedText, fieldSet.getLegend().getText(),
                "The legend text should be set correctly.");
    }
}
