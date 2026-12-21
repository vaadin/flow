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

/**
 * Tests for {@link HtmlObject#bindData(com.vaadin.flow.signals.Signal)}.
 */
class HtmlObjectBindDataTest extends SignalsUnitTest {

    @Test
    void bindData_updatesAttributeOnSignalChange() {
        HtmlObject htmlObject = new HtmlObject();
        UI.getCurrent().add(htmlObject);

        ValueSignal<String> signal = new ValueSignal<>("");
        htmlObject.bindData(signal);

        signal.set("https://example.com/data.swf");
        assertEquals("https://example.com/data.swf",
                htmlObject.getElement().getAttribute("data"));

        signal.set("https://example.com/other.swf");
        assertEquals("https://example.com/other.swf",
                htmlObject.getElement().getAttribute("data"));
    }

    @Test
    void bindData_attachedThenDetached_stopsUpdates() {
        HtmlObject htmlObject = new HtmlObject();
        UI.getCurrent().add(htmlObject);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        htmlObject.bindData(signal);
        assertEquals("initial", htmlObject.getElement().getAttribute("data"));

        // Detach the component
        UI.getCurrent().remove(htmlObject);

        // Update value after detach – attribute should remain unchanged
        signal.set("updated");
        assertEquals("initial", htmlObject.getElement().getAttribute("data"));
    }

    @Test
    void bindData_nullSignal_throwsNPE() {
        HtmlObject htmlObject = new HtmlObject();
        UI.getCurrent().add(htmlObject);

        assertThrows(NullPointerException.class,
                () -> htmlObject.bindData(null));
    }

    @Test
    void bindData_setDataWhileBound_throwsException() {
        HtmlObject htmlObject = new HtmlObject();
        UI.getCurrent().add(htmlObject);

        ValueSignal<String> signal = new ValueSignal<>("");
        htmlObject.bindData(signal);

        assertThrows(BindingActiveException.class,
                () -> htmlObject.setData("manual"));
    }

    @Test
    void bindData_bindAgainWhileBound_throwsException() {
        HtmlObject htmlObject = new HtmlObject();
        UI.getCurrent().add(htmlObject);

        ValueSignal<String> signal = new ValueSignal<>("");
        htmlObject.bindData(signal);

        assertThrows(BindingActiveException.class,
                () -> htmlObject.bindData(new ValueSignal<>("other")));
    }
}
