/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication.rpc;

import java.util.HashMap;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.internal.nodefeature.ElementData;
import com.vaadin.flow.shared.JsonConstants;

import static org.junit.jupiter.api.Assertions.assertThrows;

class AttachTemplateChildRpcHandlerTest {

    @Test
    void handleNode_attachById_elementNotFound() {
        assertThrows(IllegalStateException.class, () -> {
            doHandleNode_attach_elementNotFound(JacksonUtils.createNode("id"));
        });
    }

    @Test
    void handleNode_attachCustomElement_elementNotFound() {
        assertThrows(IllegalStateException.class, () -> {
            doHandleNode_attach_elementNotFound(JacksonUtils.nullNode());
        });
    }

    @Test
    void handleNode_attachByIdExistingRequest_throwReservedId() {
        assertThrows(IllegalStateException.class, () -> {
            doHandleNode_attach_throwReservedId(JacksonUtils.createNode(2));
        });
    }

    @Test
    void handleNode_attachCustonElementCustomId_throwReservedId() {
        assertThrows(IllegalStateException.class, () -> {
            doHandleNode_attach_throwReservedId(JacksonUtils.nullNode());
        });
    }

    @Test
    void handleNode_success_throwIllegalInvocation() {
        assertThrows(IllegalArgumentException.class, () -> {
            assertHandleNode(1, JacksonUtils.createNode("id"));
        });
    }

    private void doHandleNode_attach_elementNotFound(JsonNode id) {
        assertHandleNode(-1, id);
    }

    private void doHandleNode_attach_throwReservedId(JsonNode id) {
        assertHandleNode(2, id);
    }

    private void assertHandleNode(int assignedId, JsonNode id) {
        AttachTemplateChildRpcHandler handler = new AttachTemplateChildRpcHandler();

        int requestedId = 1;
        ObjectNode object = JacksonUtils.createObjectNode();
        object.put(JsonConstants.RPC_ATTACH_REQUESTED_ID, requestedId);
        object.put(JsonConstants.RPC_ATTACH_ASSIGNED_ID, assignedId);
        object.set(JsonConstants.RPC_ATTACH_ID, id);

        StateNode node = Mockito.mock(StateNode.class);
        StateNode parentNode = Mockito.mock(StateNode.class);
        StateTree tree = Mockito.mock(StateTree.class);
        Mockito.when(node.getOwner()).thenReturn(tree);
        Mockito.when(node.getParent()).thenReturn(parentNode);
        Mockito.when(tree.getNodeById(requestedId)).thenReturn(node);
        Mockito.when(node.getChangeTracker(Mockito.any(), Mockito.any()))
                .thenReturn(new HashMap<>());

        ElementData data = new ElementData(node);
        data.setTag("foo");
        Mockito.when(node.getFeature(ElementData.class)).thenReturn(data);

        Mockito.when(parentNode.getId()).thenReturn(3);

        handler.handleNode(node, object);
    }

}
