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
package com.vaadin.flow.server.communication;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

import org.atmosphere.cpr.AtmosphereRequest;
import org.atmosphere.cpr.AtmosphereResource;
import org.atmosphere.cpr.AtmosphereResource.TRANSPORT;
import org.atmosphere.cpr.AtmosphereResourceEvent;
import org.atmosphere.cpr.AtmosphereResourceImpl;
import org.atmosphere.cpr.FrameworkConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.internal.BrowserLiveReload;
import com.vaadin.flow.internal.BrowserLiveReloadAccessor;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.SessionLockScope;
import com.vaadin.flow.server.ErrorEvent;
import com.vaadin.flow.server.HandlerHelper;
import com.vaadin.flow.server.RequestBodyTooLargeException;
import com.vaadin.flow.server.SessionExpiredException;
import com.vaadin.flow.server.SynchronizedRequestHandler;
import com.vaadin.flow.server.SystemMessages;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.communication.ServerRpcHandler.ClientResentPayloadException;
import com.vaadin.flow.server.communication.ServerRpcHandler.InvalidUIDLSecurityKeyException;
import com.vaadin.flow.server.communication.ServerRpcHandler.MessageIdSyncException;
import com.vaadin.flow.server.dau.DAUUtils;
import com.vaadin.flow.server.dau.DauEnforcementException;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.shared.communication.PushMode;

/**
 * Handles incoming push connections and messages and dispatches them to the
 * correct {@link UI}/ {@link AtmospherePushConnection}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class PushHandler {

    private int longPollingSuspendTimeout = -1;

    /**
     * Buffer for disconnected resource UUIDs. Key is UUID and value is a
     * timestamp in milliseconds. UUIDs in this map are only needed for short
     * time for handling session expiration.
     */
    private final Map<String, Long> disconnectedUuidBuffer = new ConcurrentHashMap<>();

    /**
     * The connections that are being held until the service has been
     * initialized. A connection is in here from the moment it is held until the
     * request that establishes it has been run, it is lost, or the service it
     * was held for goes away.
     * <p>
     * Keyed by the resource itself rather than by its uuid, which is the
     * client's tracking id and is therefore the same for every connection the
     * client makes, and by identity, as resources compare equal by that uuid.
     * <p>
     * A lock on a connection in here is always taken before the lock on this
     * map, never the other way around.
     */
    private final Map<AtmosphereResource, HeldConnection> heldConnections = Collections
            .synchronizedMap(new IdentityHashMap<>());

    /**
     * A push request that is being held until the service has been initialized.
     */
    private static final class HeldConnection {

        /**
         * Held while the request runs, so that a message arriving meanwhile
         * waits for the connection to be established instead of being answered
         * as if it never would be.
         */
        private final ReentrantLock lock = new ReentrantLock();

        /**
         * Set when the connection has been given up on before it was
         * established. Guarded by {@link #lock}.
         */
        private boolean cancelled;
    }

    private VaadinServletService service;

    /**
     * Callback interface used internally to process an event with the
     * corresponding UI properly locked.
     */
    interface PushEventCallback {

        /**
         * The callback method.
         *
         * @param resource
         *            the Atmosphere resource
         * @param ui
         *            the UI instance
         * @throws IOException
         *             thrown if something goes wrong
         */
        void run(AtmosphereResource resource, UI ui) throws IOException;
    }

    /**
     * Callback used when we receive a request to establish a push channel for a
     * UI. Associate the AtmosphereResource with the UI and leave the connection
     * open by calling resource.suspend(). If there is a pending push, send it
     * now.
     */
    private final PushEventCallback establishCallback = (resource, ui) -> {
        getLogger().debug(
                "New push connection for resource {} with transport {}",
                resource.uuid(), resource.transport());

        resource.getResponse().setContentType("text/plain; charset=UTF-8");

        VaadinSession session = ui.getSessionOrThrow();
        String requestToken = resource.getRequest()
                .getParameter(ApplicationConstants.PUSH_ID_PARAMETER);
        if (!isPushIdValid(session, requestToken)) {
            getLogger().warn(
                    "Invalid identifier in new connection received from {}",
                    resource.getRequest().getRemoteHost());
            // Refresh on client side, create connection just for
            // sending a message
            sendRefreshAndDisconnect(resource);
            return;
        }

        suspend(resource);

        AtmospherePushConnection connection = getConnectionForUI(ui);
        assert (connection != null);
        connection.connect(resource);
    };

    /**
     * Callback used when we receive a UIDL request through Atmosphere. If the
     * push channel is bidirectional (websockets), the request was sent via the
     * same channel. Otherwise, the client used a separate AJAX request. Handle
     * the request and send changed UI state via the push channel (we do not
     * respond to the request directly.)
     */
    private final PushEventCallback receiveCallback = (resource, ui) -> {
        getLogger().debug("Received message from resource {}", resource.uuid());

        AtmosphereRequest req = resource.getRequest();

        AtmospherePushConnection connection = getConnectionForUI(ui);

        assert connection != null : "Got push from the client "
                + "even though the connection does not seem to be "
                + "valid. This might happen if a HttpSession is "
                + "serialized and deserialized while the push "
                + "connection is kept open or if the UI has a "
                + "connection of unexpected type.";

        Reader reader = AtmospherePushConnection.receiveMessage(resource,
                req.getReader(), connection);
        if (reader == null) {
            // The whole message was not yet received
            return;
        }

        // Should be set up by caller
        VaadinRequest vaadinRequest = VaadinService.getCurrentRequest();
        assert vaadinRequest != null;

        try {
            new ServerRpcHandler().handleRpc(ui,
                    SynchronizedRequestHandler.getRequestBody(reader,
                            SynchronizedRequestHandler
                                    .getMaxRequestBodySize(vaadinRequest)),
                    vaadinRequest);
            connection.push(false);
        } catch (ClientResentPayloadException e) {
            // The client re-sent a message the server has already handled, for
            // example after the push channel was reconnected. Send the response
            // of that message again instead of failing, as the XHR path does.
            getLogger().debug(
                    "Client re-sent an already handled message, re-sending the previous response",
                    e);
            connection.resendLastResponse();
        } catch (RequestBodyTooLargeException e) {
            getLogger().warn(
                    "Rejected a push message with a body larger than the "
                            + "configured maximum of {} characters",
                    e.getMaxBodySize());
            sendRefreshAndDisconnect(resource);
        } catch (JacksonException e) {
            getLogger().error("Error writing JSON to response", e);
            // Refresh on client side
            sendRefreshAndDisconnect(resource);
        } catch (InvalidUIDLSecurityKeyException e) {
            getLogger().debug(
                    "Invalid cross-site request forgery protection key received from {}: {}",
                    resource.getRequest().getRemoteHost(), e.getMessage());
            // Refresh on client side
            sendRefreshAndDisconnect(resource);
        } catch (MessageIdSyncException e) {
            getLogger().warn(
                    "Message ID sync error. Expected: {}, received: {}",
                    e.getExpectedId(), e.getReceivedId());
            SystemMessages msgs = service.getSystemMessages(
                    HandlerHelper.findLocale(null, vaadinRequest),
                    vaadinRequest);
            sendNotificationAndDisconnect(resource,
                    VaadinService.createCriticalNotificationJSON(
                            msgs.getSyncErrorCaption(),
                            msgs.getSyncErrorMessage(), null,
                            msgs.getSyncErrorURL()));
        } catch (DauEnforcementException e) {
            getLogger().warn(
                    "Daily Active User limit reached. Blocking new user request");
            String json = DAUUtils.jsonEnforcementResponse(vaadinRequest, e);
            sendNotificationAndDisconnect(resource, json);
        }

    };

    /**
     * Creates an instance connected to the given service.
     *
     * @param service
     *            the service this handler belongs to
     */
    public PushHandler(VaadinServletService service) {
        this.service = service;
    }

    /**
     * Suspends the given resource
     *
     * @param resource
     *            the resource to suspend
     */
    protected void suspend(AtmosphereResource resource) {
        if (resource.transport() == TRANSPORT.LONG_POLLING) {
            resource.suspend(getLongPollingSuspendTimeout());
        } else {
            resource.suspend(-1);
        }
    }

    /**
     * Invokes a command with the current service and session set.
     *
     * @param resource
     *            the atmosphere resource for the current request
     * @param command
     *            the command to run
     */
    void callWithServiceAndSession(final AtmosphereResource resource,
            final Consumer<AtmosphereRequest> command) {
        AtmosphereRequest req = resource.getRequest();
        VaadinServletRequest vaadinRequest = new VaadinServletRequest(req,
                service);
        service.setCurrentInstances(vaadinRequest, null);
        VaadinSession session = null;
        try {
            session = service.findVaadinSession(vaadinRequest);
            VaadinSession.setCurrent(session);
        } catch (SessionExpiredException e) {
            // Call without a session
        }
        try {
            command.accept(req);
        } finally {
            CurrentInstance.clearAll();
        }
    }

    /**
     * Find the UI for the atmosphere resource, lock it and invoke the callback.
     *
     * @param resource
     *            the atmosphere resource for the current request
     * @param callback
     *            the push callback to call when a UI is found and locked
     */
    void callWithUi(final AtmosphereResource resource,
            final PushEventCallback callback) {
        AtmosphereRequest req = resource.getRequest();
        VaadinServletRequest vaadinRequest = new VaadinServletRequest(req,
                service);
        VaadinSession session = null;

        boolean isWebsocket = resource.transport() == TRANSPORT.WEBSOCKET;
        if (isWebsocket) {
            // For any HTTP request we have already started the request in the
            // servlet
            if (callback == receiveCallback) {
                // Allow DAU tracking only for received messages, as websocket
                // connection is not considered a user interaction
                // Executing through TrackableRequest causes no side effects
                // when DAU is not enabled.
                DAUUtils.TrackableOperation.INSTANCE.execute(() -> {
                    service.requestStart(vaadinRequest, null);
                });
            } else {
                service.requestStart(vaadinRequest, null);
            }
        }
        try {
            try {
                session = service.findVaadinSession(vaadinRequest);
                assert VaadinSession.getCurrent() == session;
            } catch (SessionExpiredException e) {
                // Handled below in the same way as a missing session
                getLogger().debug("Session expired for push request", e);
            }
            if (session == null) {
                if (!isResourceDisconnected(resource)) {
                    sendNotificationAndDisconnect(resource,
                            VaadinService.createSessionExpiredJSON(true));
                }
                return;
            }
            cleanDisconnectedUuidBuffer(resource);

            // With UI locking, only the UI is locked, see VaadinSession
            UI lockedUI = session.isUILockingEnabled()
                    ? service.findUI(session, vaadinRequest)
                    : null;
            try (SessionLockScope lock = SessionLockScope
                    .lockForUI(session, lockedUI)
                    .onUnlockFailure(PushHandler::logUnlockFailure)) {
                UI ui = null;
                /*
                 * The catch blocks of the try-with-resources statement would
                 * run after the session is unlocked, but the error handling
                 * needs the lock.
                 */
                try {
                    ui = session.isUILockingEnabled() ? lockedUI
                            : service.findUI(vaadinRequest);
                    assert UI.getCurrent() == ui;

                    if (ui == null) {
                        sendNotificationAndDisconnect(resource,
                                VaadinService.createUINotFoundJSON(true));
                    } else {
                        callback.run(resource, ui);
                    }
                } catch (final IOException e) {
                    service.recordRequestFailure(vaadinRequest, e);
                    callErrorHandler(session, e);
                } catch (final Exception e) {
                    SystemMessages msg = service.getSystemMessages(
                            HandlerHelper.findLocale(null, vaadinRequest),
                            vaadinRequest);

                    AtmosphereResource errorResource = resource;
                    if (ui != null
                            && ui.getInternals().getPushConnection() != null) {
                        /*
                         * We MUST use the opened push connection if there is
                         * one. Otherwise we will write the response to the
                         * wrong request when using streaming (the client ->
                         * server request instead of the opened push channel)
                         */
                        errorResource = ((AtmospherePushConnection) ui
                                .getInternals().getPushConnection())
                                .getResource();
                    }

                    sendNotificationAndDisconnect(errorResource,
                            VaadinService.createCriticalNotificationJSON(
                                    msg.getInternalErrorCaption(),
                                    msg.getInternalErrorMessage(), null,
                                    msg.getInternalErrorURL()));
                    service.recordRequestFailure(vaadinRequest, e);
                    callErrorHandler(session, e);
                }
            }
        } finally {
            try {
                if (isWebsocket) {
                    service.requestEnd(vaadinRequest, null, session);
                }
            } catch (Exception e) {
                getLogger().warn("Error while ending request", e);

                // can't call ErrorHandler, we don't have a lock
            }
        }
    }

    private void cleanDisconnectedUuidBuffer(AtmosphereResource resource) {
        // remove given resource uuid and also all uuid's that were disconnected
        // more than ten seconds ago.
        disconnectedUuidBuffer.remove(resource.uuid());
        Long now = System.currentTimeMillis();
        disconnectedUuidBuffer.entrySet().stream()
                .filter(entry -> (now - entry.getValue()) > 10000)
                .map(Map.Entry::getKey).toList()
                .forEach(disconnectedUuidBuffer::remove);
    }

    private boolean isResourceDisconnected(AtmosphereResource resource) {
        return disconnectedUuidBuffer.containsKey(resource.uuid());
    }

    /**
     * Call the session's error handler.
     */
    private void callErrorHandler(VaadinSession session, Exception e) {
        session.getErrorHandler().error(new ErrorEvent(e));
    }

    private static AtmospherePushConnection getConnectionForUI(UI ui) {
        PushConnection pushConnection = ui.getInternals().getPushConnection();
        if (pushConnection instanceof AtmospherePushConnection) {
            return (AtmospherePushConnection) pushConnection;
        } else {
            return null;
        }
    }

    void connectionLost(AtmosphereResourceEvent event) {
        /*
         * There are two ways being called here: one is from
         * VaadinService:handleRequest (via several interim calls), another is
         * directly from Atmosphere (PushAtmosphereHandler,
         * AtmosphereResourceListener::onDisconnect).
         *
         * In the first case everything will be cleaned up out of the box. In
         * the second case "clear" should be done here otherwise instances will
         * stay in the threads.
         */
        boolean needsClear = VaadinSession.getCurrent() == null;
        try {
            handleConnectionLost(event);
        } finally {
            if (needsClear) {
                CurrentInstance.clearAll();
            }
        }
    }

    private VaadinSession handleConnectionLost(AtmosphereResourceEvent event) {
        if (event == null) {
            getLogger().error("Could not get event. This should never happen.");
            return null;
        }
        // We don't want to use callWithUi here, as it assumes there's a client
        // request active and does requestStart and requestEnd among other
        // things.

        AtmosphereResource resource = event.getResource();
        if (resource == null) {
            return null;
        }

        releaseHeldConnection(resource);

        // In development mode we may have a live-reload push channel
        // that should be closed.

        Optional<BrowserLiveReload> liveReload = Optional.empty();
        try {
            liveReload = BrowserLiveReloadAccessor
                    .getLiveReloadFromService(service);
        } catch (IllegalStateException e) {
            getLogger().debug(
                    "Could not get live-reload push channel to close it.", e);
        }
        if (isDebugWindowConnection(resource) && liveReload.isPresent()
                && liveReload.get().isLiveReload(resource)) {
            liveReload.get().onDisconnect(resource);
            return null;
        }

        disconnectedUuidBuffer.put(resource.uuid(), System.currentTimeMillis());

        VaadinServletRequest vaadinRequest = new VaadinServletRequest(
                resource.getRequest(), service);

        VaadinSession session = null;
        try {
            session = service.findVaadinSession(vaadinRequest);
        } catch (SessionExpiredException e) {
            // This happens at least if the server is restarted without
            // preserving the session. After restart the client reconnects, gets
            // a session expired notification and then closes the connection and
            // ends up here
            getLogger().debug(
                    "Session expired before push disconnect event was received",
                    e);
            return session;
        }
        if (session == null) {
            getLogger().debug("No session found for the push disconnect event");
            return null;
        }

        // With UI locking, only the UI is locked, see VaadinSession
        UI lockedUI = session.isUILockingEnabled()
                ? findUIForDisconnect(service, session, vaadinRequest, resource)
                : null;
        try (SessionLockScope lock = SessionLockScope
                .lockForUI(session, lockedUI)
                .onUnlockFailure(PushHandler::logUnlockFailure)) {
            UI ui;
            try {
                VaadinSession.setCurrent(session);
                // Sets UI.currentInstance
                ui = session.isUILockingEnabled() ? lockedUI
                        : service.findUI(vaadinRequest);
                if (ui == null) {
                    /*
                     * UI not found, could be because FF has asynchronously
                     * closed the websocket connection and Atmosphere has
                     * already done cleanup of the request attributes.
                     *
                     * In that case, we still have a chance of finding the right
                     * UI by iterating through the UIs in the session looking
                     * for one using the same AtmosphereResource.
                     */
                    ui = findUiUsingResource(resource, session.getUIs());

                    if (ui == null) {
                        getLogger().debug(
                                "Could not get UI. This should never happen,"
                                        + " except when reloading in Firefox and Chrome -"
                                        + " see https://github.com/vaadin/framework/issues/5449.");
                        return session;
                    } else {
                        getLogger().info(
                                "No UI was found based on data in the request,"
                                        + " but a slower lookup based on the AtmosphereResource succeeded."
                                        + " See https://github.com/vaadin/framework/issues/5449 for more details.");
                    }
                }

                PushMode pushMode = ui.getPushConfiguration().getPushMode();
                AtmospherePushConnection pushConnection = getConnectionForUI(
                        ui);

                String id = resource.uuid();

                if (pushConnection == null) {
                    getLogger().warn(
                            "Could not find push connection to close: {} with transport {}",
                            id, resource.transport());
                } else if (pushConnection.getResource() != null
                        && pushConnection.getResource() != resource) {
                    /*
                     * The client has already reconnected and the connection
                     * uses a newer resource, so this is a late event for the
                     * old one. Atmosphere reuses the tracking id on reconnect,
                     * so the resources are told apart by identity, not by uuid.
                     */
                    getLogger().debug(
                            "Ignoring disconnect of stale resource {} with transport {}",
                            id, resource.transport());
                } else {
                    if (!pushMode.isEnabled()) {
                        /*
                         * The client is expected to close the connection after
                         * push mode has been set to disabled.
                         */
                        getLogger().debug("Connection closed for resource {}",
                                id);
                    } else {
                        /*
                         * Unexpected cancel, e.g. if the user closes the
                         * browser tab.
                         */
                        getLogger().debug(
                                "Connection unexpectedly closed for resource {} with transport {}",
                                id, resource.transport());
                    }

                    pushConnection.connectionLost();
                }

            } catch (final Exception e) {
                callErrorHandler(session, e);
            }
        }
        return session;
    }

    private static void logUnlockFailure(RuntimeException e) {
        getLogger().warn("Error while unlocking session", e);
        // can't call ErrorHandler, we (hopefully) don't have a lock
    }

    /**
     * Finds the UI of a disconnect event without any lock, falling back to the
     * UI using the given resource, see
     * {@link #findUiUsingResource(AtmosphereResource, Collection)}.
     */
    private static UI findUIForDisconnect(VaadinService service,
            VaadinSession session, VaadinRequest request,
            AtmosphereResource resource) {
        UI ui = service.findUI(session, request);
        if (ui == null) {
            ui = findUiUsingResource(resource, session.getUIsWithoutLock());
            UI.setCurrent(ui);
        }
        return ui;
    }

    private static UI findUiUsingResource(AtmosphereResource resource,
            Collection<UI> uIs) {
        for (UI ui : uIs) {
            PushConnection pushConnection = ui.getInternals()
                    .getPushConnection();
            if (pushConnection instanceof AtmospherePushConnection) {
                if (((AtmospherePushConnection) pushConnection)
                        .getResource() == resource) {
                    return ui;
                }
            }
        }
        return null;
    }

    /**
     * Sends a refresh message to the given atmosphere resource. Uses an
     * AtmosphereResource instead of an AtmospherePushConnection even though it
     * might be possible to look up the AtmospherePushConnection from the UI to
     * ensure border cases work correctly, especially when there temporarily are
     * two push connections which try to use the same UI. Using the
     * AtmosphereResource directly guarantees the message goes to the correct
     * recipient.
     *
     * @param resource
     *            The atmosphere resource to send refresh to
     *
     */
    private static void sendRefreshAndDisconnect(AtmosphereResource resource) {
        sendNotificationAndDisconnect(resource, VaadinService
                .createCriticalNotificationJSON(null, null, null, null));
    }

    /**
     * Tries to send a critical notification to the client and close the
     * connection. Does nothing if the connection is already closed.
     */
    private static void sendNotificationAndDisconnect(
            AtmosphereResource resource, String notificationJson) {
        // TODO Implemented differently from sendRefreshAndDisconnect
        try {
            if (!isInScope(resource)) {
                // The resource is no longer valid so we should not write
                // anything to it
                getLogger().debug(
                        "sendNotificationAndDisconnect called for resource no longer in scope");
                return;
            }
            if (resource.transport() == TRANSPORT.SSE
                    && !resource.isSuspended()) {
                // Atmosphere's SSE interceptor frames writes as events only on
                // a suspended resource, or when this attribute is set, as it
                // is for the handshake of a new connection. EventSource ignores
                // anything that is not framed.
                resource.getRequest().setAttribute(
                        FrameworkConfig.CALLBACK_JAVASCRIPT_PROTOCOL,
                        Boolean.TRUE);
            }
            resource.getResponse()
                    .setContentType(JsonConstants.JSON_CONTENT_TYPE);
            resource.getResponse().getWriter().write(notificationJson);
            resource.resume();
        } catch (Exception e) {
            getLogger().trace("Failed to send critical notification to client",
                    e);
        }
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(PushHandler.class.getName());
    }

    /**
     * Checks whether a given push id matches the session's push id. The
     * comparison is done using a time-constant method since the push id is used
     * to protect against cross-site attacks.
     *
     * @param session
     *            the vaadin session for which the check should be done
     * @param requestPushId
     *            the push id provided in the request
     * @return {@code true} if the id is valid, {@code false} otherwise
     */
    private static boolean isPushIdValid(VaadinSession session,
            String requestPushId) {

        String sessionPushId = session.getPushId();
        if (requestPushId == null || !MessageDigest.isEqual(
                requestPushId.getBytes(StandardCharsets.UTF_8),
                sessionPushId.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        return true;
    }

    /**
     * Called when a new push connection is requested to be opened by the client
     *
     * @param resource
     *            The related atmosphere resources
     */
    void onConnect(AtmosphereResource resource) {
        if (deferUntilServiceReady(resource, this::doOnConnect)) {
            return;
        }
        doOnConnect(resource);
    }

    private void doOnConnect(AtmosphereResource resource) {
        if (isDebugWindowConnection(resource)) {
            if (isProductionMode()) {
                getLogger().debug(
                        "Debug window connection request denied while in production mode");
                // No debug info must ever leak out in production. The
                // connection is closed rather than left to the container, as it
                // has been suspended if it was held while the service was
                // still initializing.
                closeResource(resource);
                return;
            }
            callWithServiceAndSession(resource,
                    request -> BrowserLiveReloadAccessor
                            .getLiveReloadFromService(service)
                            .ifPresent(liveReload -> liveReload
                                    .onConnect(resource)));
        } else {
            LongPollingCacheFilter.onConnect(resource);
            callWithUi(resource, establishCallback);
        }
    }

    private boolean isProductionMode() {
        VaadinContext context = service.getContext();
        ApplicationConfiguration conf = ApplicationConfiguration.get(context);
        return conf.isProductionMode();
    }

    /**
     * Called when a message is received through the push connection
     *
     * @param resource
     *            The related atmosphere resources
     */
    void onMessage(AtmosphereResource resource) {
        HeldConnection held = heldConnections.get(resource);
        if (held != null) {
            // Waits if the connection is being established right now, so that
            // a message sent the moment it came up is handled on it rather
            // than answered as if it never would be
            held.lock.lock();
            try {
                if (heldConnections.containsKey(resource)) {
                    // Suspending the connection while it waits for the service
                    // lets the client believe it is connected, so it may start
                    // sending before the connection has been established. The
                    // message cannot be answered, as there is no connection to
                    // answer it on, and it cannot be held either, because it is
                    // read from a request that does not outlive this call.
                    if (held.cancelled) {
                        // Already given up on by an earlier message
                        return;
                    }
                    held.cancelled = true;
                    if (isDebugWindowConnection(resource)) {
                        // The debug window does not understand a Vaadin
                        // notification, so its connection is closed for it to
                        // open a new one
                        getLogger().debug(
                                "Closing the debug window connection of resource {}, which sent a message before its connection had been established",
                                resource.uuid());
                        closeResource(resource);
                    } else {
                        // Told to refresh rather than left waiting for a
                        // response that will never come
                        getLogger().debug(
                                "Refreshing the client of resource {}, which sent a push message before its connection had been established",
                                resource.uuid());
                        sendRefreshAndDisconnect(resource);
                    }
                    return;
                }
                // The connection was established while this message waited, so
                // it can be handled as usual
            } finally {
                held.lock.unlock();
            }
        }
        if (isDebugWindowConnection(resource)) {
            callWithServiceAndSession(resource, this::handleDebugWindowMessage);
        } else {
            callWithUi(resource, receiveCallback);
        }
    }

    private void handleDebugWindowMessage(AtmosphereRequest request) {
        try {
            Optional<BrowserLiveReload> liveReload = BrowserLiveReloadAccessor
                    .getLiveReloadFromService(service);
            if (!liveReload.isPresent()) {
                getLogger().error(
                        "Received message for debug window but there is no debug window connection available");
                return;
            }
            AtmosphereResource resource = request.resource();
            Reader reader = AtmospherePushConnection.receiveMessage(resource,
                    request.getReader(), liveReload.get());
            if (reader == null) {
                // The whole message was not yet received
                return;
            }

            StringWriter writer = new StringWriter();
            reader.transferTo(writer);
            liveReload.get().onMessage(resource, writer.toString());
        } catch (IOException e) {
            getLogger().error(
                    "Unable to read contents of debug connection message", e);
        } finally {
            CurrentInstance.clearAll();
        }
    }

    private boolean isDebugWindowConnection(AtmosphereResource resource) {
        String refreshConnection = resource.getRequest()
                .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION);
        return refreshConnection != null
                && TRANSPORT.WEBSOCKET.equals(resource.transport());
    }

    /**
     * Holds a request that arrived before the service finished initializing, so
     * that it runs as soon as the service is ready.
     * <p>
     * The push endpoint is registered during servlet context initialization and
     * is wired to this handler while {@link VaadinService#init()} is still
     * running, so a client that is already retrying its push connection can
     * reach the endpoint before the service is ready. The request is held
     * rather than rejected because a websocket that is closed before it has
     * carried a single message makes the client fall back to long polling for
     * the rest of the page's lifetime.
     * <p>
     * Holding does not tie up the thread serving the connection: the resource
     * is suspended, so it stays open while this method returns, and the request
     * runs later on the thread that finishes initialization. If initialization
     * fails the connection is closed, and if it never runs at all the suspended
     * connection is eventually reaped by the Atmosphere websocket idle timeout.
     *
     * @param resource
     *            the atmosphere resource for the current request
     * @param action
     *            what to run once the service is ready
     * @return {@code true} if the request was held, {@code false} if it can be
     *         run right away
     */
    private boolean deferUntilServiceReady(AtmosphereResource resource,
            Consumer<AtmosphereResource> action) {
        if (service.isInitialized()) {
            return false;
        }
        if (resource.transport() != TRANSPORT.WEBSOCKET) {
            // Only a websocket reaches this handler before the service has been
            // initialized, as any other transport goes through the servlet
            // first. Running one of those later would also be wrong, as it
            // would run without the request context its own thread set up.
            return false;
        }
        // Marked as held before it is suspended, as suspending lets the client
        // believe it is connected and start sending, and a message that arrives
        // before the mark is in place would be handled as if the connection had
        // been established
        HeldConnection held = new HeldConnection();
        heldConnections.put(resource, held);
        boolean holding = false;
        try {
            // Suspending twice is a no-op, so the suspend done when the
            // connection is established later still behaves as usual
            suspend(resource);
            getLogger().debug(
                    "Holding push request for resource {} until the Vaadin service has been initialized",
                    resource.uuid());
            service.whenInitialized(serviceReady -> runHeldRequest(resource,
                    held, action, serviceReady));
            holding = true;
        } finally {
            if (!holding) {
                // Nothing will run the held request, so the connection must not
                // be left behind as one that is waiting to be established
                heldConnections.remove(resource);
            }
        }
        return true;
    }

    /**
     * Lets go of a connection that was being held until the service had been
     * initialized, as the connection has been lost.
     * <p>
     * A held connection is otherwise only let go of once initialization
     * finishes. One that the client drops while the service is still starting,
     * or that the websocket idle timeout reaps, would be kept until then, so an
     * initialization that never finishes would accumulate every connection a
     * client keeps retrying.
     *
     * @param resource
     *            the atmosphere resource whose connection was lost
     */
    private void releaseHeldConnection(AtmosphereResource resource) {
        HeldConnection held = heldConnections.remove(resource);
        if (held == null) {
            return;
        }
        getLogger().debug(
                "Letting go of the push connection {}, which was lost while it was held",
                resource.uuid());
        giveUpOn(held);
    }

    /**
     * Runs a request that was held until the service had been initialized,
     * unless the connection it belongs to has been given up on meanwhile.
     *
     * @param resource
     *            the atmosphere resource the request belongs to
     * @param held
     *            the state of the held connection
     * @param action
     *            what to run for the request
     * @param serviceReady
     *            whether the service can process requests
     */
    private void runHeldRequest(AtmosphereResource resource,
            HeldConnection held, Consumer<AtmosphereResource> action,
            boolean serviceReady) {
        held.lock.lock();
        try {
            if (held.cancelled) {
                // The client sent a message before its connection had been
                // established and was given up on, so establishing it now would
                // bind a UI to a connection that is already gone. Closed here,
                // as the message may have arrived before the connection was
                // suspended, leaving it neither resumed nor closed.
                getLogger().debug(
                        "Closing the held push connection {}, which has been given up on",
                        resource.uuid());
                closeResource(resource);
            } else if (!isInScope(resource)) {
                // The client gave up while the request was held, so there is
                // nothing left to serve or to close
                getLogger().debug(
                        "Dropping push request for resource {} because the connection was closed while it was held",
                        resource.uuid());
            } else if (serviceReady) {
                action.accept(resource);
            } else {
                getLogger().debug(
                        "Closing push connection {} because the Vaadin service failed to initialize",
                        resource.uuid());
                closeResource(resource);
            }
        } finally {
            // Removed before the lock is given up, so that a message waiting
            // for the connection sees that it has been established
            heldConnections.remove(resource);
            held.lock.unlock();
        }
    }

    /**
     * Checks whether the given resource is still valid, which it is not once
     * the connection it belongs to has been closed.
     *
     * @param resource
     *            the atmosphere resource to check
     * @return {@code true} if the resource can still be used
     */
    private static boolean isInScope(AtmosphereResource resource) {
        return !(resource instanceof AtmosphereResourceImpl impl)
                || impl.isInScope();
    }

    private static void closeResource(AtmosphereResource resource) {
        try {
            resource.close();
        } catch (IOException | RuntimeException e) {
            getLogger().trace("Failed to close push connection {}",
                    resource.uuid(), e);
        }
    }

    /**
     * Releases what this handler is holding on to, as the service it belongs to
     * is going away.
     * <p>
     * A connection held while the service was starting is only let go of when
     * initialization finishes. A service that is destroyed without ever getting
     * there, which a servlet that is never loaded does, would otherwise keep
     * every connection that was held for it.
     */
    void destroy() {
        Map<AtmosphereResource, HeldConnection> held;
        synchronized (heldConnections) {
            held = new IdentityHashMap<>(heldConnections);
            heldConnections.clear();
        }
        held.forEach((resource, connection) -> {
            getLogger().debug(
                    "Closing the push connection {} that was held for a service that is going away",
                    resource.uuid());
            // Closing a connection does not by itself stop a request that is on
            // its way for it, which a service that finished initializing just
            // before it was destroyed can have. Given up on outside the lock on
            // the map, which a request holds the lock on its connection while
            // taking.
            giveUpOn(connection);
            closeResource(resource);
        });
    }

    /**
     * Marks a held connection as one that has been given up on, so that a
     * request that is on its way for it closes it instead of establishing it.
     * <p>
     * Does nothing while a request is running for the connection, as the mark
     * is read once, before that request runs, and would come too late to be
     * seen. Waiting for the request is pointless for the same reason, and
     * letting go of a connection must not wait for a session lock.
     *
     * @param held
     *            the state of the held connection
     */
    private static void giveUpOn(HeldConnection held) {
        if (!held.lock.tryLock()) {
            return;
        }
        try {
            held.cancelled = true;
        } finally {
            held.lock.unlock();
        }
    }

    /**
     * Sets the timeout used for suspend calls when using long polling.
     *
     * If you are using a proxy with a defined idle timeout, set the suspend
     * timeout to a value smaller than the proxy timeout so that the server is
     * aware of a reconnect taking place.
     *
     * @param longPollingSuspendTimeout
     *            the timeout to use for suspended AtmosphereResources
     */
    public void setLongPollingSuspendTimeout(int longPollingSuspendTimeout) {
        this.longPollingSuspendTimeout = longPollingSuspendTimeout;
    }

    /**
     * Gets the timeout used for suspend calls when using long polling.
     *
     * @return the timeout to use for suspended AtmosphereResources
     */
    public int getLongPollingSuspendTimeout() {
        return longPollingSuspendTimeout;
    }
}
