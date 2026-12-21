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

import com.vaadin.flow.component.WebComponentExporterFactory.DefaultWebComponentExporterFactory;
import com.vaadin.flow.component.webcomponent.WebComponent;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultWebComponentExporterFactoryTest {

    private class InnerClass extends WebComponentExporter<Component> {

        protected InnerClass() {
            super("a-b");
        }

        @Override
        protected void configureInstance(WebComponent<Component> webComponent,
                Component component) {
        }

    }

    public static class NoSpecifiedTagClass
            extends WebComponentExporter<Component> {

        public NoSpecifiedTagClass() {
            super(null);
        }

        @Override
        protected void configureInstance(WebComponent<Component> webComponent,
                Component component) {
        }

    }

    @Test
    void ctor_nullArg_throws() {
        assertThrows(NullPointerException.class, () -> {
            new DefaultWebComponentExporterFactory<Component>(null);
        });
    }

    @Test
    void createInnerClass_throws() {
        DefaultWebComponentExporterFactory<Component> factory = new DefaultWebComponentExporterFactory<>(
                InnerClass.class);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> factory.create());
        assertTrue(ex.getCause() instanceof IllegalArgumentException);
        assertTrue(ex.getMessage().contains(InnerClass.class.getName()));
        assertTrue(ex.getMessage().contains("inner"));
    }

    @Test
    void create_exporterHasNoTag_throws() {
        DefaultWebComponentExporterFactory<Component> factory = new DefaultWebComponentExporterFactory<>(
                NoSpecifiedTagClass.class);
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, () -> factory.create());
        assertTrue(ex.getMessage()
                .contains(NoSpecifiedTagClass.class.getCanonicalName()));
        assertTrue(
                ex.getMessage().contains("give null value to super(String)"));
    }
}
