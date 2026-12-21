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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for
 * {@link HasStyle#bindClassName(String, com.vaadin.flow.signals.Signal)}.
 */
class HasStyleSignalTest extends SignalsUnitTest {

    @Tag("div")
    public static class HasStyleComponent extends Component
            implements HasStyle {
    }

    @Test
    void bindClassName_signalBound_classNameToggledWhenAttached() {
        HasStyleComponent component = new HasStyleComponent();
        UI.getCurrent().add(component);

        ValueSignal<Boolean> signal = new ValueSignal<>(false);
        component.bindClassName("active", signal);

        assertFalse(component.hasClassName("active"));

        signal.set(true);
        assertTrue(component.hasClassName("active"));

        signal.set(false);
        assertFalse(component.hasClassName("active"));
    }

    @Test
    void bindClassName_signalTrue_classNameAdded() {
        HasStyleComponent component = new HasStyleComponent();
        UI.getCurrent().add(component);

        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        component.bindClassName("highlight", signal);

        assertTrue(component.hasClassName("highlight"));
    }

    @Test
    void bindClassName_attachedThenDetached_stopsUpdates() {
        HasStyleComponent component = new HasStyleComponent();
        UI.getCurrent().add(component);

        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        component.bindClassName("active", signal);
        assertTrue(component.hasClassName("active"));

        // Detach
        UI.getCurrent().remove(component);

        // Update after detach
        signal.set(false);
        assertTrue(component.hasClassName("active"));
    }

    @Test
    void bindClassName_multipleClassNames_independentBindings() {
        HasStyleComponent component = new HasStyleComponent();
        UI.getCurrent().add(component);

        ValueSignal<Boolean> signal1 = new ValueSignal<>(true);
        ValueSignal<Boolean> signal2 = new ValueSignal<>(false);
        component.bindClassName("class1", signal1);
        component.bindClassName("class2", signal2);

        assertTrue(component.hasClassName("class1"));
        assertFalse(component.hasClassName("class2"));

        signal2.set(true);
        assertTrue(component.hasClassName("class1"));
        assertTrue(component.hasClassName("class2"));

        signal1.set(false);
        assertFalse(component.hasClassName("class1"));
        assertTrue(component.hasClassName("class2"));
    }

    @Test
    void bindClassName_addClassNameWhileBound_throwsException() {
        HasStyleComponent component = new HasStyleComponent();
        UI.getCurrent().add(component);

        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        component.bindClassName("active", signal);

        assertThrows(BindingActiveException.class,
                () -> component.addClassName("active"));
    }

    @Test
    void bindClassName_bindAgainWhileBound_throwsException() {
        HasStyleComponent component = new HasStyleComponent();
        UI.getCurrent().add(component);

        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        component.bindClassName("active", signal);

        assertThrows(BindingActiveException.class, () -> component
                .bindClassName("active", new ValueSignal<>(false)));
    }
}
