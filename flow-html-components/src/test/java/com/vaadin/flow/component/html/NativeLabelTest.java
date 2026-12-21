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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeLabelTest extends ComponentTest {

    // Actual test methods in super class

    @Override
    protected void addProperties() {
        addOptionalStringProperty("for");
    }

    @Test
    void setForComponent_withExistingId() {
        UI ui = new UI();
        NativeLabel otherComponent = new NativeLabel();
        otherComponent.setId("otherC");
        NativeLabel l = (NativeLabel) getComponent();
        ui.add(l, otherComponent);
        l.setFor(otherComponent);

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        assertEquals("otherC", l.getFor().orElse(null));
    }

    @Test
    void setForComponent_withoutId_generatesId() {
        UI ui = new UI();
        NativeLabel otherComponent = new NativeLabel();
        assertFalse(otherComponent.getId().isPresent());

        NativeLabel l = (NativeLabel) getComponent();
        ui.add(l, otherComponent);
        l.setFor(otherComponent);

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        assertTrue(otherComponent.getId().isPresent());
        assertTrue(otherComponent.getId().get().startsWith("nativelabel-"));
        assertEquals(otherComponent.getId().get(), l.getFor().orElse(null));
    }

    @Test
    void setForComponent_idSetLater() {
        UI ui = new UI();
        NativeLabel otherComponent = new NativeLabel();
        NativeLabel l = (NativeLabel) getComponent();
        ui.add(l, otherComponent);
        l.setFor(otherComponent);

        otherComponent.setId("manually-set-id");

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        assertEquals("manually-set-id", l.getFor().orElse(null));
    }

}
