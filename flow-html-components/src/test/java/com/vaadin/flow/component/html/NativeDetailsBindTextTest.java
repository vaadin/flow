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

import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.SignalsUnitTest;
import com.vaadin.flow.signals.BindingActiveException;
import com.vaadin.flow.signals.local.ValueSignal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NativeDetailsBindTextTest extends SignalsUnitTest {

    @Test
    void bindSummaryText_updatesTextOnSignalChange() {
        NativeDetails details = new NativeDetails();
        UI.getCurrent().add(details);

        ValueSignal<String> signal = new ValueSignal<>("");
        details.bindSummaryText(signal);

        signal.set("summary-1");
        assertEquals("summary-1", details.getSummaryText());

        signal.set("summary-2");
        assertEquals("summary-2", details.getSummaryText());
    }

    @Test
    void bindSummaryText_setSummaryTextWhileBindingActive_throws() {
        NativeDetails details = new NativeDetails();
        UI.getCurrent().add(details);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        details.bindSummaryText(signal);

        assertThrows(BindingActiveException.class,
                () -> details.setSummaryText("manual"));
    }

    @Test
    void bindSummaryText_nullSignal_throwsNPE() {
        NativeDetails details = new NativeDetails();
        UI.getCurrent().add(details);

        assertThrows(NullPointerException.class,
                () -> details.bindSummaryText(null));
    }

    @Test
    void constructorWithSignal_bindsSummaryText() {
        ValueSignal<String> signal = new ValueSignal<>("initial");
        NativeDetails details = new NativeDetails(signal);
        UI.getCurrent().add(details);

        assertEquals("initial", details.getSummaryText());

        signal.set("updated");
        assertEquals("updated", details.getSummaryText());
    }

    @Test
    void constructorWithSignalAndContent_bindsSummaryTextAndSetsContent() {
        ValueSignal<String> signal = new ValueSignal<>("initial");
        Span content = new Span("content");
        NativeDetails details = new NativeDetails(signal, content);
        UI.getCurrent().add(details);

        assertEquals("initial", details.getSummaryText());
        assertEquals(content, details.getContent());

        signal.set("updated");
        assertEquals("updated", details.getSummaryText());
    }
}
