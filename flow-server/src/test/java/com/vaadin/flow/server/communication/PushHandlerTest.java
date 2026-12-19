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

import jakarta.servlet.http.HttpSession;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;

import org.atmosphere.cpr.AtmosphereRequest;
import org.atmosphere.cpr.AtmosphereResource;
import org.atmosphere.cpr.AtmosphereResource.TRANSPORT;
import org.atmosphere.cpr.AtmosphereResourceEvent;
import org.atmosphere.cpr.AtmosphereResourceImpl;
import org.atmosphere.cpr.AtmosphereResponse;
import org.atmosphere.cpr.Broadcaster;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.Instantiator;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.BrowserLiveReload;
import com.vaadin.flow.internal.BrowserLiveReloadAccessor;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.MessageDigestUtil;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.MockVaadinSession;
import com.vaadin.flow.server.RequestEndedEvent;
import com.vaadin.flow.server.ServiceException;
import com.vaadin.flow.server.SessionExpiredException;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.communication.AtmospherePushConnection.PushMessage;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.shared.communication.PushMode;
import com.vaadin.tests.util.MockDeploymentConfiguration;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushHandlerTest {

    /** How long to wait for a held request to have been run. */
    private static final int AWAIT_MILLIS = 10000;

    /**
     * How long to let a held request run before checking that it did nothing.
     */
    private static final int AWAIT_SETTLE_MILLIS = 500;

    @Test
    void onMessage_clientResentTheLastMessage_previousResponseIsSentAgain()
            throws Exception {
        AtomicReference<UI> currentUi = new AtomicReference<>();
        AtomicReference<VaadinSession> currentSession = new AtomicReference<>();
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public VaadinSession findVaadinSession(VaadinRequest request) {
                VaadinSession session = currentSession.get();
                VaadinSession.setCurrent(session);
                return session;
            }

            @Override
            public UI findUI(VaadinRequest request) {
                UI ui = currentUi.get();
                UI.setCurrent(ui);
                return ui;
            }
        };
        MockVaadinSession session = new MockVaadinSession(service);
        currentSession.set(session);

        AtmosphereResource resource = mock(AtmosphereResource.class);
        AtmosphereRequest request = mock(AtmosphereRequest.class);
        when(resource.getRequest()).thenReturn(request);
        when(resource.uuid()).thenReturn("1");
        when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);

        AtmospherePushConnection connection = session.runWithLock(() -> {
            UI ui = new MockUI(session);
            currentUi.set(ui);
            ui.getPushConfiguration().setPushMode(PushMode.AUTOMATIC);
            AtmospherePushConnection pushConnection = spy(
                    new AtmospherePushConnection(ui));
            pushConnection.connect(resource);
            ui.getInternals().setPushConnection(pushConnection);

            // The message the client re-sends: the server has already handled
            // it, so its id is one behind the expected one and its hash is the
            // recorded one.
            String message = "{\"csrfToken\":\"" + ui.getCsrfToken()
                    + "\",\"rpc\":[],\"syncId\":0,\"clientId\":1}";
            ui.getInternals().setLastProcessedClientToServerId(1,
                    MessageDigestUtil.sha256(message));
            when(request.getReader())
                    .thenReturn(reader(message.length() + "|" + message));
            return pushConnection;
        });

        new PushHandler(service).onMessage(resource);

        // Without this the ClientResentPayloadException would escape to the
        // error handler and the client would get an "Internal error" instead of
        // the response it is waiting for.
        verify(connection).resendLastResponse();
    }

    @Test
    void onMessage_clientAsksToResynchronize_fullStateIsPushedWithResyncFlag()
            throws Exception {
        AtomicReference<UI> currentUi = new AtomicReference<>();
        AtomicReference<VaadinSession> currentSession = new AtomicReference<>();
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public VaadinSession findVaadinSession(VaadinRequest request) {
                VaadinSession session = currentSession.get();
                VaadinSession.setCurrent(session);
                return session;
            }

            @Override
            public UI findUI(VaadinRequest request) {
                UI ui = currentUi.get();
                UI.setCurrent(ui);
                return ui;
            }
        };
        MockVaadinSession session = new MockVaadinSession(service);
        currentSession.set(session);

        AtmosphereResource resource = mock(AtmosphereResource.class);
        AtmosphereRequest request = mock(AtmosphereRequest.class);
        HttpSession httpSession = mock(HttpSession.class);
        when(httpSession.getAttributeNames())
                .thenReturn(Collections.emptyEnumeration());
        when(request.getSession(true)).thenReturn(httpSession);
        Broadcaster broadcaster = mock(Broadcaster.class);
        when(resource.getRequest()).thenReturn(request);
        when(resource.getBroadcaster()).thenReturn(broadcaster);
        when(resource.uuid()).thenReturn("1");
        when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);

        session.runWithLock(() -> {
            UI ui = new MockUI(session);
            currentUi.set(ui);
            ui.getPushConfiguration().setPushMode(PushMode.AUTOMATIC);
            AtmospherePushConnection pushConnection = new AtmospherePushConnection(
                    ui);
            pushConnection.connect(resource);
            ui.getInternals().setPushConnection(pushConnection);

            String message = "{\"csrfToken\":\"" + ui.getCsrfToken()
                    + "\",\"rpc\":[],\"syncId\":0,\"clientId\":0,\""
                    + ApplicationConstants.RESYNCHRONIZE_ID + "\":true}";
            when(request.getReader())
                    .thenReturn(reader(message.length() + "|" + message));
            return null;
        });

        new PushHandler(service).onMessage(resource);

        // Without the resync flag the client ignores the response while it
        // waits for the resync, and the UI stops updating.
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(broadcaster).broadcast(captor.capture(), eq(resource));
        String pushed = ((PushMessage) captor.getValue()).message;
        assertTrue(pushed.contains(
                "\"" + ApplicationConstants.RESYNCHRONIZE_ID + "\":true"),
                pushed);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void callWithUi_handlingFails_requestEndedEventReportsFailureWithoutCurrentUI(
            boolean unlockFails) throws Exception {
        AtomicReference<UI> currentUi = new AtomicReference<>();
        AtomicReference<VaadinSession> currentSession = new AtomicReference<>();
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public VaadinSession findVaadinSession(VaadinRequest request) {
                VaadinSession.setCurrent(currentSession.get());
                return currentSession.get();
            }

            @Override
            public UI findUI(VaadinRequest request) {
                UI.setCurrent(currentUi.get());
                return currentUi.get();
            }
        };
        AtomicBoolean failUnlock = new AtomicBoolean();
        MockVaadinSession session = new MockVaadinSession(service) {
            @Override
            public void unlock() {
                super.unlock();
                if (failUnlock.get()) {
                    // An unlock failure is logged, not thrown
                    throw new IllegalStateException("unlock");
                }
            }
        };
        currentSession.set(session);
        session.runWithLock(() -> {
            currentUi.set(new MockUI(session));
            return null;
        });
        // A websocket message thread starts without current instances
        CurrentInstance.clearAll();
        AtmosphereResource resource = mockWebsocketResource("1");
        Map<String, Object> attributes = new HashMap<>();
        AtmosphereRequest request = resource.getRequest();
        when(request.getAttribute(anyString()))
                .then(i -> attributes.get(i.getArgument(0, String.class)));
        doAnswer(i -> attributes.put(i.getArgument(0, String.class),
                i.getArgument(1))).when(request)
                .setAttribute(anyString(), any());
        List<RequestEndedEvent> ended = new ArrayList<>();
        AtomicReference<UI> currentInListener = new AtomicReference<>();
        service.getEventBus().addListener(RequestEndedEvent.class, event -> {
            ended.add(event);
            currentInListener.set(UI.getCurrent());
        });
        IllegalStateException failure = new IllegalStateException("BOOM");
        failUnlock.set(unlockFails);

        new PushHandler(service).callWithUi(resource, (r, ui) -> {
            throw failure;
        });

        assertEquals(1, ended.size());
        assertSame(failure, ended.get(0).getFailure().orElseThrow());
        assertTrue(ended.get(0).getResponse().isEmpty());
        // The UI found under the lock is not current after the unlock
        assertNull(currentInListener.get());
    }

    @Test
    void onConnect_websocketTransport_requestStartIsCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onConnect(resource);
        });

        verify(service).requestStart(any(), any());
    }

    @Test
    void onConnect_notWebsocketTransport_requestStartIsNotCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.AJAX);
            handler.onConnect(resource);
        });

        verify(service, times(0)).requestStart(any(), any());
    }

    @Test
    void onMessage_websocketTransport_requestStartIsCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onMessage(resource);
        });

        verify(service).requestStart(any(), any());
    }

    @Test
    void onMessage_notWebsocketTransport_requestStartIsNotCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.AJAX);
            handler.onMessage(resource);
        });

        verify(service, times(0)).requestStart(any(), any());
    }

    @Test
    void onConnect_serviceNotInitialized_connectionHeldUntilInitCompletes()
            throws ServiceException, IOException, InterruptedException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));

        AtomicReference<AtmosphereResource> connectedResource = new AtomicReference<>();
        runTest(service, (handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            connectedResource.set(resource);
            handler.onConnect(resource);
        });

        AtmosphereResource resource = connectedResource.get();
        // Suspended so that the client does not see the connection fail while
        // it is being held
        verify(resource).suspend(-1);
        verify(service, never()).requestStart(any(), any());

        service.init();

        verify(service, timeout(AWAIT_MILLIS)).requestStart(any(), any());
        verify(resource, never()).close();
    }

    @Test
    void onMessage_connectionStillHeld_clientIsRefreshedInsteadOfLeftWaiting()
            throws ServiceException, IOException, InterruptedException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));
        PushHandler handler = new PushHandler(service);

        AtmosphereResourceImpl resource = mock(AtmosphereResourceImpl.class);
        AtmosphereResponse response = mock(AtmosphereResponse.class);
        when(response.getWriter()).thenReturn(mock(PrintWriter.class));
        when(resource.getRequest()).thenReturn(mock(AtmosphereRequest.class));
        when(resource.getResponse()).thenReturn(response);
        when(resource.uuid()).thenReturn("1");
        when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
        when(resource.isInScope()).thenReturn(true);

        handler.onConnect(resource);

        // Holding the connection suspends it, which lets the client believe it
        // is connected and start sending before the connection is established
        handler.onMessage(resource);

        // Left waiting for a response that never comes the client would be
        // stuck, so it is told to refresh instead
        verify(resource).resume();

        service.init();

        // Establishing it now would bind the UI to a connection the client has
        // already been told to drop
        verify(service, after(AWAIT_SETTLE_MILLIS).never()).requestStart(any(),
                any());
    }

    @Test
    void onConnect_serviceNotInitialized_notWebsocket_connectionIsNotHeld()
            throws ServiceException, IOException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));

        AtomicReference<AtmosphereResource> connectedResource = new AtomicReference<>();
        runTest(service, (handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.LONG_POLLING);
            connectedResource.set(resource);
            handler.onConnect(resource);
        });

        // Only a websocket reaches the handler before the service has been
        // initialized, and holding any other transport would run it without the
        // request context its own thread set up
        verify(connectedResource.get(), never()).suspend(anyLong());
    }

    @Test
    void onMessage_debugWindowConnectionStillHeld_connectionClosedInsteadOfRefreshed()
            throws ServiceException, IOException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));
        PushHandler handler = new PushHandler(service);

        AtmosphereResourceImpl resource = mock(AtmosphereResourceImpl.class);
        AtmosphereRequest request = mock(AtmosphereRequest.class);
        when(request.getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                .thenReturn("");
        when(resource.getRequest()).thenReturn(request);
        when(resource.uuid()).thenReturn("1");
        when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
        when(resource.isInScope()).thenReturn(true);

        handler.onConnect(resource);
        handler.onMessage(resource);

        // The debug window does not understand a Vaadin notification, so it is
        // given a closed connection to reopen instead
        verify(resource).close();
        verify(resource, never()).resume();
    }

    @Test
    void onConnect_twoConnectionsWithTheSameTrackingId_areNotMistakenForEachOther()
            throws ServiceException, IOException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));
        PushHandler handler = new PushHandler(service);

        // A client that reconnects while the service is still initializing
        // sends back the tracking id it was given, so the two connections share
        // a uuid even though they are different connections
        AtmosphereResource first = mockWebsocketResource("shared-uuid");
        AtmosphereResource second = mockWebsocketResource("shared-uuid");

        handler.onConnect(first);
        handler.onConnect(second);

        // The second one sends before its connection has been established and
        // is given up on. The first one must not be the one given up on.
        handler.onMessage(second);
        service.init();

        // Answering the first connection writes to it, which only happens if
        // it was established rather than mistaken for the second one
        verify(first.getResponse(), timeout(AWAIT_MILLIS)).getWriter();
        verify(service, timeout(AWAIT_MILLIS)).requestStart(any(), any());
    }

    private static AtmosphereResource mockWebsocketResource(String uuid)
            throws IOException {
        AtmosphereResourceImpl resource = mock(AtmosphereResourceImpl.class);
        AtmosphereResponse response = mock(AtmosphereResponse.class);
        when(response.getWriter()).thenReturn(mock(PrintWriter.class));
        when(resource.getRequest()).thenReturn(mock(AtmosphereRequest.class));
        when(resource.getResponse()).thenReturn(response);
        when(resource.uuid()).thenReturn(uuid);
        when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
        when(resource.isInScope()).thenReturn(true);
        return resource;
    }

    @Test
    void onMessage_secondMessageOnAConnectionGivenUpOn_stillNotProcessed()
            throws ServiceException, IOException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));
        PushHandler handler = new PushHandler(service);

        AtmosphereResource resource = mockWebsocketResource("1");
        handler.onConnect(resource);

        // A client that starts sending as soon as it believes it is connected
        // can send more than once before the service is ready
        handler.onMessage(resource);
        handler.onMessage(resource);

        // The second message must not be handled as if the connection existed,
        // which would start a request on a service that cannot serve one
        verify(service, never()).requestStart(any(), any());
        // Only the first message gives up on the connection
        verify(resource, times(1)).resume();
    }

    @Test
    void destroy_serviceGoesAwayBeforeInit_heldConnectionsAreClosed()
            throws ServiceException, IOException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));
        PushHandler handler = new PushHandler(service);

        AtmosphereResource resource = mockWebsocketResource("1");
        handler.onConnect(resource);

        // A service that is destroyed without ever being initialized, which a
        // servlet that is never loaded does, must not keep what it holds
        handler.destroy();

        verify(resource).close();
    }

    @Test
    void destroy_serviceGoesAwayJustAfterInit_heldRequestIsNotRun()
            throws ServiceException, IOException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));
        PushHandler handler = new PushHandler(service);

        AtmosphereResource resource = mockWebsocketResource("1");
        handler.onConnect(resource);

        // A held request runs shortly after initialization has finished, so a
        // service that is destroyed right after it started, which a reload in
        // development mode does, has one on the way when it goes away
        service.init();
        handler.destroy();

        // Closing the connection does not by itself stop the request that is on
        // its way, which would otherwise establish it on a service that is gone
        verify(resource, atLeastOnce()).close();
        verify(service, after(AWAIT_SETTLE_MILLIS).never()).requestStart(any(),
                any());
    }

    @Test
    void connectionLost_connectionStillHeld_heldRequestIsNotRun()
            throws ServiceException, IOException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false) {
                    @Override
                    public VaadinSession findVaadinSession(
                            VaadinRequest request)
                            throws SessionExpiredException {
                        // The session a client had before the server restarted
                        // is gone
                        throw new SessionExpiredException();
                    }
                });
        PushHandler handler = new PushHandler(service);

        AtmosphereResource resource = mockWebsocketResource("1");
        handler.onConnect(resource);

        // The client gives up on the held connection, or the websocket idle
        // timeout reaps it, before initialization has finished
        AtmosphereResourceEvent event = mock(AtmosphereResourceEvent.class);
        when(event.getResource()).thenReturn(resource);
        handler.connectionLost(event);

        service.init();

        // The connection has been let go of, so there is nothing left to
        // establish even though the resource still claims to be in scope
        verify(service, after(AWAIT_SETTLE_MILLIS).never()).requestStart(any(),
                any());
    }

    @Test
    void onConnect_serviceInitFails_connectionClosedAndRequestNotStarted()
            throws ServiceException, IOException, InterruptedException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false) {
                    @Override
                    protected Instantiator createInstantiator()
                            throws ServiceException {
                        throw new ServiceException("intentional failure");
                    }
                });

        AtomicReference<AtmosphereResource> connectedResource = new AtomicReference<>();
        runTest(service, (handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            connectedResource.set(resource);
            handler.onConnect(resource);
        });

        assertThrows(RuntimeException.class, service::init);

        verify(connectedResource.get(), timeout(AWAIT_MILLIS)).close();
        verify(service, never()).requestStart(any(), any());
    }

    @Test
    void onConnect_connectionClosedWhileHeld_requestIsNotProcessed()
            throws ServiceException, IOException, InterruptedException {
        MockVaadinServletService service = spy(
                new MockVaadinServletService(false));
        PushHandler handler = new PushHandler(service);

        AtmosphereResourceImpl resource = mock(AtmosphereResourceImpl.class);
        when(resource.getRequest()).thenReturn(mock(AtmosphereRequest.class));
        when(resource.uuid()).thenReturn("1");
        when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);

        handler.onConnect(resource);

        // The client gives up on the connection while the request is held
        when(resource.isInScope()).thenReturn(false);
        service.init();

        verify(service, after(AWAIT_SETTLE_MILLIS).never()).requestStart(any(),
                any());
        verify(resource, never()).close();
    }

    @Test
    void onConnect_devMode_websocket_refreshConnection_onConnectIsCalled_callWithUIIsNotCalled()
            throws ServiceException {
        MockVaadinServletService service = spy(MockVaadinServletService.class);
        MockDeploymentConfiguration deploymentConfiguration = (MockDeploymentConfiguration) service
                .getDeploymentConfiguration();
        deploymentConfiguration.setProductionMode(false);
        deploymentConfiguration.setDevModeLiveReloadEnabled(true);
        deploymentConfiguration.setDevToolsEnabled(true);

        ApplicationConfiguration applicationConfiguration = mock(
                ApplicationConfiguration.class);
        when(applicationConfiguration.isProductionMode()).thenReturn(false);

        VaadinContext context = service.getContext();
        context.setAttribute(ApplicationConfiguration.class,
                applicationConfiguration);

        BrowserLiveReload liveReload = mockBrowserLiveReloadImpl(
                service.getLookup());

        AtomicReference<AtmosphereResource> res = new AtomicReference<>();
        runTest(service, (handler, resource) -> {
            AtmosphereRequest request = resource.getRequest();
            when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onConnect(resource);
            res.set(resource);
        });
        verify(service, times(0)).requestStart(any(), any());
        verify(liveReload).onConnect(res.get());
    }

    @Test
    void onMessage_devMode_websocket_refreshConnection_callWithUIIsNotCalled()
            throws ServiceException {
        MockVaadinServletService service = spy(MockVaadinServletService.class);
        MockDeploymentConfiguration deploymentConfiguration = (MockDeploymentConfiguration) service
                .getDeploymentConfiguration();
        deploymentConfiguration.setProductionMode(false);
        deploymentConfiguration.setDevModeLiveReloadEnabled(true);
        deploymentConfiguration.setDevToolsEnabled(true);
        setProductionMode(service, false);

        mockBrowserLiveReloadImpl(service.getLookup());

        AtomicReference<AtmosphereResource> res = new AtomicReference<>();
        runTest(service, (handler, resource) -> {
            AtmosphereRequest request = resource.getRequest();
            try {
                when(request.getReader())
                        .thenReturn(new BufferedReader(new StringReader("")));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            try {
                when(request.getReader())
                        .thenReturn(new BufferedReader(new StringReader("{}")));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            handler.onMessage(resource);
            res.set(resource);
        });
        verify(service, times(0)).requestStart(any(), any());
    }

    @Test
    void onConnect_devMode_websocket_noRefreshConnection_delegteCallWithUI()
            throws ServiceException {
        MockVaadinServletService service = spy(MockVaadinServletService.class);
        MockDeploymentConfiguration deploymentConfiguration = (MockDeploymentConfiguration) service
                .getDeploymentConfiguration();
        deploymentConfiguration.setProductionMode(false);
        runTest(service, (handler, resource) -> {
            AtmosphereRequest request = resource.getRequest();
            when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn(null);
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onConnect(resource);
        });
        verify(service).requestStart(any(), any());
    }

    @Test
    void onConnect_devMode_notWebsocket_refreshConnection_delegteCallWithUI()
            throws ServiceException, SessionExpiredException {
        MockVaadinServletService service = spy(MockVaadinServletService.class);
        MockDeploymentConfiguration deploymentConfiguration = (MockDeploymentConfiguration) service
                .getDeploymentConfiguration();
        deploymentConfiguration.setProductionMode(false);
        runTest(service, (handler, resource) -> {
            AtmosphereRequest request = resource.getRequest();
            when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            when(resource.transport()).thenReturn(TRANSPORT.AJAX);
            handler.onConnect(resource);
        });
        verify(service).findVaadinSession(any());
    }

    @Test
    void connectionLost_noSession_currentInstancesAreCleared()
            throws SessionExpiredException {
        try {
            mockConnectionLost(new MockVaadinSession(), false);

            assertNull(VaadinSession.getCurrent());
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @Test
    void connectionLost_sessionIsSetViaCurrent_currentInstancesAreCleared()
            throws SessionExpiredException {
        try {
            mockConnectionLost(new MockVaadinSession(), true);
            assertNotNull(VaadinSession.getCurrent());
            // The UI found under the lock is not current after the unlock
            assertNull(UI.getCurrent());
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @Test
    void connect_noSession_sendNotification() {
        try {
            assertNull(VaadinSession.getCurrent());
            AtomicReference<AtmosphereResource> res = new AtomicReference<>();

            runTest((handler, resource) -> {
                when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
                handler.onConnect(resource);
                res.set(resource);
            });
            assertNull(VaadinSession.getCurrent());
            verify(res.get(), times(2)).getResponse();
        } finally {
            VaadinSession.setCurrent(null);
        }
    }

    @Test
    void onConnect_noSessionForRequest_sessionExpiredNotificationSent()
            throws Exception {
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public VaadinSession findVaadinSession(VaadinRequest request) {
                // As for a request that closes the application
                return null;
            }
        };
        setProductionMode(service, false);
        AtomicReference<AtmosphereResource> res = new AtomicReference<>();

        runTest(service, (handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onConnect(resource);
            res.set(resource);
        });

        verify(res.get().getResponse().getWriter())
                .write(VaadinService.createSessionExpiredJSON(true));
    }

    @Test
    void connectionLost_noSessionForRequest_noFailure() {
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public VaadinSession findVaadinSession(VaadinRequest request) {
                // As for a request that closes the application
                return null;
            }
        };
        setProductionMode(service, false);
        PushHandler handler = new PushHandler(service);
        AtmosphereResource resource = mock(AtmosphereResource.class);
        when(resource.getRequest()).thenReturn(mock(AtmosphereRequest.class));
        when(resource.uuid()).thenReturn("1");
        AtmosphereResourceEvent event = mock(AtmosphereResourceEvent.class);
        when(event.getResource()).thenReturn(resource);

        assertDoesNotThrow(() -> handler.connectionLost(event));
    }

    @Test
    void connectionLost_staleResourceAfterReconnect_newConnectionIsKept()
            throws Exception {
        AtomicReference<UI> currentUi = new AtomicReference<>();
        AtomicReference<VaadinSession> currentSession = new AtomicReference<>();
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public VaadinSession findVaadinSession(VaadinRequest request) {
                return currentSession.get();
            }

            @Override
            public UI findUI(VaadinRequest request) {
                return currentUi.get();
            }
        };
        MockVaadinSession session = new MockVaadinSession(service);
        currentSession.set(session);
        setProductionMode(service, false);

        // Atmosphere reuses the tracking id when the client reconnects
        AtmosphereResource oldResource = mockWebsocketResource("1");
        AtmosphereResource newResource = mockWebsocketResource("1");

        AtmospherePushConnection connection = session.runWithLock(() -> {
            UI ui = new MockUI(session);
            currentUi.set(ui);
            ui.getPushConfiguration().setPushMode(PushMode.AUTOMATIC);
            AtmospherePushConnection pushConnection = new AtmospherePushConnection(
                    ui);
            ui.getInternals().setPushConnection(pushConnection);
            pushConnection.connect(oldResource);
            pushConnection.connect(newResource);
            return pushConnection;
        });

        PushHandler handler = new PushHandler(service);
        handler.connectionLost(mockEvent(oldResource));

        assertTrue(connection.isConnected());
        assertSame(newResource, connection.getResource());

        handler.connectionLost(mockEvent(newResource));

        assertFalse(connection.isConnected());
        assertNull(connection.getResource());
    }

    @Test
    void connectionLost_connectWithoutSession_doNotSendNotification() {
        try {
            AtmosphereResource resource = mock(AtmosphereResource.class);
            when(resource.uuid()).thenReturn("1");
            try {
                MockVaadinServletService service = new MockVaadinServletService() {
                    @Override
                    public com.vaadin.flow.server.VaadinSession findVaadinSession(
                            VaadinRequest request)
                            throws SessionExpiredException {
                        // simulating expired session.
                        throw new SessionExpiredException();
                    }

                    @Override
                    public UI findUI(VaadinRequest request) {
                        return null;
                    }
                };
                setProductionMode(service, false);

                VaadinSession.setCurrent(null);
                PushHandler handler = new PushHandler(service);

                AtmosphereRequest request = mock(AtmosphereRequest.class);
                when(resource.getRequest()).thenReturn(request);

                AtmosphereResourceEvent event = mock(
                        AtmosphereResourceEvent.class);
                when(event.getResource()).thenReturn(resource);

                AtmosphereResponse response = mock(AtmosphereResponse.class);
                when(response.getWriter()).thenReturn(mock(PrintWriter.class));
                when(resource.getResponse()).thenReturn(response);

                when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);

                // Connection lost without session (could be with session too,
                // simplified for the test).
                handler.connectionLost(event);
                handler.onConnect(resource); // connecting without session

            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            assertNull(VaadinSession.getCurrent());
            verify(resource, times(0)).getResponse();
        } finally {
            VaadinSession.setCurrent(null);
        }
    }

    @Test
    void debugWindowConnection_productionMode_mustNeverBeConnected()
            throws Exception {
        MockVaadinServletService service = spy(MockVaadinServletService.class);
        setProductionMode(service, true);

        AtomicReference<AtmosphereResource> deniedResource = new AtomicReference<>();
        runTest(service, (handler, resource) -> {
            when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            when(resource.getRequest()
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            doNothing().when(handler).callWithServiceAndSession(any(), any());
            deniedResource.set(resource);

            handler.onConnect(resource);

            verify(handler, never()).callWithServiceAndSession(any(), any());
            verify(handler, never()).callWithUi(any(), any());
        });

        // The denied connection must not be left open, as it has been
        // suspended if it was held while the service was initializing
        verify(deniedResource.get()).close();

    }

    @ParameterizedTest
    @EnumSource(value = TRANSPORT.class, names = { "WEBSOCKET", "AJAX" })
    void onConnect_invalidPushId_clientIsRefreshedBeforeTheSessionIsLocked(
            TRANSPORT transport) throws Exception {
        EstablishOutcome outcome = onConnectWithPushId(transport,
                pushId -> "not-the-push-id");

        assertEquals(0, outcome.lockCountWhenAnswered(),
                "A connection with an invalid push id should be answered "
                        + "before the session is locked for the UI lookup");
        assertFalse(outcome.uiWasResolved(),
                "The UI should not be looked up for a connection with an invalid push id");
        verify(outcome.resource(), never()).suspend(anyLong());
        // The client is told to refresh instead of getting a connection
        verify(outcome.resource()).resume();
    }

    @Test
    void onConnect_validPushId_connectionIsEstablished() throws Exception {
        EstablishOutcome outcome = onConnectWithPushId(TRANSPORT.AJAX,
                pushId -> pushId);

        assertTrue(outcome.uiWasResolved());
        verify(outcome.resource()).suspend(-1L);
        verify(outcome.resource(), never()).resume();
    }

    /**
     * @param lockCountWhenAnswered
     *            how many times VaadinSession.lock() had been called when the
     *            client was first written to, or -1 if it was not written to at
     *            all
     */
    private record EstablishOutcome(AtmosphereResource resource,
            int lockCountWhenAnswered, boolean uiWasResolved) {
    }

    /**
     * Connects a resource whose push id parameter is the given function of the
     * session's actual push id, to a session that has one UI with a push
     * connection.
     */
    private EstablishOutcome onConnectWithPushId(TRANSPORT transport,
            UnaryOperator<String> pushIdParameter) throws Exception {
        AtomicReference<VaadinSession> currentSession = new AtomicReference<>();
        AtomicReference<UI> currentUi = new AtomicReference<>();
        AtomicBoolean uiWasResolved = new AtomicBoolean();
        AtomicInteger lockCount = new AtomicInteger();
        AtomicInteger lockCountWhenAnswered = new AtomicInteger(-1);

        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public VaadinSession findVaadinSession(VaadinRequest request) {
                VaadinSession session = currentSession.get();
                VaadinSession.setCurrent(session);
                return session;
            }

            @Override
            public UI findUI(VaadinRequest request) {
                uiWasResolved.set(true);
                UI ui = currentUi.get();
                UI.setCurrent(ui);
                return ui;
            }
        };
        setProductionMode(service, false);

        MockVaadinSession session = new MockVaadinSession(service) {
            @Override
            public void lock() {
                lockCount.incrementAndGet();
                super.lock();
            }
        };
        currentSession.set(session);

        session.runWithLock(() -> {
            UI ui = new MockUI(session);
            currentUi.set(ui);
            ui.getPushConfiguration().setPushMode(PushMode.AUTOMATIC);
            ui.getInternals()
                    .setPushConnection(new AtmospherePushConnection(ui));
            return null;
        });

        AtomicReference<AtmosphereResource> connectedResource = new AtomicReference<>();
        try {
            runTest(service, (handler, resource) -> {
                AtmosphereRequest request = resource.getRequest();
                when(resource.transport()).thenReturn(transport);
                // Resuming the resource is the last step of rejecting the
                // connection: records how far the handling had got by then,
                // as the session lock is still taken afterwards to end the
                // request
                doAnswer(invocation -> {
                    lockCountWhenAnswered.compareAndSet(-1, lockCount.get());
                    return null;
                }).when(resource).resume();
                when(request
                        .getParameter(ApplicationConstants.PUSH_ID_PARAMETER))
                        .thenReturn(pushIdParameter.apply(session.getPushId()));
                connectedResource.set(resource);

                // Only the locking done by the connection itself is of
                // interest, not the locking done by this setup
                lockCount.set(0);
                handler.onConnect(resource);
            });
        } finally {
            VaadinSession.setCurrent(null);
            UI.setCurrent(null);
        }

        return new EstablishOutcome(connectedResource.get(),
                lockCountWhenAnswered.get(), uiWasResolved.get());
    }

    private void setProductionMode(VaadinService service,
            boolean productionMode) {
        ApplicationConfiguration applicationConfiguration = mock(
                ApplicationConfiguration.class);
        when(applicationConfiguration.isProductionMode())
                .thenReturn(productionMode);

        VaadinContext context = service.getContext();
        context.setAttribute(ApplicationConfiguration.class,
                applicationConfiguration);

    }

    private MockVaadinServletService mockConnectionLost(VaadinSession session,
            boolean setSession) {
        AtomicBoolean sessionIsSet = new AtomicBoolean();
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            public com.vaadin.flow.server.VaadinSession findVaadinSession(
                    VaadinRequest request) throws SessionExpiredException {
                VaadinSession.setCurrent(session);
                sessionIsSet.set(true);
                if (session != null) {
                    assertNotNull(VaadinSession.getCurrent());
                } else {
                    throw new SessionExpiredException();
                }
                return session;
            }

            @Override
            public UI findUI(VaadinRequest request) {
                // Sets the UI as current, like the real findUI
                return new MockUI(session);
            }
        };
        setProductionMode(service, false);

        if (setSession) {
            VaadinSession.setCurrent(session);
        }
        PushHandler handler = new PushHandler(service);

        AtmosphereResource resource = mock(AtmosphereResource.class);
        AtmosphereRequest request = mock(AtmosphereRequest.class);
        when(resource.getRequest()).thenReturn(request);
        when(resource.uuid()).thenReturn("1");

        AtmosphereResourceEvent event = mock(AtmosphereResourceEvent.class);
        when(event.getResource()).thenReturn(resource);
        handler.connectionLost(event);

        assertTrue(sessionIsSet.get());

        return service;
    }

    private static AtmosphereResourceEvent mockEvent(
            AtmosphereResource resource) {
        AtmosphereResourceEvent event = mock(AtmosphereResourceEvent.class);
        when(event.getResource()).thenReturn(resource);
        return event;
    }

    private static BufferedReader reader(String content) {
        return new BufferedReader(new StringReader(content));
    }

    private VaadinServletService runTest(VaadinServletService service,
            BiConsumer<PushHandler, AtmosphereResource> testExec)
            throws ServiceException {
        try {
            PushHandler handler = spy(new PushHandler(service));

            AtmosphereResource resource = mock(AtmosphereResource.class);
            AtmosphereRequest request = mock(AtmosphereRequest.class);
            AtmosphereResponse response = mock(AtmosphereResponse.class);
            when(response.getWriter()).thenReturn(mock(PrintWriter.class));
            when(resource.getRequest()).thenReturn(request);
            when(resource.getResponse()).thenReturn(response);
            when(resource.uuid()).thenReturn("1");

            testExec.accept(handler, resource);

            return service;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private VaadinServletService runTest(
            BiConsumer<PushHandler, AtmosphereResource> testExec) {
        MockVaadinServletService service = spy(MockVaadinServletService.class);
        try {
            runTest(service, testExec);
            return service;
        } catch (ServiceException exception) {
            throw new RuntimeException(exception);
        }
    }

    public static BrowserLiveReload mockBrowserLiveReloadImpl(Lookup lookup) {
        BrowserLiveReload liveReload = mock(BrowserLiveReload.class);
        when(lookup.lookup(BrowserLiveReloadAccessor.class))
                .thenReturn(context -> liveReload);
        return liveReload;
    }
}
