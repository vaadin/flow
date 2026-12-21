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

class HasHelperTest {

    @Tag("div")
    public static class HasHelperComponent extends Component
            implements HasHelper {
    }

    @Test
    void getHelperText() {
        final HasHelperComponent c = new HasHelperComponent();
        assertNull(c.getHelperText());
    }

    @Test
    void getHelperComponent() {
        final HasHelperComponent c = new HasHelperComponent();
        assertNull(c.getHelperComponent());
    }

    @Test
    void setHelperText() {
        final HasHelperComponent c = new HasHelperComponent();
        c.setHelperText("helper");
        assertEquals("helper", c.getHelperText());
    }

    @Test
    void setHelperComponent() {
        final HasHelperComponent c = new HasHelperComponent();
        final HasHelperComponent slotted = new HasHelperComponent();
        c.setHelperComponent(slotted);
        assertEquals(slotted, c.getHelperComponent());
    }

    @Test
    void removeHelperText() {
        final HasHelperComponent c = new HasHelperComponent();
        c.setHelperText("helper");
        assertEquals("helper", c.getHelperText());

        c.setHelperText(null);
        assertNull(c.getHelperText());
    }

    @Test
    void removeHelperComponent() {
        final HasHelperComponent c = new HasHelperComponent();
        final HasHelperComponent slotted = new HasHelperComponent();

        c.setHelperComponent(slotted);
        assertEquals(slotted, c.getHelperComponent());

        c.setHelperComponent(null);
        assertNull(c.getHelperComponent());
    }
}
