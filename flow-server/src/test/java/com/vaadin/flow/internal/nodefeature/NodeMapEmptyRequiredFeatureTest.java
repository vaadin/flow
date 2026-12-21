/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.change.EmptyChange;
import com.vaadin.flow.internal.change.MapPutChange;
import com.vaadin.flow.internal.change.NodeChange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeMapEmptyRequiredFeatureTest {

    private StateNode node;

    private NodeMap nodeMap;

    @BeforeEach
    void setUp() {
        node = new StateNode(Arrays.asList(ElementPropertyMap.class)) {
            @Override
            public boolean isAttached() {
                return true;
            }
        };
        nodeMap = node.getFeature(ElementPropertyMap.class);
    }

    @Test
    void generateChangesFromEmpty_featureHasChangesToCollect() {
        nodeMap.generateChangesFromEmpty();

        AtomicReference<NodeChange> change = new AtomicReference<>();
        node.collectChanges(change::set);

        assertTrue(change.get() instanceof EmptyChange);

        nodeMap.generateChangesFromEmpty();
        change.set(null);
        node.collectChanges(change::set);
        assertNull(change.get());
    }

    @Test
    void generateChangesFromEmpty_noEmptyChange() {
        nodeMap.put("foo", "bar");
        node.clearChanges();
        nodeMap.generateChangesFromEmpty();

        List<NodeChange> changes = new ArrayList<>();
        node.collectChanges(changes::add);

        assertEquals(1, changes.size());
        assertTrue(changes.get(0) instanceof MapPutChange);
    }

    @Test
    void collectChanges_featureHasEmptyChange() {
        AtomicReference<NodeChange> change = new AtomicReference<>();
        nodeMap.collectChanges(change::set);

        assertTrue(change.get() instanceof EmptyChange);

        change.set(null);
        nodeMap.collectChanges(change::set);
        assertNull(change.get());
    }

    @Test
    void collectChanges_noEmptyChange() {
        nodeMap.put("foo", "bar");

        List<NodeChange> changes = new ArrayList<>();
        node.collectChanges(changes::add);

        assertEquals(1, changes.size());
        assertTrue(changes.get(0) instanceof MapPutChange);
    }
}
