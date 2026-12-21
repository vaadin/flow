/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication.rpc;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.nodefeature.ElementChildrenList;
import com.vaadin.flow.internal.nodefeature.ReturnChannelMap;
import com.vaadin.flow.internal.nodefeature.ReturnChannelRegistration;
import com.vaadin.flow.server.communication.ReturnChannelHandler;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ReturnChannelHandlerTest {
    private MockUI ui = new MockUI();

    private AtomicReference<JsonNode> observedArguments = new AtomicReference<>();
    private SerializableConsumer<ArrayNode> observingConsumer = arguments -> {
        assertNotNull(arguments, "Arguments should not be null");
        assertNull(observedArguments.getAndSet(arguments),
                "There should be no previous arguments");
    };

    private ArrayNode args = JacksonUtils.createArrayNode();

    @Test
    void happyPath_everythingWorks() {
        ReturnChannelRegistration registration = registerUiChannel();

        handleMessage(registration);

        assertSame(args, observedArguments.get(),
                "Handler should have been invoked with the given arguments.");
    }

    @Test
    void noReturnChannelMap_invocationIgnored() {
        StateNode nodeWithoutMap = new StateNode();

        ui.getElement().getNode().getFeature(ElementChildrenList.class).add(0,
                nodeWithoutMap);

        handleMessage(nodeWithoutMap.getId(), 0);

        // Nothing to assert, just checking that no exception is thrown
    }

    @Test
    void returnChannelMapNotInitialized_noInitializedAfterInvocation() {
        handleMessage(ui.getElement().getNode().getId(), 0);

        assertFalse(ui.getElement().getNode()
                .getFeatureIfInitialized(ReturnChannelMap.class).isPresent(),
                "Feature should not be initialized");
    }

    @Test
    void unregisteredChannel_invocationIgnored() {
        ReturnChannelRegistration registration = registerUiChannel();
        registration.remove();

        handleMessage(registration);

        assertNull(observedArguments.get(),
                "Channel handler should not be called");
    }

    @Test
    void disabledElement_defaultRegistration_invocationIgnored() {
        ReturnChannelRegistration registration = registerUiChannel();

        ui.setEnabled(false);

        handleMessage(registration);

        assertNull(observedArguments.get(),
                "Channel handler should not be called");
    }

    @Test
    void disabledElement_registrationAlwaysAllowed_invocationProcessed() {
        ReturnChannelRegistration registration = registerUiChannel();
        registration.setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);

        ui.setEnabled(false);

        handleMessage(registration);

        assertNotNull(observedArguments.get(),
                "Channel handler should be called");
    }

    @Test
    void modalComponent_registrationExists_invocationProcessed() {
        ReturnChannelRegistration registration = registerUiChannel();

        Div modal = new Div();
        ui.addModal(modal);

        handleMessage(registration);

        assertNotNull(observedArguments.get(),
                "Channel handler should be called");
    }

    @Test
    void modalComponent_unregisteredChannel_invocationIgnored() {
        ReturnChannelRegistration registration = registerUiChannel();
        registration.remove();

        Div modal = new Div();
        ui.addModal(modal);

        handleMessage(registration);

        assertNull(observedArguments.get(),
                "Channel handler should not be called");
    }

    private void handleMessage(ReturnChannelRegistration registration) {
        handleMessage(registration.getStateNodeId(),
                registration.getChannelId());
    }

    private ReturnChannelRegistration registerUiChannel() {
        ReturnChannelRegistration registration = ui.getElement().getNode()
                .getFeature(ReturnChannelMap.class)
                .registerChannel(observingConsumer);
        return registration;
    }

    private void handleMessage(int nodeId, int channelId) {
        JsonNode invocationJson = createInvocationJson(nodeId, channelId);

        new ReturnChannelHandler().handle(ui, invocationJson);
    }

    private JsonNode createInvocationJson(int stateNodeId, int channelId) {
        ObjectNode invocationJson = JacksonUtils.createObjectNode();

        invocationJson.put(JsonConstants.RPC_NODE, stateNodeId);
        invocationJson.put(JsonConstants.RPC_CHANNEL, channelId);
        invocationJson.set(JsonConstants.RPC_CHANNEL_ARGUMENTS, args);

        return invocationJson;
    }

    @Tag("div")
    private class Div extends Component {
    }
}
