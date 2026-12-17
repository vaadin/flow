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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.atmosphere.cpr.AtmosphereResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.DependencyList;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.ElementFactory;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.MessageDigestUtil;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.router.PreserveOnRefresh;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.ErrorEvent;
import com.vaadin.flow.server.ErrorHandler;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServiceEventBus;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedSession;
import com.vaadin.flow.server.communication.ServerRpcHandler.InvalidUIDLSecurityKeyException;
import com.vaadin.flow.server.dau.DAUUtils;
import com.vaadin.flow.server.dau.DauEnforcementException;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.signals.local.ValueSignal;
import com.vaadin.pro.licensechecker.dau.EnforcementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServerRpcHandlerTest {

    private static final Duration PAUSE = Duration.ofMillis(5);

    @Tag("button")
    private static class TestButton extends Component {
    }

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
        request = mock(VaadinRequest.class);
        service = mock(VaadinService.class);
        when(service.getEventBus())
                .thenReturn(new VaadinServiceEventBus(service));
        session = mock(VaadinSession.class);
        wrappedSession = mock(WrappedSession.class);
        ui = mock(UI.class);
        uiInternals = mock(UIInternals.class);
        dependencyList = mock(DependencyList.class);

        when(request.getService()).thenReturn(service);
        when(request.getWrappedSession()).thenReturn(wrappedSession);
        when(session.getService()).thenReturn(service);

        when(ui.getInternals()).thenReturn(uiInternals);
        when(ui.getSession()).thenReturn(session);
        when(ui.getSessionOrThrow()).thenCallRealMethod();
        when(ui.getCsrfToken()).thenReturn(csrfToken);

        deploymentConfiguration = mock(DeploymentConfiguration.class);
        when(service.getDeploymentConfiguration())
                .thenReturn(deploymentConfiguration);
        when(deploymentConfiguration.getMaxRequestBodySize()).thenReturn(-1L);

        uiTree = new StateTree(uiInternals);
        when(uiInternals.getStateTree()).thenReturn(uiTree);
        when(uiInternals.getDependencyList()).thenReturn(dependencyList);

        serverRpcHandler = new ServerRpcHandler();
    }

    @Test
    void handleRpc_resynchronize_firesEventThrowsExceptionAndDirtiesTreeAndClearsDependenciesSent()
            throws IOException,
            ServerRpcHandler.InvalidUIDLSecurityKeyException,
            ServerRpcHandler.MessageIdSyncException {
        // given
        List<UIResynchronizationEvent> events = new ArrayList<>();
        service.getEventBus().addListener(UIResynchronizationEvent.class,
                events::add);
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[], \"resynchronize\": true, \"clientId\":1}");
        uiTree.collectChanges(c -> { // clean tree
        });

        assertThrows(ServerRpcHandler.ResynchronizationRequiredException.class,
                () -> serverRpcHandler.handleRpc(ui, reader, request));

        // then there are dirty nodes
        assertTrue(uiTree.hasDirtyNodes());

        // the dependencies-sent cache was cleared
        verify(dependencyList).clearPendingSendToClient();

        assertEquals(1, events.size());
        assertSame(ui, events.get(0).getUI());
    }

    @ParameterizedTest
    @CsvSource({ "'', the client sent no key for UI 3",
            "key-of-ui-4, the key sent to UI 3 belongs to UI 4 of the same session",
            "unknown-key, the key sent to UI 3 belongs to no UI of the session" })
    void handleRpc_invalidCsrfToken_messageTellsWhereTheKeyIsFrom(
            String sentToken, String expectedMessageStart) {
        when(deploymentConfiguration.isXsrfProtectionEnabled())
                .thenReturn(true);
        when(ui.getUIId()).thenReturn(3);
        when(ui.getCsrfToken()).thenReturn("key-of-ui-3");
        UI otherUi = mock(UI.class);
        when(otherUi.getUIId()).thenReturn(4);
        when(otherUi.getCsrfToken()).thenReturn("key-of-ui-4");
        when(session.getUIs()).thenReturn(List.of(ui, otherUi));
        String msg = "{\"csrfToken\": \"" + sentToken + "\", \"rpc\":[]}";

        InvalidUIDLSecurityKeyException e = assertThrows(
                InvalidUIDLSecurityKeyException.class,
                () -> serverRpcHandler.handleRpc(ui, msg, request));

        assertTrue(e.getMessage().startsWith(expectedMessageStart),
                e.getMessage());
        // The message is logged, so it must not reveal any key
        assertFalse(e.getMessage().contains("key-of-ui"), e.getMessage());
        assertFalse(e.getMessage().contains("unknown-key"), e.getMessage());
    }

    @Test
    void handleRpc_duplicateMessage_firesEventAndThrowsResendPayload()
            throws InvalidUIDLSecurityKeyException,
            ServerRpcHandler.MessageIdSyncException {
        List<ClientMessageResentEvent> events = new ArrayList<>();
        service.getEventBus().addListener(ClientMessageResentEvent.class,
                events::add);
        String msg = "{\"" + ApplicationConstants.CLIENT_TO_SERVER_ID + "\":1}";
        ServerRpcHandler handler = new ServerRpcHandler();

        ui = new UI();
        ui.getInternals().setSession(session);
        ui.getInternals().setLastProcessedClientToServerId(1,
                MessageDigestUtil.sha256(msg));

        assertThrows(ServerRpcHandler.ClientResentPayloadException.class,
                () -> handler.handleRpc(ui, msg, request));
        assertEquals(1, events.size());
        assertSame(ui, events.get(0).getUI());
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
    void handleRpc_unexpectedMessage_exceptionAndEventContainCorrectIds()
            throws InvalidUIDLSecurityKeyException, IOException {
        List<MessageIdSyncErrorEvent> events = new ArrayList<>();
        service.getEventBus().addListener(MessageIdSyncErrorEvent.class,
                events::add);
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

        assertEquals(1, events.size());
        MessageIdSyncErrorEvent event = events.get(0);
        assertSame(ui, event.getUI());
        assertEquals(1, event.getExpectedId());
        assertEquals(5, event.getReceivedId());
    }

    @Test
    void handleRpc_dauEnforcement_throws()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        enableDau();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");
        ServerRpcHandler handler = new ServerRpcHandler();
        when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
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
        when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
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
        when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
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
        when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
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
        when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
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
        when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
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
        when(request.getAttribute(DAUUtils.ENFORCEMENT_EXCEPTION_KEY))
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
        List<RpcInvocationStartedEvent> started = new ArrayList<>();
        List<RpcInvocationEndedEvent> ended = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                started::add);
        service.getEventBus().addListener(RpcInvocationEndedEvent.class,
                ended::add);
        ui = new UI();
        ui.getInternals().setSession(session);
        TestButton button = new TestButton();
        button.getElement().addEventListener("click", event -> pause(PAUSE));
        ui.add(button);
        int nodeId = button.getElement().getNode().getId();
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : " + nodeId
                + ", \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");

        serverRpcHandler.handleRpc(ui, reader, request);

        assertEquals(1, started.size());
        // Ended is always fired (in a finally) so observers can close spans.
        assertEquals(1, ended.size());
        RpcInvocationStartedEvent event = started.get(0);
        assertEquals("event", event.getType());
        assertEquals("click", event.getName());
        assertEquals(nodeId, event.getNodeId());
        assertSame(button, event.getComponent().orElseThrow());
        // Measured by Flow around the handling, so it covers the listener
        assertTrue(ended.get(0).getDuration().compareTo(PAUSE) >= 0,
                "duration " + ended.get(0).getDuration());
        assertTrue(ended.get(0).getError().isEmpty());
    }

    @Test
    void handleRpc_mapSync_firesRpcInvocationEvents_withSyncedPropertyAsName()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        // The events must bracket the property change event, so that a listener
        // timing the invocation measures the application code it runs.
        List<String> sequence = new ArrayList<>();
        List<RpcInvocationStartedEvent> started = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                event -> {
                    started.add(event);
                    sequence.add("started");
                });
        service.getEventBus().addListener(RpcInvocationEndedEvent.class,
                event -> sequence.add("ended"));

        ui = new UI();
        ui.getInternals().setSession(session);
        Element input = ElementFactory.createInput();
        input.addPropertyChangeListener("value", "change",
                event -> sequence.add("changeEvent"));
        ui.getElement().appendChild(input);
        int nodeId = input.getNode().getId();

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"mSync\", \"node\" : " + nodeId
                + ", \"feature\": 1, \"property\": \"value\", \"value\": \"typed\" }], \"syncId\": 0, \"clientId\":0}");

        serverRpcHandler.handleRpc(ui, reader, request);

        assertEquals(1, started.size());
        RpcInvocationStartedEvent event = started.get(0);
        assertEquals(JsonConstants.RPC_TYPE_MAP_SYNC, event.getType());
        assertEquals("value", event.getName());
        assertEquals(nodeId, event.getNodeId());
        assertEquals(List.of("started", "changeEvent", "ended"), sequence);
    }

    @Test
    void handleRpc_mapSyncListenerThrows_firesRpcInvocationFailed_withSyncedPropertyAsName()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        when(session.getErrorHandler()).thenReturn(mock(ErrorHandler.class));
        List<String> sequence = new ArrayList<>();
        List<RpcInvocationFailedEvent> failed = new ArrayList<>();
        List<RpcInvocationEndedEvent> ended = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                event -> sequence.add("started"));
        service.getEventBus().addListener(RpcInvocationFailedEvent.class,
                event -> {
                    failed.add(event);
                    sequence.add("failed");
                });
        service.getEventBus().addListener(RpcInvocationEndedEvent.class,
                event -> {
                    ended.add(event);
                    sequence.add("ended");
                });

        ui = new UI();
        ui.getInternals().setSession(session);
        RuntimeException failure = new RuntimeException("in value change");
        Element input = ElementFactory.createInput();
        input.addPropertyChangeListener("value", "change", event -> {
            throw failure;
        });
        ui.getElement().appendChild(input);
        int nodeId = input.getNode().getId();

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"mSync\", \"node\" : " + nodeId
                + ", \"feature\": 1, \"property\": \"value\", \"value\": \"typed\" }], \"syncId\": 0, \"clientId\":0}");

        serverRpcHandler.handleRpc(ui, reader, request);

        assertEquals(List.of("started", "failed", "ended"), sequence);
        assertEquals("value", failed.get(0).getName());
        assertSame(failure, failed.get(0).getError());
        // The ended event reports the failure itself, so a listener timing
        // invocations does not have to pair it with the failed event
        assertSame(failure, ended.get(0).getError().orElseThrow());
        assertFalse(ended.get(0).getDuration().isNegative());
    }

    @Test
    void handleRpc_invocationsForMissingNode_reportsEventButNotPropertySync()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        List<RpcInvocationStartedEvent> started = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                started::add);
        ui = new UI();
        ui.getInternals().setSession(session);

        // Node 99 does not exist, so both invocations are discarded unhandled.
        // The event is still reported because it is observed around the routing
        // to the handler, while the property sync is observed around a change
        // event that is never produced.
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 99, \"event\": \"click\" },"
                + "{\"type\": \"mSync\", \"node\" : 99, \"feature\": 1, \"property\": \"value\", \"value\": \"typed\" }],"
                + " \"syncId\": 0, \"clientId\":0}");

        serverRpcHandler.handleRpc(ui, reader, request);

        assertEquals(1, started.size());
        assertEquals(JsonConstants.RPC_TYPE_EVENT, started.get(0).getType());
        assertTrue(started.get(0).getComponent().isEmpty(),
                "a node that is not in the UI has no component");
    }

    @Test
    void handleRpc_onlyOnePhaseObserved_stillFiresThatPhase()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        // Observing a single phase is enough to be notified of it: a listener
        // that only times completions never registers for the started event.
        List<RpcInvocationEndedEvent> ended = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationEndedEvent.class,
                ended::add);
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"event\", \"node\" : 1, \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");
        ui = new UI();
        ui.getInternals().setSession(session);

        serverRpcHandler.handleRpc(ui, reader, request);

        assertEquals(1, ended.size());
        assertEquals("click", ended.get(0).getName());
    }

    @Test
    void handleRpc_mapSyncFailsUnobserved_stillReachesErrorHandler()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        // Nothing observes the invocation, which is the default: wrapping the
        // handling in the phase events must not change where a failure goes.
        ErrorHandler errorHandler = mock(ErrorHandler.class);
        when(session.getErrorHandler()).thenReturn(errorHandler);

        ui = new UI();
        ui.getInternals().setSession(session);
        RuntimeException failure = new RuntimeException("in value change");
        Element input = ElementFactory.createInput();
        input.addPropertyChangeListener("value", "change", event -> {
            throw failure;
        });
        ui.getElement().appendChild(input);
        int nodeId = input.getNode().getId();

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"mSync\", \"node\" : " + nodeId
                + ", \"feature\": 1, \"property\": \"value\", \"value\": \"typed\" }], \"syncId\": 0, \"clientId\":0}");

        serverRpcHandler.handleRpc(ui, reader, request);

        ArgumentCaptor<ErrorEvent> captor = ArgumentCaptor
                .forClass(ErrorEvent.class);
        verify(errorHandler).error(captor.capture());
        assertSame(failure, captor.getValue().getThrowable());
    }

    @Test
    void handleRpc_mapSyncOfSignalBoundProperty_bracketsNoChangeEvent()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        // A signal write callback is application code that runs while the value
        // is applied, before the events, and leaves no change event to fire.
        List<String> sequence = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                event -> sequence.add("started"));
        service.getEventBus().addListener(RpcInvocationEndedEvent.class,
                event -> sequence.add("ended"));

        ui = new UI();
        ui.getInternals().setSession(session);
        Element input = ElementFactory.createInput();
        input.addPropertyChangeListener("value", "change",
                event -> sequence.add("changeEvent"));
        ui.getElement().appendChild(input);
        ValueSignal<String> signal = new ValueSignal<>("");
        input.bindProperty("value", signal, value -> {
            sequence.add("writeCallback");
            signal.set(value);
        });
        int nodeId = input.getNode().getId();

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"mSync\", \"node\" : " + nodeId
                + ", \"feature\": 1, \"property\": \"value\", \"value\": \"typed\" }], \"syncId\": 0, \"clientId\":0}");

        serverRpcHandler.handleRpc(ui, reader, request);

        assertEquals(List.of("writeCallback", "started", "ended"), sequence);
    }

    @Test
    void handleRpc_mapSyncOfReadOnlySignalBoundProperty_reportsFailureAndAborts()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        // A binding with no write callback rejects the write while the value is
        // applied. The client is told about it by the request being aborted, so
        // the failure must keep propagating out of handleRpc.
        List<String> sequence = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                event -> sequence.add("started"));
        service.getEventBus().addListener(RpcInvocationFailedEvent.class,
                event -> sequence.add("failed:" + event.getName()));
        service.getEventBus().addListener(RpcInvocationEndedEvent.class,
                event -> sequence.add("ended"));

        ui = new UI();
        ui.getInternals().setSession(session);
        Element input = ElementFactory.createInput();
        input.addPropertyChangeListener("value", "change", event -> {
        });
        ui.getElement().appendChild(input);
        input.bindProperty("value", new ValueSignal<>("read-only"), null);
        int nodeId = input.getNode().getId();

        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"mSync\", \"node\" : " + nodeId
                + ", \"feature\": 1, \"property\": \"value\", \"value\": \"typed\" }], \"syncId\": 0, \"clientId\":0}");

        assertThrows(IllegalStateException.class,
                () -> serverRpcHandler.handleRpc(ui, reader, request));
        assertEquals(List.of("started", "failed:value", "ended"), sequence);
    }

    @Test
    void handleRpc_mapSyncOfNonSynchronizedProperty_reportsFailureAndAborts()
            throws InvalidUIDLSecurityKeyException, IOException,
            ServerRpcHandler.MessageIdSyncException {
        // Applying the value fails before there is any change event to observe,
        // so the invocation is reported as failed at that point. Refusing a
        // value the client should not have sent still aborts the request, so
        // the invocation that follows it is never reached.
        List<String> sequence = new ArrayList<>();
        List<RpcInvocationFailedEvent> failed = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                event -> sequence.add("started:" + event.getType()));
        service.getEventBus().addListener(RpcInvocationFailedEvent.class,
                event -> {
                    failed.add(event);
                    sequence.add("failed:" + event.getName());
                });
        service.getEventBus().addListener(RpcInvocationEndedEvent.class,
                event -> sequence.add("ended:" + event.getType()));

        ui = new UI();
        ui.getInternals().setSession(session);
        Element input = ElementFactory.createInput();
        ui.getElement().appendChild(input);
        int nodeId = input.getNode().getId();

        // "value" is never made synchronized on the element, so it is vetoed
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"mSync\", \"node\" : " + nodeId
                + ", \"feature\": 1, \"property\": \"value\", \"value\": \"typed\" },"
                + "{\"type\": \"event\", \"node\" : " + nodeId
                + ", \"event\": \"click\" }], \"syncId\": 0, \"clientId\":0}");

        assertThrows(IllegalArgumentException.class,
                () -> serverRpcHandler.handleRpc(ui, reader, request));

        assertEquals(List.of("started:mSync", "failed:value", "ended:mSync"),
                sequence);
        assertInstanceOf(IllegalArgumentException.class,
                failed.get(0).getError());
    }

    @Test
    void handleRpc_unsupportedInvocationType_throwsWithoutReportingIt() {
        List<RpcInvocationStartedEvent> started = new ArrayList<>();
        service.getEventBus().addListener(RpcInvocationStartedEvent.class,
                started::add);
        StringReader reader = new StringReader("{\"csrfToken\": \"" + csrfToken
                + "\", \"rpc\":[{\"type\": \"notAnRpcType\", \"node\" : 1 }], \"syncId\": 0, \"clientId\":0}");
        ui = new UI();
        ui.getInternals().setSession(session);

        assertThrows(IllegalArgumentException.class,
                () -> serverRpcHandler.handleRpc(ui, reader, request));
        // There is no handler to route to, so nothing was ever invoked
        assertTrue(started.isEmpty());
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void enableDau() {
        when(deploymentConfiguration.isProductionMode()).thenReturn(true);
        when(deploymentConfiguration.getBooleanProperty(eq(Constants.DAU_TOKEN),
                anyBoolean())).thenReturn(true);
    }
}
