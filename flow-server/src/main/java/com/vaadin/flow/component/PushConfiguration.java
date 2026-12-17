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
package com.vaadin.flow.component;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import com.vaadin.flow.internal.PushUtil;
import com.vaadin.flow.internal.nodefeature.PushConfigurationMap;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.communication.AtmospherePushConnection;
import com.vaadin.flow.server.communication.PushConnection;
import com.vaadin.flow.server.communication.PushConnectionFactory;
import com.vaadin.flow.shared.communication.PushMode;
import com.vaadin.flow.shared.ui.Transport;

/**
 * Provides method for configuring the push channel.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public interface PushConfiguration extends Serializable {

    /**
     * Returns the mode of bidirectional ("push") communication that is used.
     *
     * @return The push mode.
     */
    PushMode getPushMode();

    /**
     * Sets the mode of bidirectional ("push") communication that should be
     * used.
     * <p>
     * Add-on developers should note that this method is only meant for the
     * application developer. An add-on should not set the push mode directly,
     * rather instruct the user to set it.
     *
     * @param pushMode
     *            The push mode to use.
     *
     * @throws IllegalArgumentException
     *             if the argument is null.
     * @throws IllegalStateException
     *             if push support is not available.
     */
    void setPushMode(PushMode pushMode);

    /**
     * Sets the servlet mapping to use for push requests.
     * <p>
     * This is only used when overriding the servlet mapping to use. Setting
     * this to null (the default) will use the default URL.
     *
     * @param pushServletMapping
     *            The servlet mapping to use for push
     * @since 23.3.5
     */
    void setPushServletMapping(String pushServletMapping);

    /**
     * Returns the servlet mapping to use for push requests.
     * <p>
     * This is only used when overriding the servlet mapping to use. Returns
     * null (the default) when the default URL is used.
     *
     * @return the servlet mapping to use for push requests, or null to use to
     *         default
     * @since 23.3.5
     */
    String getPushServletMapping();

    /**
     * Returns the primary transport type for push.
     * <p>
     * Note that if you set the transport type using
     * {@link #setParameter(String, String)} to an unsupported type this method
     * will return null. Supported types are defined by {@link Transport}.
     *
     * @return The primary transport type
     */
    Transport getTransport();

    /**
     * Sets the primary transport type for push.
     * <p>
     * Note that the new transport type will not be used until the push channel
     * is disconnected and reconnected if already active.
     *
     * @param transport
     *            The primary transport type
     */
    void setTransport(Transport transport);

    /**
     * Returns the fallback transport type for push, the first one if several
     * are set with {@link #setFallbackTransport(Transport, Transport...)}.
     * <p>
     * Note that if you set the transport type using
     * {@link #setParameter(String, String)} to an unsupported type this method
     * will return null. Supported types are defined by {@link Transport}.
     *
     * @return The fallback transport type
     */
    Transport getFallbackTransport();

    /**
     * Sets the fallback transport type for push. It replaces all fallback
     * transport types set before, also several set with
     * {@link #setFallbackTransport(Transport, Transport...)}.
     * <p>
     * Note that the new transport type will not be used until the push channel
     * is disconnected and reconnected if already active.
     * <p>
     * If the primary transport has worked before, the client tries it again 30
     * seconds after connecting over the fallback transport, doubles the wait
     * after each failed attempt and switches back once it works. A client that
     * never connected over the primary transport stays on the fallback. Set the
     * parameter {@code primaryTransportRetryInterval} (milliseconds, see
     * {@link #setParameter(String, String)}) to change the first wait, or to
     * {@code 0} to stay on the fallback transport.
     *
     * @param fallbackTransport
     *            The fallback transport type
     */
    void setFallbackTransport(Transport fallbackTransport);

    /**
     * Returns the fallback transport types for push, in the order the client
     * tries them. Like {@link #getFallbackTransport()}, it holds {@code null}
     * for a type set using {@link #setParameter(String, String)} that is not
     * defined by {@link Transport}.
     *
     * @return The fallback transport types as an unmodifiable list, empty if
     *         none is set
     */
    List<Transport> getFallbackTransports();

    /**
     * Sets several fallback transport types for push. When the primary
     * transport fails, the client tries them in the given order, each one when
     * the one before it fails too. The client skips a type equal to the one
     * before it, or for the first one equal to the primary transport, unless no
     * other is left. It replaces all fallback transport types set before.
     * <p>
     * The client moves on when a transport fails to connect, not when an
     * established connection is lost. A websocket that keeps closing shortly
     * after connecting also moves on once its reconnect attempts
     * ({@code maxWebsocketErrorRetries}) are used up. Long polling keeps
     * retrying and never moves on, so it can only be the last one. A
     * server-sent events connection that a proxy holds open without delivering
     * anything does not count as failed either, so the client does not move on
     * from it.
     * <p>
     * Switching back to the primary transport works as described for
     * {@link #setFallbackTransport(Transport)}; afterwards a failure starts
     * again with the first fallback transport.
     * <p>
     * The parameter {@code fallbackTransport} (see
     * {@link #getParameter(String)}) holds the identifiers as a comma separated
     * list, for example {@code "sse,long-polling"}.
     * <p>
     * Note that the new transport types will not be used until the push channel
     * is disconnected and reconnected if already active.
     *
     * @param firstFallback
     *            The fallback transport type to try first
     * @param additionalFallbacks
     *            The fallback transport types to try after it, in order
     * @throws IllegalArgumentException
     *             if a type is {@link Transport#WEBSOCKET_XHR}, which can only
     *             be the primary transport, or if
     *             {@link Transport#LONG_POLLING} is not the last one
     * @throws com.vaadin.experimental.DisabledFeatureException
     *             if a type is {@link Transport#SERVER_SENT_EVENTS} and its
     *             feature flag is not enabled
     * @throws NullPointerException
     *             if a type is {@code null}
     */
    void setFallbackTransport(Transport firstFallback,
            Transport... additionalFallbacks);

    /**
     * Returns the given parameter, if set.
     * <p>
     * This method provides low level access to push parameters and is typically
     * not needed for normal application development.
     *
     * @param parameter
     *            The parameter name
     * @return The parameter value or null if not set
     */
    String getParameter(String parameter);

    /**
     * Returns the parameters which have been defined.
     *
     * @return A collection of parameter names
     */
    Collection<String> getParameterNames();

    /**
     * Sets the given parameter.
     * <p>
     * This method provides low level access to push parameters and is typically
     * not needed for normal application development.
     *
     * @param parameter
     *            The parameter name
     * @param value
     *            The value
     */
    void setParameter(String parameter, String value);

    /**
     * Sets the factory that will be used to create new instances of
     * {@link PushConnection}.
     *
     * @param factory
     *            the factory that will be used to create new instances of
     *            {@link PushConnection}
     */
    void setPushConnectionFactory(PushConnectionFactory factory);

}

/**
 * The one and only implementation of {@link PushConfiguration}.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
class PushConfigurationImpl implements PushConfiguration {
    private final UI ui;
    private PushConnectionFactory pushConnectionFactory;

    PushConfigurationImpl(UI ui) {
        this.ui = ui;
        this.pushConnectionFactory = AtmospherePushConnection::new;
        getPushConfigurationMap().setTransport(Transport.WEBSOCKET_XHR);
        getPushConfigurationMap().setFallbackTransport(Transport.LONG_POLLING);
        getPushConfigurationMap().setPushMode(PushMode.DISABLED);
    }

    private PushConfigurationMap getPushConfigurationMap() {
        return ui.getInternals().getStateTree().getRootNode()
                .getFeature(PushConfigurationMap.class);
    }

    @Override
    public PushMode getPushMode() {
        return getPushConfigurationMap().getPushMode();
    }

    @Override
    public void setPushServletMapping(String pushServletMapping) {
        getPushConfigurationMap().setPushServletMapping(pushServletMapping);
    }

    @Override
    public String getPushServletMapping() {
        return getPushConfigurationMap().getPushServletMapping();
    }

    @Override
    public void setPushMode(PushMode pushMode) {
        if (pushMode == null) {
            throw new IllegalArgumentException("Push mode cannot be null");
        }

        VaadinSession session = ui.getSession();

        if (session == null) {
            throw new UIDetachedException(
                    "Cannot set the push mode for a detached UI");
        }

        session.checkHasLock();

        if (pushMode.isEnabled()
                && !session.getService().ensurePushAvailable()) {
            throw new IllegalStateException(
                    "Push is not available. See previous log messages for more information.");
        }

        PushMode oldMode = getPushConfigurationMap().getPushMode();
        if (oldMode != pushMode) {
            getPushConfigurationMap().setPushMode(pushMode);

            if (!oldMode.isEnabled() && pushMode.isEnabled()) {
                // The push connection is initially in a disconnected state;
                // the client will establish the connection
                ui.getInternals()
                        .setPushConnection(pushConnectionFactory.apply(ui));
            }
            // Nothing to do here if disabling push;
            // the client will close the connection
        }
    }

    @Override
    public Transport getTransport() {
        return getPushConfigurationMap().getTransport();
    }

    @Override
    public void setTransport(Transport transport) {
        checkTransportEnabled(transport);
        getPushConfigurationMap().setTransport(transport);
    }

    @Override
    public Transport getFallbackTransport() {
        return getPushConfigurationMap().getFallbackTransport();
    }

    @Override
    public void setFallbackTransport(Transport fallbackTransport) {
        checkTransportEnabled(fallbackTransport);
        getPushConfigurationMap().setFallbackTransport(fallbackTransport);
    }

    @Override
    public List<Transport> getFallbackTransports() {
        return getPushConfigurationMap().getFallbackTransports();
    }

    @Override
    public void setFallbackTransport(Transport firstFallback,
            Transport... additionalFallbacks) {
        checkTransportEnabled(firstFallback);
        for (Transport fallbackTransport : additionalFallbacks) {
            checkTransportEnabled(fallbackTransport);
        }
        getPushConfigurationMap().setFallbackTransport(firstFallback,
                additionalFallbacks);
    }

    /**
     * Checks that the given transport can be used, i.e. that the feature flag
     * guarding an experimental transport is enabled. An experimental transport
     * is also rejected when there is no service to read the feature flags from,
     * for example for a UI that is not attached to a session.
     *
     * @param transport
     *            the transport to check
     */
    private void checkTransportEnabled(Transport transport) {
        VaadinSession session = ui.getSession();
        VaadinService service = session == null ? VaadinService.getCurrent()
                : session.getService();
        PushUtil.checkTransportEnabled(transport,
                service == null ? null : service.getContext());
    }

    @Override
    public String getParameter(String parameter) {
        return getPushConfigurationMap().getParameter(parameter);
    }

    @Override
    public void setParameter(String parameter, String value) {
        getPushConfigurationMap().setParameter(parameter, value);

    }

    @Override
    public Collection<String> getParameterNames() {
        return getPushConfigurationMap().getParameterNames();
    }

    @Override
    public void setPushConnectionFactory(
            PushConnectionFactory pushConnectionFactory) {
        this.pushConnectionFactory = Objects.requireNonNull(
                pushConnectionFactory,
                "Push connection factory must not be null");
    }
}
