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
 * Tests for {@link FieldSet#bindLegendText(com.vaadin.flow.signals.Signal)}
 * using {@link SignalsUnitTest} setup.
 */
class FieldSetBindLegendTextTest extends SignalsUnitTest {

    @Test
    void bindLegendText_updatesLegendOnSignalChange() {
        FieldSet fieldSet = new FieldSet();
        UI.getCurrent().add(fieldSet);

        ValueSignal<String> signal = new ValueSignal<>("");
        fieldSet.bindLegendText(signal);

        signal.set("legend-1");
        assertEquals("legend-1", fieldSet.getLegend().getText());

        signal.set("legend-2");
        assertEquals("legend-2", fieldSet.getLegend().getText());
    }

    @Test
    void bindLegendText_setLegendTextWhileBindingActive_throws() {
        FieldSet fieldSet = new FieldSet();
        UI.getCurrent().add(fieldSet);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        fieldSet.bindLegendText(signal);

        assertThrows(BindingActiveException.class,
                () -> fieldSet.setLegendText("manual"));
    }

    @Test
    void bindLegendText_nullSignal_throwsNPE() {
        FieldSet fieldSet = new FieldSet();
        UI.getCurrent().add(fieldSet);

        assertThrows(NullPointerException.class,
                () -> fieldSet.bindLegendText(null));
    }

    @Test
    void bindLegendText_attachedThenDetached_stopsUpdates() {
        FieldSet fieldSet = new FieldSet();
        UI.getCurrent().add(fieldSet);

        ValueSignal<String> signal = new ValueSignal<>("a");
        fieldSet.bindLegendText(signal);
        assertEquals("a", fieldSet.getLegend().getText());

        // Detach the component: lifecycle-aware binding should deactivate
        UI.getCurrent().remove(fieldSet);

        // Update value after detach – legend text should remain unchanged
        signal.set("b");
        assertEquals("a", fieldSet.getLegend().getText());
    }
}
