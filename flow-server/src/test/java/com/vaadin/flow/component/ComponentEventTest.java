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

import com.vaadin.flow.component.ComponentTest.TestComponent;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ComponentEventTest {

    @Test
    void getUI_sourceAttached_returnsUI() {
        MockUI ui = new MockUI();
        TestComponent source = new TestComponent();
        ui.add(source);

        ComponentEvent<TestComponent> event = new ComponentEvent<>(source,
                false);

        assertSame(ui, event.getUI());
    }

    @Test
    void getUI_sourceIsUI_returnsSource() {
        MockUI ui = new MockUI();

        ComponentEvent<UI> event = new ComponentEvent<>(ui, false);

        assertSame(ui, event.getUI());
    }

    @Test
    void getUI_sourceDetached_throwsIllegalStateException() {
        TestComponent source = new TestComponent();

        ComponentEvent<TestComponent> event = new ComponentEvent<>(source,
                false);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class, event::getUI);
        assertNotNull(exception.getMessage());
        assertEquals(true, exception.getMessage().contains("not")
                && exception.getMessage().contains("attached"));
    }

    @Test
    void getUI_explicitlyProvided_returnsProvidedUI() {
        MockUI ui = new MockUI();
        TestComponent source = new TestComponent();
        ComponentEvent<TestComponent> event = new ComponentEvent<>(source,
                false, ui);

        assertSame(ui, event.getUI());
    }
}
