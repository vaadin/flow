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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class HasAriaLabelTest {

    @Tag(Tag.MAIN) // main is used, because div is not a valid target by default
    private static class TestComponent extends Component
            implements HasAriaLabel {

    }

    @Test
    void withoutAriaLabelComponent_getAriaLabelReturnsEmptyOptional() {
        TestComponent component = new TestComponent();

        assertFalse(component.getAriaLabel().isPresent());
    }

    @Test
    void withNullAriaLabel_getAriaLabelReturnsEmptyOptional() {
        TestComponent component = new TestComponent();
        component.setAriaLabel(null);
        assertFalse(component.getAriaLabel().isPresent());
    }

    @Test
    void withEmptyAriaLabel_getAriaLabelReturnsEmptyString() {
        TestComponent component = new TestComponent();
        component.setAriaLabel("");
        assertEquals("", component.getAriaLabel().get());
    }

    @Test
    void withAriaLabel_setAriaLabelToNullClearsAriaLabel() {
        TestComponent component = new TestComponent();
        component.setAriaLabel("test AriaLabel");

        component.setAriaLabel(null);
        assertFalse(component.getAriaLabel().isPresent());
    }

    @Test
    void setAriaLabel() {
        TestComponent component = new TestComponent();
        component.setAriaLabel("test AriaLabel");

        assertEquals("test AriaLabel", component.getAriaLabel().get());
    }

    @Test
    void withoutAriaLabelledByComponent_getAriaLabelledByReturnsEmptyOptional() {
        TestComponent component = new TestComponent();

        assertFalse(component.getAriaLabelledBy().isPresent());
    }

    @Test
    void withNullAriaLabelledBy_getAriaLabelledByReturnsEmptyOptional() {
        TestComponent component = new TestComponent();
        component.setAriaLabelledBy(null);
        assertFalse(component.getAriaLabelledBy().isPresent());
    }

    @Test
    void withEmptyAriaLabelledBy_getAriaLabelledByReturnsEmptyString() {
        TestComponent component = new TestComponent();
        component.setAriaLabelledBy("");
        assertEquals("", component.getAriaLabelledBy().get());
    }

    @Test
    void withAriaLabelledBy_setAriaLabelledByToNullClearsAriaLabelledBy() {
        TestComponent component = new TestComponent();
        component.setAriaLabelledBy("test AriaLabelledBy");

        component.setAriaLabelledBy(null);
        assertFalse(component.getAriaLabelledBy().isPresent());
    }

    @Test
    void setAriaLabelledBy() {
        TestComponent component = new TestComponent();
        component.setAriaLabelledBy("test AriaLabelledBy");

        assertEquals("test AriaLabelledBy",
                component.getAriaLabelledBy().get());
    }
}
