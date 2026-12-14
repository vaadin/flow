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
import java.io.StringReader;
import java.util.List;

import org.atmosphere.cpr.AtmosphereResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.DependencyList;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.MessageDigestUtil;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.router.PreserveOnRefresh;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedSession;
import com.vaadin.flow.server.communication.ServerRpcHandler.InvalidUIDLSecurityKeyException;
import com.vaadin.flow.server.dau.DAUUtils;
import com.vaadin.flow.server.dau.DauEnforcementException;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.pro.licensechecker.dau.EnforcementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServerRpcHandlerTest {
    private VaadinRequest request;
    private VaadinService service;
    private VaadinSession session;
    private WrappedSession wrappedSession;
    private UI ui;
    private UIInternals uiInternals;
    private DependencyList dependencyList;

    private StateTree uiTree;
    final private String csrfToken = "";

    private ServerRpcHandler serverRpcHandler;
    private DeploymentConfiguration deploymentConfiguration;

    @BeforeEach
    void setup() {
        request = Mockito.mock(VaadinRequest.class);
        service = Mockito.mock(VaadinService.class);
        session = Mockito.mock(VaadinSession.class);
        wrappedSession = Mockito.mock(WrappedSession.class);
        ui = Mockito.mock(UI.class);
        uiInternals = Mockito.mock(UIInternals.class);
        dependencyList = Mockito.mock(DependencyList.class);

        Mockito.when(request.getService()).thenReturn(service);
        Mockito.when(request.getWrappedSession()).thenReturn(wrappedSession);
        Mockito.when(session.getService()).thenReturn(service);

        Mockito.when(ui.getInternals()).thenReturn(uiInternals);
        Mockito.when(ui.getSession()).thenReturn(session);
        Mockito.when(ui.getCsrfToken()).thenReturn(csrfToken);

        deploymentConfiguration = Mockito.mock(DeploymentConfiguration.class);
        Mockito.when(service.getDeploymentConfiguration())
                .thenReturn(deploymentConfiguration);
        Mockito.when(deploymentConfiguration.getMaxRequestBodySize())
                .thenReturn(-1L);

        uiTree = new StateTree(uiInternals);
        Mockito.when(uiInternals.getStateTree()).thenReturn(uiTree);
        Mockito.when(uiInternals.getDependencyList())
                .thenReturn(dependencyList);

        serverRpcHandler = new ServerRpcHandler();
    }

    @Test
    void handleRpc_resynchronize_throwsExceptionAndDirtiesTreeAndClearsDependenciesSent()
            throws IOException,
            ServerRpcHandler.InvalidUIDLSecurityKeyException,
            ServerRpcHandler.MessageIdSyncException {
        // given
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[], \"resynchronize\": true, \"clientId\":1}");
        uiTree.collectChanges(c -> { // clean tree
        });

        assertThrows(ServerRpcHandler.ResynchronizationRequiredException.class,
                () -> serverRpcHandler.handleRpc(ui, reader, request));

        // then there are dirty nodes
        assertTrue(uiTree.hasDirtyNodes());

        // the dependencies-sent cache was cleared
        Mockito.verify(dependencyList).clearPendingSendToClient();
    }

    @Test
    void handleRpc_duplicateMessage_throwsResendPayload()
            throws InvalidUIDLSecurityKeyException,
            ServerRpcHandler.MessageIdSyncException {
        String msg = "{\"" + ApplicationConstants.CLIENT_TO_SERVER_ID + "\":1}";
        ServerRpcHandler handler = new ServerRpcHandler();

        ui = new UI();
        ui.getInternals().setSession(session);
        ui.getInternals().setLastProcessedClientToServerId(1,
                MessageDigestUtil.sha256(msg));

        assertThrows(ServerRpcHandler.ClientResentPayloadException.class,
                () -> handler.handleRpc(ui, msg, request));
    }

    @Test
    void handleRpc_unexpectedMessage_throw()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        String msg = "{\"" + ApplicationConstants.CLIENT_TO_SERVER_ID + "\":1}";
        ServerRpcHandler handler = new ServerRpcHandler();

        ui = new UI();
        ui.getInternals().setSession(session);

        assertThrows(ServerRpcHandler.MessageIdSyncException.class,
                () -> handler.handleRpc(ui, msg, request));
    }

    @Test
    void handleRpc_unexpectedMessage_exceptionContainsCorrectIds()
            throws InvalidUIDLSecurityKeyException, IOException {
        String msg = "{\"" + ApplicationConstants.CLIENT_TO_SERVER_ID + "\":5}";
        ServerRpcHandler handler = new ServerRpcHandler();

        ui = new UI();
        ui.getInternals().setSession(session);
        // Set the last processed ID to 0, so expected is 1
        ui.getInternals().setLastProcessedClientToServerId(0,
                MessageDigestUtil.sha256(""));

        var e = assertThrows(ServerRpcHandler.MessageIdSyncException.class,
                () -> handler.handleRpc(ui, msg, request));
        assertEquals(1, e.getExpectedId());
        assertEquals(5, e.getReceivedId());
        assertTrue(e.getMessage().contains("Expected: 1"));
        assertTrue(e.getMessage().contains("got: 5"));
    }

    @Test
    void handleRpc_dauEnforcement_throws()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        Mockito.when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
                .thenReturn(new EnforcementException("Block"));

        ui = new UI();
        ui.getInternals().setSession(session);

        assertThrows(DauEnforcementException.class,
                () -> handler.handleRpc(ui, reader, request));
    }

    @Test
    void handleRpc_dauEnforcement_pollEvent_doNoThrow()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"ui-poll\" }], \"syncId\": 0, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        Mockito.when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
                .thenReturn(new EnforcementException("Block"));

        ui = new UI();
        ui.getInternals().setSession(session);

        try {
            handler.handleRpc(ui, reader, request);
        } catch (DauEnforcementException e) {
            fail("UI Poll request should not be blocked");
        }
    }

    @Test
    void handleRpc_dauEnforcement_pollEventMixedWithOtherEvents_throw()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"ui-poll\" },{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        Mockito.when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
                .thenReturn(new EnforcementException("Block"));

        ui = new UI();
        ui.getInternals().setSession(session);

        assertThrows(DauEnforcementException.class,
                () -> handler.handleRpc(ui, reader, request));
    }

    @Test
    void handleRpc_dauEnforcement_resynchronization_doNoThrow()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"resynchronize\": true, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        Mockito.when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
                .thenReturn(new EnforcementException("Block"));

        ui = new UI();
        ui.getInternals().setSession(session);

        assertThrows(ServerRpcHandler.ResynchronizationRequiredException.class,
                () -> handler.handleRpc(ui, reader, request));
    }

    @Test
    void handleRpc_dauEnforcement_unloadBeacon_doNoThrow()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"UNLOAD\": true, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        Mockito.when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
                .thenReturn(new EnforcementException("Block"));

        ui = new UI();
        ui.getInternals().setSession(session);

        try {
            handler.handleRpc(ui, reader, request);
        } catch (EnforcementException e) {
            fail("Unload beacon request should not be blocked");
        }
    }

    @Test
    void handleRpc_dauEnforcement_returnChannelMessage_doNoThrow()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"channel\", \"node\" : 1, \"channel\": 0 }], \"syncId\": 0, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        Mockito.when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
                .thenReturn(new EnforcementException("Block"));

        ui = new UI();
        ui.getInternals().setSession(session);

        try {
            handler.handleRpc(ui, reader, request);
        } catch (EnforcementException e) {
            fail("UI Poll request should not be blocked");
        }
    }

    @Test
    void handleRpc_dauEnforcement_returnChannelMessageMixedWithOtherEvents_throw()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"channel\", \"node\" : 1, \"channel\": 0 },{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        Mockito.when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
                .thenReturn(new EnforcementException("Block"));

        ui = new UI();
        ui.getInternals().setSession(session);

        assertThrows(DauEnforcementException.class,
                () -> handler.handleRpc(ui, reader, request));
    }

    @Test
    void handleRpc_unloadBeacon_pushConnected_disconnectsPushBeforeClosingUI()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        AtmosphereResource resource = mock(AtmosphereResource.class);
        AtmospherePushConnection pushConnection = new AtmospherePushConnection(
                ui);
        pushConnection.connect(resource);
        when(uiInternals.getPushConnection()).thenReturn(pushConnection);
        doAnswer(invocation -> {
            assertEquals(AtmospherePushConnection.State.DISCONNECTED,
                    pushConnection.getState(),
                    "Push should be disconnected before the UI is closed");
            return null;
        }).when(ui).close();

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[], \"UNLOAD\": true, \"clientId\":0}");
        serverRpcHandler.handleRpc(ui, reader, request);

        verify(ui).close();
        verify(resource).close();
        assertEquals(AtmospherePushConnection.State.DISCONNECTED,
                pushConnection.getState());
    }

    @Test
    void handleRpc_unloadBeacon_pushNotConnected_closesUIWithoutDisconnect()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        PushConnection pushConnection = mock(PushConnection.class);
        when(pushConnection.isConnected()).thenReturn(false);
        when(uiInternals.getPushConnection()).thenReturn(pushConnection);

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[], \"UNLOAD\": true, \"clientId\":0}");
        serverRpcHandler.handleRpc(ui, reader, request);

        verify(pushConnection, never()).disconnect();
        verify(ui).close();
    }

    @Test
    void handleRpc_unloadBeacon_preserveOnRefresh_doesNotDisconnectPush()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        PushConnection pushConnection = mock(PushConnection.class);
        when(uiInternals.getPushConnection()).thenReturn(pushConnection);
        when(uiInternals.getActiveRouterTargetsChain())
                .thenReturn(List.of(new PreservedView()));

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[], \"UNLOAD\": true, \"clientId\":0}");
        serverRpcHandler.handleRpc(ui, reader, request);

        verify(pushConnection, never()).disconnect();
        verify(ui, never()).close();
    }

    @PreserveOnRefresh
    @Tag("div")
    private static class PreservedView extends Component {
    }

    @Test
    void handleRpc_firesRpcInvocationListener_withTypeNameAndNode()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        Mockito.when(service.hasRpcInvocationListeners()).thenReturn(true);
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");
        ui = new UI();
        ui.getInternals().setSession(session);

        serverRpcHandler.handleRpc(ui, reader, request);

        ArgumentCaptor<RpcInvocationEvent> captor = ArgumentCaptor
                .forClass(RpcInvocationEvent.class);
        Mockito.verify(service).fireRpcInvocationStarted(captor.capture());
        // Ended is always fired (in a finally) so observers can close spans.
        Mockito.verify(service).fireRpcInvocationEnded(ArgumentMatchers.any());
        RpcInvocationEvent event = captor.getValue();
        assertEquals("event", event.getType());
        assertEquals("click", event.getName());
        assertEquals(1, event.getNodeId());
    }

    private void enableDau() {
        Mockito.when(deploymentConfiguration.isProductionMode())
                .thenReturn(true);
        Mockito.when(deploymentConfiguration.getBooleanProperty(
                ArgumentMatchers.eq(Constants.DAU_TOKEN),
                ArgumentMatchers.anyBoolean())).thenReturn(true);
    }
}
