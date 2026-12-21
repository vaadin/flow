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

class NativeLabelBindTextTest extends SignalsUnitTest {

    @Test
    void bindText_updatesTextOnSignalChange() {
        NativeLabel label = new NativeLabel();
        UI.getCurrent().add(label);

        ValueSignal<String> signal = new ValueSignal<>("");
        label.bindText(signal);

        signal.set("text-1");
        assertEquals("text-1", label.getText());

        signal.set("text-2");
        assertEquals("text-2", label.getText());
    }

    @Test
    void bindText_setTextWhileBindingActive_throws() {
        NativeLabel label = new NativeLabel();
        UI.getCurrent().add(label);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        label.bindText(signal);

        assertThrows(BindingActiveException.class,
                () -> label.setText("manual"));
    }

    @Test
    void bindText_nullSignal_throwsNPE() {
        NativeLabel label = new NativeLabel();
        UI.getCurrent().add(label);

        assertThrows(NullPointerException.class, () -> label.bindText(null));
    }

    @Test
    void constructorWithSignal_bindsText() {
        ValueSignal<String> signal = new ValueSignal<>("initial");
        NativeLabel label = new NativeLabel(signal);
        UI.getCurrent().add(label);

        assertEquals("initial", label.getText());

        signal.set("updated");
        assertEquals("updated", label.getText());
    }
}
