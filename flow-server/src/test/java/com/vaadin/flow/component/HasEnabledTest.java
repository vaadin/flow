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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HasEnabledTest {

    @Tag(Tag.DIV)
    private static class TestComponent extends Component
            implements HasComponents {

    }

    @Test
    void enabledComponent_isEnabledReturnsTrue() {
        TestComponent component = new TestComponent();

        assertTrue(component.isEnabled());
    }

    @Test
    void explicitlyDisabledComponent_isEnabledReturnsFalse() {
        TestComponent component = new TestComponent();
        component.setEnabled(false);

        assertFalse(component.isEnabled());
    }

    @Test
    void implicitlyDisabledComponent_isEnabledReturnsFalse() {
        TestComponent component = new TestComponent();

        TestComponent parent = new TestComponent();
        parent.setEnabled(false);

        parent.add(component);

        assertFalse(component.isEnabled());
    }

    @Test
    void implicitlyDisabledComponent_detach_componentBecomesEnabled() {
        TestComponent component = new TestComponent();

        TestComponent parent = new TestComponent();
        parent.add(component);

        parent.setEnabled(false);

        parent.remove(component);

        assertTrue(component.isEnabled());
    }

    @Test
    void explicitlyDisabledComponent_enableParent_componentRemainsDisabled() {
        TestComponent component = new TestComponent();
        component.setEnabled(false);

        TestComponent parent = new TestComponent();
        parent.add(component);

        parent.setEnabled(false);

        assertFalse(component.isEnabled());

        parent.setEnabled(true);

        assertFalse(component.isEnabled());
    }

}
