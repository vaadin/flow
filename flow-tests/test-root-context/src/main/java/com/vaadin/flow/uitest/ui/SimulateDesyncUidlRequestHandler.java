/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.communication.ServerRpcHandler;
import com.vaadin.flow.server.communication.UidlRequestHandler;

/**
 * Custom UidlRequestHandler that can simulate a desync by throwing
 * MessageIdSyncException when enabled.
 */
public class SimulateDesyncUidlRequestHandler extends UidlRequestHandler {

    /**
     * Session attribute key for the desync simulation flag.
     */
    public static final String SIMULATE_DESYNC_ATTR = "simulateDesync";

    /**
     * Enables desync simulation for the given session. The next RPC request in
     * this session will throw a MessageIdSyncException.
     */
    public static void enableDesync(VaadinSession session) {
        session.setAttribute(SIMULATE_DESYNC_ATTR, Boolean.TRUE);
    }

    /**
     * Disables desync simulation for the given session.
     */
    public static void disableDesync(VaadinSession session) {
        session.setAttribute(SIMULATE_DESYNC_ATTR, null);
    }

    /**
     * Checks if desync simulation is enabled for the given session.
     */
    public static boolean isDesyncEnabled(VaadinSession session) {
        return Boolean.TRUE.equals(session.getAttribute(SIMULATE_DESYNC_ATTR));
    }

    @Override
    protected ServerRpcHandler createRpcHandler() {
        return new ServerRpcHandler() {
            @Override
            public void handleRpc(UI ui, String message, VaadinRequest request)
                    throws InvalidUIDLSecurityKeyException,
                    MessageIdSyncException {
                VaadinSession session = ui.getSession();
                if (isDesyncEnabled(session)) {
                    // Reset the flag so subsequent requests work normally
                    // This simulates a one-time sync error (like after pod
                    // crash)
                    disableDesync(session);

                    // Simulate the client being ahead of the server
                    // by throwing a MessageIdSyncException
                    int expectedId = ui.getInternals()
                            .getLastProcessedClientToServerId() + 1;
                    int receivedId = expectedId + 100;
                    throw new MessageIdSyncException(expectedId, receivedId);
                }
                super.handleRpc(ui, message, request);
            }
        };
    }
}
