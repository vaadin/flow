/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared.impl;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.shared.impl.CommandResult.Accept;
import com.vaadin.flow.signals.shared.impl.CommandResult.NodeModification;
import com.vaadin.flow.signals.shared.impl.CommandResult.Reject;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandResultTest {

    @Test
    void rejectAll() {
        Map<Id, CommandResult> in = Map.of(new Id(1), CommandResult.ok(),
                new Id(2), CommandResult.fail("Original"));

        Map<Id, CommandResult> out = CommandResult.rejectAll(in, "New");

        assertEquals(Map.of(new Id(1), CommandResult.fail("New"), new Id(2),
                CommandResult.fail("Original")), out);
    }

    @Test
    void conditional_true_accepted() {
        CommandResult result = CommandResult.conditional(true, "ignored");

        assertTrue(result.accepted());
    }

    @Test
    void conditional_false_rejected() {
        CommandResult result = CommandResult.conditional(false, "reason");

        assertFalse(result.accepted());
        assertEquals("reason", ((Reject) result).reason());
    }

    @Test
    void onlyUpdate_singleChange_changeReturned() {
        NodeModification modification = new NodeModification(null, null);

        Accept result = new Accept(Map.of(Id.random(), modification), Map.of());

        NodeModification update = result.onlyUpdate();
        assertSame(modification, update);
    }

    @Test
    void onlyUpdate_noChanges_throws() {
        Accept result = new Accept(Map.of(), Map.of());

        assertThrows(AssertionError.class, () -> {
            result.onlyUpdate();
        });
    }

    @Test
    void onlyUpdate_multipleChanges_throws() {
        NodeModification modification = new NodeModification(null, null);

        Accept result = new Accept(
                Map.of(Id.random(), modification, Id.random(), modification),
                Map.of());

        assertThrows(AssertionError.class, () -> {
            result.onlyUpdate();
        });
    }
}
