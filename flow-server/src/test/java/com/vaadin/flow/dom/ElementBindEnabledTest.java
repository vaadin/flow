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

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasComponents;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.internal.nodefeature.SignalBindingFeature;
import com.vaadin.flow.signals.BindingActiveException;
import com.vaadin.flow.signals.local.ValueSignal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ElementBindEnabledTest extends SignalsUnitTest {

    @Test
    void bindEnabled_elementAttachedBefore_bindingActive() {
        Element element = new Element("foo");
        // attach before bindEnabled
        UI.getCurrent().getElement().appendChild(element);
        assertTrue(element.isEnabled());
        ValueSignal<Boolean> signal = new ValueSignal<>(false);
        element.bindEnabled(signal);

        assertFalse(element.isEnabled());
    }

    @Test
    void bindEnabled_elementAttachedAfter_bindingActive() {
        Element element = new Element("foo");
        assertTrue(element.isEnabled());
        ValueSignal<Boolean> signal = new ValueSignal<>(false);
        element.bindEnabled(signal);
        // attach after bindEnabled
        UI.getCurrent().getElement().appendChild(element);

        assertFalse(element.isEnabled());
    }

    @Test
    void bindEnabled_elementAttached_bindingActive() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        ValueSignal<Boolean> signal = new ValueSignal<>(false);
        element.bindEnabled(signal);

        // initially false
        assertFalse(element.isEnabled());

        // false -> true
        signal.set(true);
        assertTrue(element.isEnabled());

        // null transforms to false
        signal.set(null);
        assertFalse(element.isEnabled());
    }

    @Test
    void bindEnabled_elementNotAttached_bindingInactive() {
        Element element = new Element("foo");
        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        element.bindEnabled(signal);
        signal.set(false);

        assertTrue(element.isEnabled());
    }

    @Test
    void bindEnabled_elementDetached_bindingInactive() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        element.bindEnabled(signal);
        element.removeFromParent();
        signal.set(false); // ignored

        assertTrue(element.isEnabled());
    }

    @Test
    void bindEnabled_elementReAttached_bindingActivate() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        element.bindEnabled(signal);
        element.removeFromParent();
        signal.set(false);
        UI.getCurrent().getElement().appendChild(element);

        assertFalse(element.isEnabled());
    }

    @Test
    void bindEnabled_setEnabledAndBindEnabledWhileBindingIsActive_throwException() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        element.bindEnabled(new ValueSignal<>(true));

        assertThrows(BindingActiveException.class,
                () -> element.setEnabled(false));
        assertThrows(BindingActiveException.class,
                () -> element.bindEnabled(new ValueSignal<>(true)));
        assertTrue(element.isEnabled());
    }

    @Test
    void bindEnabled_nullSignal_throwsNPE() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);

        assertThrows(NullPointerException.class,
                () -> element.bindEnabled(null));
    }

    @Test
    void bindEnabled_lazyInitSignalBindingFeature() {
        Element element = new Element("foo");
        UI.getCurrent().getElement().appendChild(element);
        element.setEnabled(false);
        element.isEnabled();
        element.getNode().getFeatureIfInitialized(SignalBindingFeature.class)
                .ifPresent(feature -> fail(
                        "SignalBindingFeature should not be initialized before binding a signal"));

        ValueSignal<Boolean> signal = new ValueSignal<>(true);
        element.bindEnabled(signal);

        element.getNode().getFeatureIfInitialized(SignalBindingFeature.class)
                .orElseThrow(() -> new AssertionError(
                        "SignalBindingFeature should be initialized after binding a signal"));
    }

    @Test
    void bindEnabled_implicitlyDisabledComponent_isEnabledReturnsFalse() {
        TestComponent component = new TestComponent();
        component.bindEnabled(new ValueSignal<>(true));

        TestComponent parent = new TestComponent();
        parent.setEnabled(false);

        parent.add(component);
        UI.getCurrent().add(parent);

        assertFalse(component.isEnabled());
    }

    @Test
    void bindEnabled_implicitlyDisabledComponent_detach_componentBecomesEnabled() {
        TestComponent component = new TestComponent();
        component.bindEnabled(new ValueSignal<>(true));

        TestComponent parent = new TestComponent();
        parent.add(component);
        UI.getCurrent().add(parent);

        parent.setEnabled(false);

        parent.remove(component);

        assertTrue(component.isEnabled());
    }

    @Test
    void bindEnabled_explicitlyDisabledComponent_enableParent_componentRemainsDisabled() {
        TestComponent component = new TestComponent();
        component.bindEnabled(new ValueSignal<>(false));

        TestComponent parent = new TestComponent();
        parent.add(component);
        UI.getCurrent().add(parent);

        parent.setEnabled(false);

        assertFalse(component.isEnabled());

        parent.setEnabled(true);

        assertFalse(component.isEnabled());
    }

    @Tag(Tag.DIV)
    private static class TestComponent extends Component
            implements HasComponents {

    }
}
