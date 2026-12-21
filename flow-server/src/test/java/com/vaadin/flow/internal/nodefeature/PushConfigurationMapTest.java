/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import java.util.Arrays;
import java.util.Collection;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.shared.ui.Transport;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PushConfigurationMapTest
        extends AbstractNodeFeatureTest<PushConfigurationMap> {

    private PushConfigurationMap ns = createFeature();

    @Test
    void transportWebsocket() {
        ns.setTransport(Transport.WEBSOCKET);
        assertEquals(Transport.WEBSOCKET.getIdentifier(),
                ns.getParameter("transport"));
        assertFalse(ns.contains(PushConfigurationMap.ALWAYS_USE_XHR_TO_SERVER));
        assertEquals(Transport.WEBSOCKET, ns.getTransport());
    }

    @Test
    void transportLongPolling() {
        ns.setTransport(Transport.LONG_POLLING);
        assertEquals(Transport.LONG_POLLING.getIdentifier(),
                ns.getParameter("transport"));
        assertFalse(ns.contains(PushConfigurationMap.ALWAYS_USE_XHR_TO_SERVER));
        assertEquals(Transport.LONG_POLLING, ns.getTransport());
    }

    @Test
    void transportLongWebsocketXHR() {
        ns.setTransport(Transport.WEBSOCKET_XHR);
        assertEquals(Transport.WEBSOCKET.getIdentifier(),
                ns.getParameter("transport"));
        assertTrue((Boolean) ns
                .get(PushConfigurationMap.ALWAYS_USE_XHR_TO_SERVER));
        assertEquals(Transport.WEBSOCKET_XHR, ns.getTransport());
    }

    @Test
    void fallbackTransportLongPolling() {
        ns.setFallbackTransport(Transport.LONG_POLLING);
        assertEquals(Transport.LONG_POLLING.getIdentifier(),
                ns.getParameter("fallbackTransport"));
        assertEquals(Transport.LONG_POLLING, ns.getFallbackTransport());
    }

    @Test
    void fallbackTransportWebsocket() {
        ns.setFallbackTransport(Transport.WEBSOCKET);
        assertEquals(Transport.WEBSOCKET.getIdentifier(),
                ns.getParameter("fallbackTransport"));
        assertEquals(Transport.WEBSOCKET, ns.getFallbackTransport());
    }

    @Test
    void fallbackTransportWebsocketXHR() {
        assertThrows(IllegalArgumentException.class, () -> {
            ns.setFallbackTransport(Transport.WEBSOCKET_XHR);
        });
    }

    @Test
    void parameterNames() {
        ns.setParameter("foo", "bar");
        assertArrayEquals(new String[] { "foo" },
                ns.getParameterNames().toArray());

        ns.setTransport(Transport.WEBSOCKET);
        ns.setFallbackTransport(Transport.LONG_POLLING);

        String[] expected = new String[] { "foo", "transport",
                "fallbackTransport" };
        Collection<String> paramNames = ns.getParameterNames();
        String[] actual = paramNames.toArray(new String[paramNames.size()]);

        // getParmeterNames does not guarantee order
        Arrays.sort(expected);
        Arrays.sort(actual);
        assertArrayEquals(expected, actual);
    }

}
