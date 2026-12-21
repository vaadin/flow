/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.html;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.SignalsUnitTest;
import com.vaadin.flow.signals.BindingActiveException;
import com.vaadin.flow.signals.local.ValueSignal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParamBindTextTest extends SignalsUnitTest {

    @Test
    void bindName_updatesAttributeOnSignalChange() {
        Param param = new Param();
        UI.getCurrent().add(param);

        ValueSignal<String> signal = new ValueSignal<>("");
        param.bindName(signal);

        signal.set("name-1");
        assertEquals("name-1", param.getName());

        signal.set("name-2");
        assertEquals("name-2", param.getName());
    }

    @Test
    void bindName_setNameWhileBindingActive_throws() {
        Param param = new Param();
        UI.getCurrent().add(param);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        param.bindName(signal);

        assertThrows(BindingActiveException.class,
                () -> param.setName("manual"));
    }

    @Test
    void bindName_nullSignal_throwsNPE() {
        Param param = new Param();
        UI.getCurrent().add(param);

        assertThrows(NullPointerException.class, () -> param.bindName(null));
    }

    @Test
    void bindValue_updatesAttributeOnSignalChange() {
        Param param = new Param();
        UI.getCurrent().add(param);

        ValueSignal<String> signal = new ValueSignal<>("");
        param.bindValue(signal);

        signal.set("value-1");
        assertEquals(Optional.of("value-1"), param.getValue());

        signal.set("value-2");
        assertEquals(Optional.of("value-2"), param.getValue());
    }

    @Test
    void bindValue_setValueWhileBindingActive_throws() {
        Param param = new Param();
        UI.getCurrent().add(param);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        param.bindValue(signal);

        assertThrows(BindingActiveException.class,
                () -> param.setValue("manual"));
    }

    @Test
    void bindValue_nullSignal_throwsNPE() {
        Param param = new Param();
        UI.getCurrent().add(param);

        assertThrows(NullPointerException.class, () -> param.bindValue(null));
    }
}
