/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.dom.SignalsUnitTest;
import com.vaadin.flow.signals.BindingActiveException;
import com.vaadin.flow.signals.local.ValueSignal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HasHelperBindHelperTextTest extends SignalsUnitTest {

    @Tag("div")
    public static class HasHelperComponent extends Component
            implements HasHelper {
    }

    @Test
    void bindHelperText_updatesPropertyOnSignalChange() {
        HasHelperComponent c = new HasHelperComponent();
        UI.getCurrent().add(c);

        ValueSignal<String> signal = new ValueSignal<>("");
        c.bindHelperText(signal);

        signal.set("help-1");
        assertEquals("help-1", c.getElement().getProperty("helperText"));

        signal.set("help-2");
        assertEquals("help-2", c.getElement().getProperty("helperText"));
    }

    @Test
    void bindHelperText_setHelperTextWhileBindingActive_throws() {
        HasHelperComponent c = new HasHelperComponent();
        UI.getCurrent().add(c);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        c.bindHelperText(signal);

        assertThrows(BindingActiveException.class,
                () -> c.setHelperText("manual"));
    }

    @Test
    void bindHelperText_nullSignal_throwsNPE() {
        HasHelperComponent c = new HasHelperComponent();
        UI.getCurrent().add(c);

        assertThrows(NullPointerException.class, () -> c.bindHelperText(null));
    }
}
