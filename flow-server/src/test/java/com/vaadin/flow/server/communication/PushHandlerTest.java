/*
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication;

import jakarta.servlet.http.HttpSession;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

import org.atmosphere.cpr.AtmosphereRequest;
import org.atmosphere.cpr.AtmosphereResource;
import org.atmosphere.cpr.AtmosphereResource.TRANSPORT;
import org.atmosphere.cpr.AtmosphereResourceEvent;
import org.atmosphere.cpr.AtmosphereResponse;
import org.atmosphere.cpr.Broadcaster;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.BrowserLiveReload;
import com.vaadin.flow.internal.BrowserLiveReloadAccessor;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.MockVaadinSession;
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

public class PushHandlerTest {

    @Test
    public void onMessage_clientAsksToResynchronize_fullStateIsPushedWithResyncFlag()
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

        AtmosphereResource resource = Mockito.mock(AtmosphereResource.class);
        AtmosphereRequest request = Mockito.mock(AtmosphereRequest.class);
        HttpSession httpSession = Mockito.mock(HttpSession.class);
        Mockito.when(httpSession.getAttributeNames())
                .thenReturn(Collections.emptyEnumeration());
        Mockito.when(request.getSession(true)).thenReturn(httpSession);
        Broadcaster broadcaster = Mockito.mock(Broadcaster.class);
        Mockito.when(resource.getRequest()).thenReturn(request);
        Mockito.when(resource.getBroadcaster()).thenReturn(broadcaster);
        Mockito.when(resource.uuid()).thenReturn("1");
        Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);

        session.runWithLock(() -> {
            session.setConfiguration(service.getDeploymentConfiguration());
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
            Mockito.when(request.getReader())
                    .thenReturn(reader(message.length() + "|" + message));
            return null;
        });

        new PushHandler(service).onMessage(resource);

        // Without the resync flag the client ignores the response while it
        // waits for the resync, and the UI stops updating.
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        Mockito.verify(broadcaster).broadcast(captor.capture(),
                Mockito.eq(resource));
        String pushed = ((PushMessage) captor.getValue()).message;
        Assert.assertTrue(pushed, pushed.contains(
                "\"" + ApplicationConstants.RESYNCHRONIZE_ID + "\":true"));
    }

    @Test
    public void onConnect_websocketTransport_requestStartIsCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onConnect(resource);
        });

        Mockito.verify(service).requestStart(Mockito.any(), Mockito.any());
    }

    @Test
    public void onConnect_notWebsocketTransport_requestStartIsNotCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.AJAX);
            handler.onConnect(resource);
        });

        Mockito.verify(service, Mockito.times(0)).requestStart(Mockito.any(),
                Mockito.any());
    }

    @Test
    public void onMessage_websocketTransport_requestStartIsCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onMessage(resource);
        });

        Mockito.verify(service).requestStart(Mockito.any(), Mockito.any());
    }

    @Test
    public void onMessage_notWebsocketTransport_requestStartIsNotCalledOnServiceInstance() {
        VaadinServletService service = runTest((handler, resource) -> {
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.AJAX);
            handler.onMessage(resource);
        });

        Mockito.verify(service, Mockito.times(0)).requestStart(Mockito.any(),
                Mockito.any());
    }

    @Test
    public void onConnect_devMode_websocket_refreshConnection_onConnectIsCalled_callWithUIIsNotCalled()
            throws ServiceException {
        MockVaadinServletService service = Mockito
                .spy(MockVaadinServletService.class);
        MockDeploymentConfiguration deploymentConfiguration = (MockDeploymentConfiguration) service
                .getDeploymentConfiguration();
        deploymentConfiguration.setProductionMode(false);
        deploymentConfiguration.setDevModeLiveReloadEnabled(true);
        deploymentConfiguration.setDevToolsEnabled(true);

        ApplicationConfiguration applicationConfiguration = Mockito
                .mock(ApplicationConfiguration.class);
        Mockito.when(applicationConfiguration.isProductionMode())
                .thenReturn(false);

        VaadinContext context = service.getContext();
        context.setAttribute(ApplicationConfiguration.class,
                applicationConfiguration);

        BrowserLiveReload liveReload = mockBrowserLiveReloadImpl(
                service.getLookup());

        AtomicReference<AtmosphereResource> res = new AtomicReference<>();
        runTest(service, (handler, resource) -> {
            AtmosphereRequest request = resource.getRequest();
            Mockito.when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onConnect(resource);
            res.set(resource);
        });
        Mockito.verify(service, Mockito.times(0)).requestStart(Mockito.any(),
                Mockito.any());
        Mockito.verify(liveReload).onConnect(res.get());
    }

    @Test
    public void onMessage_devMode_websocket_refreshConnection_callWithUIIsNotCalled()
            throws ServiceException {
        MockVaadinServletService service = Mockito
                .spy(MockVaadinServletService.class);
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
                Mockito.when(request.getReader())
                        .thenReturn(new BufferedReader(new StringReader("")));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            Mockito.when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            try {
                Mockito.when(request.getReader())
                        .thenReturn(new BufferedReader(new StringReader("{}")));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            handler.onMessage(resource);
            res.set(resource);
        });
        Mockito.verify(service, Mockito.times(0)).requestStart(Mockito.any(),
                Mockito.any());
    }

    @Test
    public void onConnect_devMode_websocket_noRefreshConnection_delegteCallWithUI()
            throws ServiceException {
        MockVaadinServletService service = Mockito
                .spy(MockVaadinServletService.class);
        MockDeploymentConfiguration deploymentConfiguration = (MockDeploymentConfiguration) service
                .getDeploymentConfiguration();
        deploymentConfiguration.setProductionMode(false);
        runTest(service, (handler, resource) -> {
            AtmosphereRequest request = resource.getRequest();
            Mockito.when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn(null);
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            handler.onConnect(resource);
        });
        Mockito.verify(service).requestStart(Mockito.any(), Mockito.any());
    }

    @Test
    public void onConnect_devMode_notWebsocket_refreshConnection_delegteCallWithUI()
            throws ServiceException, SessionExpiredException {
        MockVaadinServletService service = Mockito
                .spy(MockVaadinServletService.class);
        MockDeploymentConfiguration deploymentConfiguration = (MockDeploymentConfiguration) service
                .getDeploymentConfiguration();
        deploymentConfiguration.setProductionMode(false);
        runTest(service, (handler, resource) -> {
            AtmosphereRequest request = resource.getRequest();
            Mockito.when(request
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.AJAX);
            handler.onConnect(resource);
        });
        Mockito.verify(service).findVaadinSession(Mockito.any());
    }

    @Test
    public void connectionLost_noSession_currentInstancesAreCleared()
            throws SessionExpiredException {
        try {
            mockConnectionLost(new MockVaadinSession(), false);

            Assert.assertNull(VaadinSession.getCurrent());
        } finally {
            VaadinSession.setCurrent(null);
        }
    }

    @Test
    public void connectionLost_sessionIsSetViaCurrent_currentInstancesAreCleared()
            throws SessionExpiredException {
        try {
            mockConnectionLost(new MockVaadinSession(), true);
            Assert.assertNotNull(VaadinSession.getCurrent());
        } finally {
            VaadinSession.setCurrent(null);
        }
    }

    @Test
    public void connect_noSession_sendNotification() {
        try {
            Assert.assertNull(VaadinSession.getCurrent());
            AtomicReference<AtmosphereResource> res = new AtomicReference<>();

            runTest((handler, resource) -> {
                Mockito.when(resource.transport())
                        .thenReturn(TRANSPORT.WEBSOCKET);
                handler.onConnect(resource);
                res.set(resource);
            });
            Assert.assertNull(VaadinSession.getCurrent());
            Mockito.verify(res.get(), Mockito.times(2)).getResponse();
        } finally {
            VaadinSession.setCurrent(null);
        }
    }

    @Test
    public void connectionLost_staleResourceAfterReconnect_newConnectionIsKept()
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

        Assert.assertTrue(connection.isConnected());
        Assert.assertSame(newResource, connection.getResource());

        handler.connectionLost(mockEvent(newResource));

        Assert.assertFalse(connection.isConnected());
        Assert.assertNull(connection.getResource());
    }

    @Test
    public void connectionLost_connectWithoutSession_doNotSendNotification() {
        try {
            AtmosphereResource resource = Mockito
                    .mock(AtmosphereResource.class);
            Mockito.when(resource.uuid()).thenReturn("1");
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

                AtmosphereRequest request = Mockito
                        .mock(AtmosphereRequest.class);
                Mockito.when(resource.getRequest()).thenReturn(request);

                AtmosphereResourceEvent event = Mockito
                        .mock(AtmosphereResourceEvent.class);
                Mockito.when(event.getResource()).thenReturn(resource);

                AtmosphereResponse response = Mockito
                        .mock(AtmosphereResponse.class);
                Mockito.when(response.getWriter())
                        .thenReturn(Mockito.mock(PrintWriter.class));
                Mockito.when(resource.getResponse()).thenReturn(response);

                Mockito.when(resource.transport())
                        .thenReturn(TRANSPORT.WEBSOCKET);

                // Connection lost without session (could be with session too,
                // simplified for the test).
                handler.connectionLost(event);
                handler.onConnect(resource); // connecting without session

            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            Assert.assertNull(VaadinSession.getCurrent());
            Mockito.verify(resource, Mockito.times(0)).getResponse();
        } finally {
            VaadinSession.setCurrent(null);
        }
    }

    @Test
    public void debugWindowConnection_productionMode_mustNeverBeConnected()
            throws Exception {
        MockVaadinServletService service = Mockito
                .spy(MockVaadinServletService.class);
        setProductionMode(service, true);

        runTest(service, (handler, resource) -> {
            Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
            Mockito.when(resource.getRequest()
                    .getParameter(ApplicationConstants.DEBUG_WINDOW_CONNECTION))
                    .thenReturn("");
            Mockito.doNothing().when(handler)
                    .callWithServiceAndSession(Mockito.any(), Mockito.any());

            handler.onConnect(resource);

            Mockito.verify(handler, Mockito.never())
                    .callWithServiceAndSession(Mockito.any(), Mockito.any());
            Mockito.verify(handler, Mockito.never()).callWithUi(Mockito.any(),
                    Mockito.any());
        });

    }

    private void setProductionMode(VaadinService service,
            boolean productionMode) {
        ApplicationConfiguration applicationConfiguration = Mockito
                .mock(ApplicationConfiguration.class);
        Mockito.when(applicationConfiguration.isProductionMode())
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
                    Assert.assertNotNull(VaadinSession.getCurrent());
                } else {
                    throw new SessionExpiredException();
                }
                return session;
            }

            @Override
            public UI findUI(VaadinRequest request) {
                return null;
            }
        };
        setProductionMode(service, false);

        if (setSession) {
            VaadinSession.setCurrent(session);
        }
        PushHandler handler = new PushHandler(service);

        AtmosphereResource resource = Mockito.mock(AtmosphereResource.class);
        AtmosphereRequest request = Mockito.mock(AtmosphereRequest.class);
        Mockito.when(resource.getRequest()).thenReturn(request);
        Mockito.when(resource.uuid()).thenReturn("1");

        AtmosphereResourceEvent event = Mockito
                .mock(AtmosphereResourceEvent.class);
        Mockito.when(event.getResource()).thenReturn(resource);
        handler.connectionLost(event);

        Assert.assertTrue(sessionIsSet.get());

        return service;
    }

    private static AtmosphereResource mockWebsocketResource(String uuid)
            throws IOException {
        AtmosphereResource resource = Mockito.mock(AtmosphereResource.class);
        AtmosphereResponse response = Mockito.mock(AtmosphereResponse.class);
        Mockito.when(response.getWriter())
                .thenReturn(Mockito.mock(PrintWriter.class));
        Mockito.when(resource.getRequest())
                .thenReturn(Mockito.mock(AtmosphereRequest.class));
        Mockito.when(resource.getResponse()).thenReturn(response);
        Mockito.when(resource.uuid()).thenReturn(uuid);
        Mockito.when(resource.transport()).thenReturn(TRANSPORT.WEBSOCKET);
        return resource;
    }

    private static AtmosphereResourceEvent mockEvent(
            AtmosphereResource resource) {
        AtmosphereResourceEvent event = Mockito
                .mock(AtmosphereResourceEvent.class);
        Mockito.when(event.getResource()).thenReturn(resource);
        return event;
    }

    private static BufferedReader reader(String content) {
        return new BufferedReader(new StringReader(content));
    }

    private VaadinServletService runTest(VaadinServletService service,
            BiConsumer<PushHandler, AtmosphereResource> testExec)
            throws ServiceException {
        try {
            PushHandler handler = Mockito.spy(new PushHandler(service));

            AtmosphereResource resource = Mockito
                    .mock(AtmosphereResource.class);
            AtmosphereRequest request = Mockito.mock(AtmosphereRequest.class);
            AtmosphereResponse response = Mockito
                    .mock(AtmosphereResponse.class);
            Mockito.when(response.getWriter())
                    .thenReturn(Mockito.mock(PrintWriter.class));
            Mockito.when(resource.getRequest()).thenReturn(request);
            Mockito.when(resource.getResponse()).thenReturn(response);
            Mockito.when(resource.uuid()).thenReturn("1");

            testExec.accept(handler, resource);

            return service;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private VaadinServletService runTest(
            BiConsumer<PushHandler, AtmosphereResource> testExec) {
        MockVaadinServletService service = Mockito
                .spy(MockVaadinServletService.class);
        try {
            runTest(service, testExec);
            return service;
        } catch (ServiceException exception) {
            throw new RuntimeException(exception);
        }
    }

    public static BrowserLiveReload mockBrowserLiveReloadImpl(Lookup lookup) {
        BrowserLiveReload liveReload = Mockito.mock(BrowserLiveReload.class);
        Mockito.when(lookup.lookup(BrowserLiveReloadAccessor.class))
                .thenReturn(context -> liveReload);
        return liveReload;
    }
}
