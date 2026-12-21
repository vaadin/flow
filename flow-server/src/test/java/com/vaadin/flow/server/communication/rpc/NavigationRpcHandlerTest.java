/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication.rpc;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.History;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.shared.JsonConstants;

public class NavigationRpcHandlerTest {

    private UI ui;
    private History.HistoryStateChangeHandler historyStateChangeHandler;
    private NavigationRpcHandler rpcHandler;
    private ObjectNode invocation;

    @Before
    public void setup() {
        ui = new UI();
        historyStateChangeHandler = Mockito
                .mock(History.HistoryStateChangeHandler.class);
        ui.getPage().getHistory()
                .setHistoryStateChangeHandler(historyStateChangeHandler);

        ui.add(new RouterLink());

        rpcHandler = new NavigationRpcHandler();
        invocation = JacksonUtils.createObjectNode();
        invocation.set(JsonConstants.RPC_NAVIGATION_LOCATION,
                JacksonUtils.createNode("foo"));
    }

    @Test
    public void handleRouterLinkClick_navigationTriggered() {
        invocation.put(JsonConstants.RPC_NAVIGATION_ROUTERLINK, true);
        rpcHandler.handle(ui, invocation);

        Mockito.verify(historyStateChangeHandler, Mockito.times(1))
                .onHistoryStateChange(
                        Mockito.any(History.HistoryStateChangeEvent.class));
    }

    @Test
    public void handleRouterLinkClick_uiIsInert_navigationTriggered() {
        ui.addModal(new RouterLink());
        ui.getInternals().getStateTree().collectChanges(nodeChange -> {
        });

        invocation.put(JsonConstants.RPC_NAVIGATION_ROUTERLINK, true);
        rpcHandler.handle(ui, invocation);

        Mockito.verify(historyStateChangeHandler, Mockito.times(1))
                .onHistoryStateChange(
                        Mockito.any(History.HistoryStateChangeEvent.class));
    }

    @Test
    public void handleHistoryChange_uiIsInert_navigationTriggered() {
        ui.addModal(new RouterLink());
        rpcHandler.handle(ui, invocation);

        Mockito.verify(historyStateChangeHandler, Mockito.times(1))
                .onHistoryStateChange(
                        Mockito.any(History.HistoryStateChangeEvent.class));
    }
}
