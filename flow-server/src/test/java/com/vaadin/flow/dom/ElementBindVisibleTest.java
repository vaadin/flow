/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.dom;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.signals.BindingActiveException;
import com.vaadin.flow.signals.local.ValueSignal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElementBindVisibleTest extends SignalsUnitTest {

    @Test
    void bindVisible_elementAttachedBefore_bindingActive() {
        Element element = new Element("foo");
        // attach before bindVisible
        UI.getCurrent().getElement().appendChild(element);
        assertTrue(element.isVisible());
        ValueSignal<Boolean> signal = new ValueSignal<>(false);
        element.bindVisible(signal);

        assertFalse(element.isVisible());
        assertTrue(events.isEmpty());
    }

    @Test
    void bindVisible_elementAttachedAfter_bindingActive() {
        Element element = new Element("foo");
        assertTrue(element.isVisible());
        ValueSignal<Boolean> signal = new ValueSignal<>(false);
        element.bindVisible(signal);
        // attach after bindVisible
        UI.getCurrent().getElement().appendChild(element);

        assertFalse(element.isVisible());
        assertTrue(events.isEmpty());
    }

    @Test
    void bindVisible_elementAttached_bindingActive() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        ValueSignal<Boolean> signal = new ValueSignal<>(false);
        element.bindVisible(signal);

        // initially false
        assertFalse(element.isVisible());

        // false -> true
        signal.set(true);
        assertTrue(element.isVisible());

        // null transforms to false
        signal.set(null);
        assertFalse(element.isVisible());
        assertTrue(events.isEmpty());
    }

    @Test
    void bindVisible_elementNotAttached_bindingInactive() {
        Element element = new Element("foo");
        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        element.bindVisible(signal);
        signal.set(false); // ignored
        assertTrue(element.isVisible());
        assertTrue(events.isEmpty());
    }

    @Test
    void bindVisible_elementDetached_bindingInactive() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        element.bindVisible(signal);
        element.removeFromParent();
        signal.set(false); // ignored

        assertTrue(element.isVisible());
        assertTrue(events.isEmpty());
    }

    @Test
    void bindVisible_elementReAttached_bindingActivate() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        element.bindVisible(signal);
        element.removeFromParent();
        signal.set(false);
        UI.getCurrent().getElement().appendChild(element);

        assertFalse(element.isVisible());
        assertTrue(events.isEmpty());
    }

    @Test
    void bindVisible_setVisibleAndBindVisibleWhileBindingIsActive_throwException() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        element.bindVisible(new ValueSignal<>(true));

        assertThrows(BindingActiveException.class,
                () -> element.setVisible(false));
        assertThrows(BindingActiveException.class,
                () -> element.bindVisible(new ValueSignal<>(true)));
        assertTrue(element.isVisible());
        assertTrue(events.isEmpty());
    }

    @Test
    void bindVisible_nullSignal_throwsNPE() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);

        assertThrows(NullPointerException.class,
                () -> element.bindVisible(null));
    }
}
