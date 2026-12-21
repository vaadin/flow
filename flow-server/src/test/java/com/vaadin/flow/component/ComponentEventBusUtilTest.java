/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.lang.reflect.Constructor;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.ComponentTest.TestComponent;
import com.vaadin.flow.internal.ReflectionCache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComponentEventBusUtilTest {

    @DomEvent("dom-event")
    public class InnerClass extends ComponentEvent<Component> {

        public InnerClass(Component source, boolean fromClient) {
            super(source, fromClient);
        }

    }

    @DomEvent("dom-event")
    public static class NestedClass extends ComponentEvent<Component> {

        public NestedClass(Component source, boolean fromClient) {
            super(source, fromClient);
        }

    }

    @Test
    void domEvent_constructorCached() {
        ReflectionCache<ComponentEvent<?>, ?> cache = ComponentEventBusUtil.cache;
        TestComponent component = new TestComponent();
        cache.clear();
        assertFalse(cache.contains(MappedToDomEvent.class));
        component.addListener(MappedToDomEvent.class, e -> {
        });
        assertTrue(cache.contains(MappedToDomEvent.class));
    }

    @Test
    void domEvent_dataExpressionCached() {
        TestComponent component = new TestComponent();
        ReflectionCache<ComponentEvent<?>, ?> cache = ComponentEventBusUtil.cache;
        cache.clear();
        assertFalse(cache.contains(MappedToDomEvent.class));
        component.addListener(MappedToDomEvent.class, e -> {
        });
        assertTrue(cache.contains(MappedToDomEvent.class));
    }

    @Test
    void domEvent_innerEventClass() {
        try {
            ComponentEventBusUtil.getEventConstructor(InnerClass.class);
        } catch (IllegalArgumentException exception) {
            assertEquals("Cannot instantiate '" + InnerClass.class.getName()
                    + "'. "
                    + "Make sure the class is static if it is an inner class.",
                    exception.getMessage());
        }
    }

    @Test
    void domEvent_nestedEventClass() {
        Constructor<NestedClass> ctor = ComponentEventBusUtil
                .getEventConstructor(NestedClass.class);
        assertNotNull(ctor);
    }

    @Test
    void domEvent_localEventClass() {
        @DomEvent("dom-event")
        class LocalClass extends ComponentEvent<Component> {

            public LocalClass(Component source, boolean fromClient) {
                super(source, fromClient);
            }

        }
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> ComponentEventBusUtil
                        .getEventConstructor(LocalClass.class));
        assertTrue(exception.getMessage().contains(LocalClass.class.getName()));
    }
}
