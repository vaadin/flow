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
import static org.junit.jupiter.api.Assertions.assertNull;

class HasLabelTest {

    @Tag(Tag.DIV)
    private static class TestComponent extends Component implements HasLabel {

    }

    @Test
    void withoutLabelComponent_getLabelReturnsNull() {
        TestComponent component = new TestComponent();

        assertNull(component.getLabel());
    }

    @Test
    void withNullLabel_getLabelReturnsNull() {
        TestComponent component = new TestComponent();
        component.setLabel(null);
        assertNull(component.getLabel());
    }

    @Test
    void withEmptyLabel_getLabelReturnsEmptyString() {
        TestComponent component = new TestComponent();
        component.setLabel("");
        assertEquals("", component.getLabel());
    }

    @Test
    void setLabel() {
        TestComponent component = new TestComponent();
        component.setLabel("test label");

        assertEquals("test label", component.getLabel());
    }

}
