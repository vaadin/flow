/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.change;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.StateNodeTest;
import com.vaadin.flow.internal.nodefeature.AbstractNodeFeatureTest;
import com.vaadin.flow.internal.nodefeature.ElementChildrenList;
import com.vaadin.flow.internal.nodefeature.NodeFeatureRegistry;
import com.vaadin.flow.internal.nodefeature.NodeList;
import com.vaadin.flow.shared.JsonConstants;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ListChangeTest {
    private NodeList<StateNode> feature = AbstractNodeFeatureTest
            .createFeature(ElementChildrenList.class);

    @Test
    void testBasicJson() {
        StateNode child1 = StateNodeTest.createEmptyNode("child1");
        StateNode child2 = StateNodeTest.createEmptyNode("child2");
        ListAddChange<StateNode> change = new ListAddChange<>(feature, true, 0,
                Arrays.asList(child1, child2));

        ObjectNode json = change.toJson(null);

        assertEquals(change.getNode().getId(),
                json.get(JsonConstants.CHANGE_NODE).intValue());
        assertEquals(NodeFeatureRegistry.getId(feature.getClass()),
                json.get(JsonConstants.CHANGE_FEATURE).intValue());
        assertEquals(JsonConstants.CHANGE_TYPE_SPLICE,
                json.get(JsonConstants.CHANGE_TYPE).textValue());
        assertEquals(0, json.get(JsonConstants.CHANGE_SPLICE_INDEX).intValue());

        ArrayNode addNodes = (ArrayNode) json
                .get(JsonConstants.CHANGE_SPLICE_ADD_NODES);
        assertEquals(2, addNodes.size());

        assertEquals(child1.getId(), addNodes.get(0).intValue());
        assertEquals(child2.getId(), addNodes.get(1).intValue());
    }

    @Test
    void testZeroRemoveNotInJson() {
        ListAddChange<StateNode> change = new ListAddChange<>(feature, false, 1,
                Arrays.asList());

        ObjectNode json = change.toJson(null);

        assertFalse(json.has(JsonConstants.CHANGE_SPLICE_REMOVE));
    }

    @Test
    void testEmptyAddNotInJson() {
        ListAddChange<StateNode> change = new ListAddChange<>(feature, false, 1,
                Arrays.asList());

        ObjectNode json = change.toJson(null);

        assertFalse(json.has(JsonConstants.CHANGE_SPLICE_ADD_NODES));
    }
}
