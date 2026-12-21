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
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.vaadin.flow.dom.ChildElementConsumer;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.Node;
import com.vaadin.flow.internal.StateNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AttachExistingElementFeatureTest {

    @Test
    void register_dataIsAvailaleByNode() {
        StateNode node = new StateNode();
        AttachExistingElementFeature feature = new AttachExistingElementFeature(
                node);

        Element element = Mockito.mock(Element.class);
        StateNode child = Mockito.mock(StateNode.class);
        ChildElementConsumer callback = Mockito
                .mock(ChildElementConsumer.class);
        Node<?> parent = Mockito.mock(Node.class);
        feature.register(parent, element, child, callback);

        Mockito.verify(child).setParent(node);

        assertEquals(callback, feature.getCallback(child));
        assertEquals(parent, feature.getParent(child));
        assertEquals(element, feature.getPreviousSibling(child));
    }

    @Test
    void forEachChild_register_registeredStatNodeIsAChild() {
        StateNode node = new StateNode();
        AttachExistingElementFeature feature = new AttachExistingElementFeature(
                node);

        Element element = Mockito.mock(Element.class);
        StateNode child = Mockito.mock(StateNode.class);
        ChildElementConsumer callback = Mockito
                .mock(ChildElementConsumer.class);
        Node<?> parent = Mockito.mock(Node.class);
        feature.register(parent, element, child, callback);

        List<StateNode> children = new ArrayList<>(1);
        feature.forEachChild(children::add);
        assertEquals(1, children.size());
        assertEquals(child, children.get(0));
    }

    @Test
    void unregister_dataIsNotAvailaleByNode() {
        StateNode node = new StateNode();
        AttachExistingElementFeature feature = new AttachExistingElementFeature(
                node);

        Element element = Mockito.mock(Element.class);
        StateNode child = Mockito.mock(StateNode.class);
        ChildElementConsumer callback = Mockito
                .mock(ChildElementConsumer.class);
        Node<?> parent = Mockito.mock(Node.class);
        feature.register(parent, element, child, callback);

        feature.unregister(child);

        assertNull(feature.getCallback(child));
        assertNull(feature.getParent(child));
        assertNull(feature.getPreviousSibling(child));
    }
}
