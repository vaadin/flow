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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeDetailsTest extends ComponentTest {
    // Actual test methods in super class

    @Override
    protected void addProperties() {
        // Properties are whitelisted because ComponentTest
        // expects to have PropertyDescriptor for each property.
        whitelistProperty("content");
        whitelistProperty("summary");
        whitelistProperty("summaryText");
        whitelistProperty("open");
    }

    @Test
    void testConstructorParams() {
        NativeDetails details = new NativeDetails("text-summary");
        assertEquals("text-summary", details.getSummaryText());
        assertNull(details.getContent());

        details = new NativeDetails(new Paragraph("text-summary"));
        assertEquals("", details.getSummaryText());
        assertEquals("text-summary",
                details.getSummary().getElement().getTextRecursively());
        assertNull(details.getContent());

        Paragraph content = new Paragraph("content");
        details = new NativeDetails("text-summary", content);
        assertEquals("text-summary", details.getSummaryText());
        assertEquals(content, details.getContent());
    }

    @Test
    void testSetSummaryReplacesSummary() {
        Paragraph summmary2 = new Paragraph("summary2");
        NativeDetails details = new NativeDetails("summary1",
                new Paragraph("content"));
        assertEquals("summary1", details.getSummaryText());

        details.setSummary(summmary2);
        assertEquals("summary2",
                details.getSummary().getElement().getTextRecursively());

        details.setSummaryText("summary3");
        assertEquals("summary3", details.getSummaryText());
    }

    @Test
    void testSetContentReplacesContent() {
        Paragraph content1 = new Paragraph("content1");
        Paragraph content2 = new Paragraph("content2");
        NativeDetails details = new NativeDetails("text-summary", content1);
        assertEquals(content1, details.getContent());
        assertTrue(content1.getParent().isPresent());
        assertFalse(content2.getParent().isPresent());

        details.setContent(content2);
        assertEquals(content2, details.getContent());
        assertTrue(content2.getParent().isPresent());
        assertFalse(content1.getParent().isPresent());
    }
}
