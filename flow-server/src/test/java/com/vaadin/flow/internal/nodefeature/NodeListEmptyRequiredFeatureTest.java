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
import com.vaadin.flow.internal.change.ListAddChange;
import com.vaadin.flow.internal.change.NodeChange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeListEmptyRequiredFeatureTest {

    private StateNode node;

    private NodeList<StateNode> nodeList;

    @BeforeEach
    void setUp() {
        node = new StateNode(Arrays.asList(ElementChildrenList.class)) {
            @Override
            public boolean isAttached() {
                return true;
            }
        };
        nodeList = node.getFeature(ElementChildrenList.class);
    }

    @Test
    void generateChangesFromEmpty_featureHasChangesToCollect() {
        nodeList.generateChangesFromEmpty();

        AtomicReference<NodeChange> change = new AtomicReference<>();
        node.collectChanges(change::set);

        assertTrue(change.get() instanceof EmptyChange);

        nodeList.generateChangesFromEmpty();
        change.set(null);
        node.collectChanges(change::set);
        assertNull(change.get());
    }

    @Test
    void generateChangesFromEmpty_noEmptyChange() {
        nodeList.add(new StateNode());
        node.clearChanges();
        nodeList.generateChangesFromEmpty();

        List<NodeChange> changes = new ArrayList<>();
        node.collectChanges(changes::add);

        assertEquals(1, changes.size());
        assertTrue(changes.get(0) instanceof ListAddChange<?>);
    }

    @Test
    void collectChanges_featureHasEmptyChange() {
        AtomicReference<NodeChange> change = new AtomicReference<>();
        nodeList.collectChanges(change::set);

        assertTrue(change.get() instanceof EmptyChange);

        change.set(null);
        nodeList.collectChanges(change::set);
        assertNull(change.get());
    }

    @Test
    void collectChanges_noEmptyChange() {
        nodeList.add(new StateNode());

        List<NodeChange> changes = new ArrayList<>();
        node.collectChanges(changes::add);

        assertEquals(1, changes.size());
        assertTrue(changes.get(0) instanceof ListAddChange<?>);
    }
}
