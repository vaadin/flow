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

class RangeInputBindTest extends SignalsUnitTest {

    @Test
    void bindMin_updatesAttributeOnSignalChange() {
        RangeInput rangeInput = new RangeInput();
        UI.getCurrent().add(rangeInput);

        ValueSignal<Double> signal = new ValueSignal<>(0.0);
        rangeInput.bindMin(signal);

        signal.set(5.5);
        assertEquals("5.5", rangeInput.getElement().getAttribute("min"));

        signal.set(10.0);
        assertEquals("10.0", rangeInput.getElement().getAttribute("min"));
    }

    @Test
    void bindMin_setMinWhileBindingActive_throws() {
        RangeInput rangeInput = new RangeInput();
        UI.getCurrent().add(rangeInput);

        ValueSignal<Double> signal = new ValueSignal<>(0.0);
        rangeInput.bindMin(signal);

        assertThrows(BindingActiveException.class,
                () -> rangeInput.setMin(5.0));
    }

    @Test
    void bindMin_nullSignal_throwsNPE() {
        RangeInput rangeInput = new RangeInput();
        UI.getCurrent().add(rangeInput);

        assertThrows(NullPointerException.class,
                () -> rangeInput.bindMin(null));
    }

    @Test
    void bindMax_updatesAttributeOnSignalChange() {
        RangeInput rangeInput = new RangeInput();
        UI.getCurrent().add(rangeInput);

        ValueSignal<Double> signal = new ValueSignal<>(100.0);
        rangeInput.bindMax(signal);

        signal.set(150.5);
        assertEquals("150.5", rangeInput.getElement().getAttribute("max"));

        signal.set(200.0);
        assertEquals("200.0", rangeInput.getElement().getAttribute("max"));
    }

    @Test
    void bindMax_setMaxWhileBindingActive_throws() {
        RangeInput rangeInput = new RangeInput();
        UI.getCurrent().add(rangeInput);

        ValueSignal<Double> signal = new ValueSignal<>(100.0);
        rangeInput.bindMax(signal);

        assertThrows(BindingActiveException.class,
                () -> rangeInput.setMax(200.0));
    }

    @Test
    void bindMax_nullSignal_throwsNPE() {
        RangeInput rangeInput = new RangeInput();
        UI.getCurrent().add(rangeInput);

        assertThrows(NullPointerException.class,
                () -> rangeInput.bindMax(null));
    }
}
