/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstantPoolTest {
    private ConstantPool constantPool = new ConstantPool();

    @Test
    void newConstantPool_noNewItems() {
        assertFalse(constantPool.hasNewConstants());
        assertEquals(0,
                JacksonUtils.getKeys(constantPool.dumpConstants()).size());
    }

    @Test
    void valueIsRegistered() {
        ConstantPoolKey reference = new ConstantPoolKey(
                JacksonUtils.createObjectNode());

        String constantId = constantPool.getConstantId(reference);

        assertTrue(constantPool.hasNewConstants());

        ObjectNode dump = constantPool.dumpConstants();

        assertEquals(1, JacksonUtils.getKeys(dump).size());
        assertEquals("{}", dump.get(constantId).toString());
    }

    @Test
    void sameValue_sameId() {
        ConstantPoolKey reference = new ConstantPoolKey(
                JacksonUtils.createObjectNode());

        String constantId = constantPool.getConstantId(reference);
        constantPool.dumpConstants();

        String otherId = constantPool.getConstantId(
                new ConstantPoolKey(JacksonUtils.createObjectNode()));

        assertEquals(constantId, otherId);
        assertFalse(constantPool.hasNewConstants());
    }

    @Test
    void differentValue_differentId() {
        ConstantPoolKey reference = new ConstantPoolKey(
                JacksonUtils.createObjectNode());

        String constantId = constantPool.getConstantId(reference);
        constantPool.dumpConstants();

        String otherId = constantPool.getConstantId(
                new ConstantPoolKey(JacksonUtils.createArrayNode()));

        assertNotEquals(constantId, otherId);
        assertTrue(constantPool.hasNewConstants());
    }

    @Test
    void constantPoolKey_exportedDirectly_idCreated() {
        final ConstantPoolKey constantPoolKey = new ConstantPoolKey(
                JacksonUtils.createObjectNode());
        final ObjectNode message = JacksonUtils.createObjectNode();
        constantPoolKey.export(message);
        assertTrue(message.has(constantPoolKey.getId()));
    }
}
