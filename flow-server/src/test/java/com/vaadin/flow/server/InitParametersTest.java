/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InitParametersTest {
    @Test
    void publicMembersAreStringConstants() {
        for (Field field : InitParameters.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isPublic(modifiers)) {
                assertEquals(String.class, field.getType(), String
                        .format("field '%s' expected String", field.getName()));
                assertTrue(Modifier.isStatic(modifiers), String
                        .format("field '%s' expected static", field.getName()));
                assertTrue(Modifier.isFinal(modifiers), String
                        .format("field '%s' expected final", field.getName()));
            }
        }
    }
}
