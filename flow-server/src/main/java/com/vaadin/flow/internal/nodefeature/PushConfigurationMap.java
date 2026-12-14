/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.internal.nodefeature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import com.vaadin.flow.component.PushConfiguration;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.server.communication.PushConnectionFactory;
import com.vaadin.flow.shared.communication.PushMode;
import com.vaadin.flow.shared.ui.Transport;

/**
 * Map for storing the push configuration for a UI.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class PushConfigurationMap extends NodeMap implements PushConfiguration {
    // Implements PushConfiguration to get javadocs...

    /**
     * Map for storing push parameters.
     *
     * @author Vaadin Ltd
     */
    public static class PushConfigurationParametersMap extends NodeMap {

        /**
         * Creates a new map for the given node.
         *
         * @param node
         *            the node that the map belongs to
         */
        public PushConfigurationParametersMap(StateNode node) {
            super(node);
        }

    }

    public static final String TRANSPORT_KEY = "transport";
    public static final String FALLBACK_TRANSPORT_KEY = "fallbackTransport";
    public static final String PUSH_SERVLET_MAPPING_KEY = "pushServletMapping";
    public static final String PUSHMODE_KEY = "pushMode";
    public static final String ALWAYS_USE_XHR_TO_SERVER = "alwaysXhrToServer";
    public static final String PARAMETERS_KEY = "parameters";

    /**
     * Creates a new map for the given node.
     *
     * @param node
     *            the node that the map belongs to
     */
    public PushConfigurationMap(StateNode node) {
        super(node);
    }

    @Override
    public void setTransport(Transport transport) {
        if (transport == Transport.WEBSOCKET_XHR) {
            getParameters().put(TRANSPORT_KEY,
                    Transport.WEBSOCKET.getIdentifier());
            put(ALWAYS_USE_XHR_TO_SERVER, true);
        } else {
            getParameters().put(TRANSPORT_KEY, transport.getIdentifier());
            remove(ALWAYS_USE_XHR_TO_SERVER);
        }
    }

    private NodeMap getParameters() {
        if (!contains(PARAMETERS_KEY)) {
            put(PARAMETERS_KEY,
                    new StateNode(PushConfigurationParametersMap.class));
        }

        return ((StateNode) get(PARAMETERS_KEY))
                .getFeature(PushConfigurationParametersMap.class);
    }

    @Override
    public Transport getTransport() {
        if (!getParameters().contains(TRANSPORT_KEY)) {
            return null;
        }

        Transport tr = Transport
                .getByIdentifier(getParameters().get(TRANSPORT_KEY).toString());
        if (tr == Transport.WEBSOCKET && contains(ALWAYS_USE_XHR_TO_SERVER)) {
            return Transport.WEBSOCKET_XHR;
        } else {
            return tr;
        }
    }

    @Override
    public void setFallbackTransport(Transport fallbackTransport) {
        setFallbackTransport(fallbackTransport, new Transport[0]);
    }

    @Override
    public void setFallbackTransport(Transport firstFallback,
            Transport... additionalFallbacks) {
        List<Transport> fallbackTransports = new ArrayList<>();
        fallbackTransports.add(firstFallback);
        fallbackTransports.addAll(Arrays.asList(additionalFallbacks));
        if (fallbackTransports.contains(Transport.WEBSOCKET_XHR)) {
            throw new IllegalArgumentException(
                    "WEBSOCKET_XHR can only be used as primary transport");
        }
        // Long polling retries without end, the client never gets past it
        int longPolling = fallbackTransports.indexOf(Transport.LONG_POLLING);
        if (longPolling >= 0 && longPolling < fallbackTransports.size() - 1) {
            throw new IllegalArgumentException(
                    "LONG_POLLING can only be used as the last fallback transport");
        }
        // The client reads the fallback transports as a comma separated list
        getParameters().put(FALLBACK_TRANSPORT_KEY,
                fallbackTransports.stream().map(Transport::getIdentifier)
                        .collect(Collectors.joining(",")));
    }

    @Override
    public Transport getFallbackTransport() {
        List<Transport> fallbackTransports = getFallbackTransports();
        return fallbackTransports.isEmpty() ? null : fallbackTransports.get(0);
    }

    @Override
    public List<Transport> getFallbackTransports() {
        if (!getParameters().contains(FALLBACK_TRANSPORT_KEY)) {
            return List.of();
        }
        return Arrays.stream(getParameters().get(FALLBACK_TRANSPORT_KEY)
                .toString().split(",")).map(Transport::getByIdentifier)
                .toList();
    }

    @Override
    public void setPushServletMapping(String pushServletMapping) {
        put(PUSH_SERVLET_MAPPING_KEY, pushServletMapping);
    }

    @Override
    public String getPushServletMapping() {
        return getOrDefault(PUSH_SERVLET_MAPPING_KEY, null);
    }

    @Override
    public void setPushMode(PushMode pushMode) {
        put(PUSHMODE_KEY, pushMode.name());
    }

    @Override
    public PushMode getPushMode() {
        return PushMode.valueOf(get(PUSHMODE_KEY).toString());
    }

    @Override
    public String getParameter(String key) {
        return (String) getParameters().get(key);
    }

    @Override
    public void setParameter(String key, String value) {
        getParameters().put(key, value);
    }

    @Override
    public Collection<String> getParameterNames() {
        return getParameters().keySet();
    }

    @Override
    public void setPushConnectionFactory(PushConnectionFactory factory) {
        throw new UnsupportedOperationException(
                "Setting push connection factory is not supported");
    }
}
