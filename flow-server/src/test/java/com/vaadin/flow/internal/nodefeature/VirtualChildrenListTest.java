/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.internal.StateNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VirtualChildrenListTest {

    private StateNode node = new StateNode(VirtualChildrenList.class);
    private VirtualChildrenList list = node
            .getFeature(VirtualChildrenList.class);

    private StateNode child = new StateNode(ElementData.class);

    @Test
    void insert_atIndexWithType_payloadIsSetAndElementIsInserted() {
        list.add(0, child, "foo", (String) null);

        assertEquals(child, list.get(0));

        JsonNode payload = (JsonNode) child.getFeature(ElementData.class)
                .getPayload();
        assertNotNull(payload);

        assertEquals("foo", payload.get(NodeProperties.TYPE).asString());

        StateNode anotherChild = new StateNode(ElementData.class);
        list.add(0, anotherChild, "bar", (String) null);

        assertEquals(anotherChild, list.get(0));

        payload = (JsonNode) anotherChild.getFeature(ElementData.class)
                .getPayload();
        assertNotNull(payload);

        assertEquals("bar", payload.get(NodeProperties.TYPE).asString());
    }

    @Test
    void insert_atIndexWithPayload_payloadIsSetAndElementIsInserted() {
        list.add(0, child, "foo", "bar");

        assertEquals(child, list.get(0));

        JsonNode payload = (JsonNode) child.getFeature(ElementData.class)
                .getPayload();
        assertNotNull(payload);

        assertEquals("foo", payload.get(NodeProperties.TYPE).asString());
        assertEquals("bar", payload.get(NodeProperties.PAYLOAD).asString());
    }

    @Test
    void iteratorAndSize_addTwoItems_methodsReturnCorrectValues() {
        list.append(child, "foo");
        StateNode anotherChild = new StateNode(ElementData.class);
        list.append(anotherChild, "bar");

        assertEquals(2, list.size());

        Set<StateNode> set = StreamSupport
                .stream(Spliterators.spliteratorUnknownSize(list.iterator(),
                        Spliterator.ORDERED), false)
                .collect(Collectors.toSet());
        assertEquals(2, set.size());

        set.remove(child);
        set.remove(anotherChild);

        assertEquals(0, set.size());
    }

    @Test
    void remove_withIndex_removesNodeAndPayload() {
        list.append(child, "foo");

        assertEquals(child, list.get(0));

        list.remove(0);

        assertEquals(0, list.size());
        assertEquals(-1, list.indexOf(child));

        JsonNode payload = (JsonNode) child.getFeature(ElementData.class)
                .getPayload();
        assertNull(payload);
    }

    @Test
    void clear_throw() {
        list.append(child, "foo");
        assertThrows(UnsupportedOperationException.class, () -> list.clear());
    }

}
