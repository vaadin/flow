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

class NativeTableCellBindTextTest extends SignalsUnitTest {

    @Test
    void bindText_updatesTextOnSignalChange() {
        NativeTableCell cell = new NativeTableCell();
        UI.getCurrent().add(cell);

        ValueSignal<String> signal = new ValueSignal<>("");
        cell.bindText(signal);

        signal.set("text-1");
        assertEquals("text-1", cell.getText());

        signal.set("text-2");
        assertEquals("text-2", cell.getText());
    }

    @Test
    void bindText_setTextWhileBindingActive_throws() {
        NativeTableCell cell = new NativeTableCell();
        UI.getCurrent().add(cell);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        cell.bindText(signal);

        assertThrows(BindingActiveException.class,
                () -> cell.setText("manual"));
    }

    @Test
    void bindText_nullSignal_throwsNPE() {
        NativeTableCell cell = new NativeTableCell();
        UI.getCurrent().add(cell);

        assertThrows(NullPointerException.class, () -> cell.bindText(null));
    }

    @Test
    void constructorWithSignal_bindsText() {
        ValueSignal<String> signal = new ValueSignal<>("initial");
        NativeTableCell cell = new NativeTableCell(signal);
        UI.getCurrent().add(cell);

        assertEquals("initial", cell.getText());

        signal.set("updated");
        assertEquals("updated", cell.getText());
    }
}
