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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;

import com.vaadin.experimental.CoreFeatureFlagProvider;
import com.vaadin.experimental.DisabledFeatureException;
import com.vaadin.experimental.FeatureFlags;
import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import com.vaadin.flow.component.page.History;
import com.vaadin.flow.component.page.History.HistoryStateChangeEvent;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.ElementDetachEvent;
import com.vaadin.flow.dom.Node;
import com.vaadin.flow.dom.NodeVisitor;
import com.vaadin.flow.dom.impl.AbstractTextElementStateProvider;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.function.SerializableRunnable;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.MockLogger;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationListener;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterListener;
import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.BeforeLeaveEvent;
import com.vaadin.flow.router.BeforeLeaveListener;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.ListenerPriority;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.NavigationTrigger;
import com.vaadin.flow.router.NotFoundException;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteConfiguration;
import com.vaadin.flow.router.RouteNotFoundError;
import com.vaadin.flow.router.RouteParam;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.RoutePrefix;
import com.vaadin.flow.router.Router;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.router.internal.AfterNavigationHandler;
import com.vaadin.flow.router.internal.BeforeEnterHandler;
import com.vaadin.flow.router.internal.BeforeLeaveHandler;
import com.vaadin.flow.server.ErrorHandler;
import com.vaadin.flow.server.InvalidRouteConfigurationException;
import com.vaadin.flow.server.MockVaadinContext;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.MockVaadinSession;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.shared.Registration;
import com.vaadin.tests.util.AlwaysLockedVaadinSession;
import com.vaadin.tests.util.MockUI;

import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class UITest {

    @Route("")
    @Tag(Tag.DIV)
    public static class RootNavigationTarget extends Component {

    }

    @Route("foo/bar")
    @Tag(Tag.DIV)
    public static class FooBarNavigationTarget extends Component {

    }

    @Route(value = ":barParam/bar", layout = FooBarParamParentNavigationTarget.class)
    @Tag(Tag.DIV)
    public static class FooBarParamNavigationTarget extends Component {

    }

    @RoutePrefix("foo/:fooParam")
    @Tag(Tag.DIV)
    public static class FooBarParamParentNavigationTarget extends Component
            implements RouterLayout {

    }

    @Route("foo-bar")
    @Tag(Tag.DIV)
    public static class Parameterized extends Component
            implements HasUrlParameter<String> {

        @Override
        public void setParameter(BeforeEvent event, String parameter) {
        }

    }

    @Tag(Tag.DIV)
    public static class ParameterizedNotRoute extends Component
            implements HasUrlParameter<Integer> {

        @Override
        public void setParameter(BeforeEvent event, Integer parameter) {
        }

    }

    private static class AttachableComponent extends Component {
        public AttachableComponent() {
            super(new Element("div"));
        }
    }

    private static class ContainerComponent extends AttachableComponent
            implements HasComponents {
    }

    private static class AttachedElementStateProvider
            extends AbstractTextElementStateProvider {

        @Override
        public boolean supports(StateNode node) {
            return true;
        }

        @Override
        public Node getParent(StateNode node) {
            return null;
        }

        @Override
        public String getTextContent(StateNode node) {
            return null;
        }

        @Override
        public void setTextContent(StateNode node, String textContent) {
        }

        @Override
        public void visit(StateNode node, NodeVisitor visitor) {
        }
    }

    @AfterEach
    public void tearDown() {
        CurrentInstance.clearAll();
    }

    @Test
    public void getLastUpdateSentTimestamp_delegatesToInternals() {
        UI ui = new UI();
        initUI(ui, "", null);

        assertEquals(ui.getInternals().getLastUpdateSentTimestamp(),
                ui.getLastUpdateSentTimestamp());
    }

    @Test
    public void elementIsBody() {
        UI ui = new UI();

        assertEquals("body", ui.getElement().getTag());
    }

    private static UI createTestUI() {
        MockLogger mockLogger = new MockLogger();
        UI ui = new UI() {
            @Override
            public void doInit(VaadinRequest request, int uiId, String appId) {

            }

            @Override
            Logger getLogger() {
                return mockLogger;
            }
        };

        return ui;
    }

    private static MockUI createAccessableTestUI() {
        // Needs a service to be able to do service.accessSession
        MockVaadinSession session = new MockVaadinSession(
                new MockVaadinServletService());
        session.lock();
        MockUI ui = new MockUI(session);
        session.unlock();
        return ui;
    }

    private static void initUI(UI ui, String initialLocation,
            ArgumentCaptor<Integer> statusCodeCaptor)
            throws InvalidRouteConfigurationException {
        VaadinServletRequest request = mock(VaadinServletRequest.class);
        VaadinResponse response = mock(VaadinResponse.class);

        String pathInfo;
        if (initialLocation.isEmpty()) {
            pathInfo = null;
        } else {
            assertFalse(initialLocation.startsWith("/"));
            pathInfo = "/" + initialLocation;
        }
        when(request.getPathInfo()).thenReturn(pathInfo);

        VaadinService service = new MockVaadinServletService() {
            @Override
            public VaadinContext getContext() {
                return new MockVaadinContext();
            }
        };
        service.setCurrentInstances(request, response);

        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        DeploymentConfiguration config = mock(DeploymentConfiguration.class);
        when(config.isProductionMode()).thenReturn(false);
        when(config.getFrontendFolder()).thenReturn(new File("front"));
        when(config.getProjectFolder()).thenReturn(new File("./"));
        when(config.getBuildFolder()).thenReturn("build");

        session.lock();
        ((MockVaadinServletService) service).setConfiguration(config);
        ui.getInternals().setSession(session);

        RouteConfiguration routeConfiguration = RouteConfiguration
                .forRegistry(ui.getInternals().getRouter().getRegistry());

        routeConfiguration.update(() -> {
            routeConfiguration.getHandledRegistry().clean();
            Arrays.asList(RootNavigationTarget.class,
                    FooBarNavigationTarget.class, Parameterized.class,
                    FooBarParamNavigationTarget.class)
                    .forEach(routeConfiguration::setAnnotatedRoute);
        });

        ui.doInit(request, 0, "foo");
        ui.getInternals().getRouter().initializeUI(ui,
                requestToLocation(request));

        session.unlock();

        if (statusCodeCaptor != null) {
            verify(response).setStatus(statusCodeCaptor.capture());
        }
    }

    public static Location requestToLocation(VaadinRequest request) {
        return new Location(request.getPathInfo(),
                QueryParameters.full(request.getParameterMap()));
    }

    @Test
    public void scrollAttribute() {
        UI ui = new UI();
        assertNull(ui.getElement().getAttribute("scroll"),
                "'scroll' attribute shouldn't be set for the "
                        + "UI element which represents 'body' tag");
    }

    @Test
    public void testInitialLocation()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        assertEquals("", ui.getInternals().getActiveViewLocation().getPath());
    }

    @Test
    public void navigateWithQueryStringAndFragmentInLocation_bothAreParsed()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        ui.navigate("foo/bar?t=abc&t=def#total");

        Location location = ui.getInternals().getActiveViewLocation();
        assertEquals("foo/bar", location.getPath());
        assertEquals(List.of("abc", "def"),
                location.getQueryParameters().getParameters().get("t"));
        assertEquals("foo/bar?t=abc&t=def#total",
                location.getPathWithQueryParameters());
        assertThat(ui.getCurrentView(),
                instanceOf(FooBarNavigationTarget.class));
    }

    @Test
    public void navigateWithQuestionMarkInFragment_fragmentKeptIntact()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        // '?' is a legal fragment character and does not start a query string
        ui.navigate("foo/bar#a?b");

        Location location = ui.getInternals().getActiveViewLocation();
        assertEquals("foo/bar", location.getPath());
        assertEquals(Collections.emptyMap(),
                location.getQueryParameters().getParameters());
        assertEquals("foo/bar#a?b", location.getPathWithQueryParameters());
        assertThat(ui.getCurrentView(),
                instanceOf(FooBarNavigationTarget.class));
    }

    @Test
    public void navigateToFragmentOnly_leftToClientRouter()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);
        ui.navigate("foo/bar");
        dumpClientNavigations(ui);

        // A fragment must not be resolved to the "" route
        ui.navigate("#total");

        assertThat(ui.getCurrentView(),
                instanceOf(FooBarNavigationTarget.class));
        assertEquals("foo/bar", ui.getInternals().getActiveViewLocation()
                .getPathWithQueryParameters());
        assertEquals(List.of("#total"), dumpClientNavigations(ui),
                "The fragment should have been handed to the client router");
    }

    @Test
    public void navigateToQueryStringWithFragment_resolvedToRootRoute()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);
        ui.navigate("foo/bar");
        dumpClientNavigations(ui);

        // A query string identifies the "" route just like it does without a
        // fragment, so only the fragment is left for the client
        ui.navigate("?tab=items#total");

        assertThat(ui.getCurrentView(), instanceOf(RootNavigationTarget.class));
        assertEquals("?tab=items#total", ui.getInternals()
                .getActiveViewLocation().getPathWithQueryParameters());
        assertEquals(List.of(), dumpClientNavigations(ui));
    }

    private static List<String> dumpClientNavigations(UI ui) {
        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();
        return ui.getInternals().dumpPendingJavaScriptInvocations().stream()
                .map(PendingJavaScriptInvocation::getInvocation)
                .filter(invocation -> UI.CLIENT_NAVIGATE_TO
                        .equals(invocation.getExpression()))
                .map(invocation -> (String) invocation.getParameters().get(0))
                .toList();
    }

    @Test
    public void navigateWithSeparateQueryParameters_parametersAreApplied()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        ui.navigate("foo/bar", QueryParameters.of("t", "abc"));

        Location location = ui.getInternals().getActiveViewLocation();
        assertEquals("foo/bar", location.getPath());
        assertEquals("t=abc", location.getQueryParameters().getQueryString());
        assertThat(ui.getCurrentView(),
                instanceOf(FooBarNavigationTarget.class));
    }

    @Test
    public void navigateToClassWithQueryParameters_parametersAreApplied()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        assertEquals(
                FooBarNavigationTarget.class, ui
                        .navigate(FooBarNavigationTarget.class,
                                QueryParameters.of("t", "abc"))
                        .get().getClass());

        Location location = ui.getInternals().getActiveViewLocation();
        assertEquals("foo/bar", location.getPath());
        assertEquals("t=abc", location.getQueryParameters().getQueryString());

        assertEquals(
                Parameterized.class, ui
                        .navigate(Parameterized.class, "baz",
                                QueryParameters.of("t", "def"))
                        .get().getClass());

        location = ui.getInternals().getActiveViewLocation();
        assertEquals("foo-bar/baz", location.getPath());
        assertEquals("t=def", location.getQueryParameters().getQueryString());
    }

    @Test
    public void navigateWithQueryStringOrFragmentAndQueryParameters_throws()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        QueryParameters parameters = QueryParameters.of("t", "def");
        for (String locationString : List.of("foo/bar?t=abc", "foo/bar#total",
                "foo/bar#a?b")) {
            IllegalArgumentException exception = assertThrows(
                    IllegalArgumentException.class,
                    () -> ui.navigate(locationString, parameters));
            assertTrue(exception.getMessage().contains("navigate(String)"),
                    "The message should name the overload to use instead: "
                            + exception.getMessage());
        }
    }

    @Test
    public void locationAfterServerNavigation()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        ui.navigate("foo/bar");

        assertEquals("foo/bar",
                ui.getInternals().getActiveViewLocation().getPath());
        List<HasElement> chain = ui.getInternals()
                .getActiveRouterTargetsChain();
        assertEquals(1, chain.size());
        Component currentRoute = ui.getCurrentView();
        assertThat(currentRoute, instanceOf(FooBarNavigationTarget.class));
    }

    @Test
    public void navigateToShownView_notReinstantiated_shownInstanceReturned()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        FooBarNavigationTarget shownView = ui
                .navigate(FooBarNavigationTarget.class).orElseThrow();

        // Navigating to the location that is already shown does nothing, so
        // the returned Optional holds the view that is already shown
        FooBarNavigationTarget sameView = ui
                .navigate(FooBarNavigationTarget.class).orElseThrow();

        assertSame(shownView, sameView,
                "Navigating to the shown view should not re-instantiate it");

        ui.refreshCurrentRoute(false);

        assertNotSame(shownView, ui.getCurrentView(),
                "refreshCurrentRoute should re-instantiate the shown view");
    }

    @Test
    @Disabled("Check what is the new Router.navigate for JavaScriptUI")
    public void navigateWithParameters_delegateToRouter() {
        final String route = "params";
        Router router = mock(Router.class);
        UI ui = new MockUI(router);

        QueryParameters params = QueryParameters
                .simple(Collections.singletonMap("test", "indeed"));

        ArgumentCaptor<Location> location = ArgumentCaptor
                .forClass(Location.class);

        ui.navigate(route, params);

        verify(router).navigate(eq(ui), location.capture(),
                eq(NavigationTrigger.UI_NAVIGATE));

        Location value = location.getValue();
        assertEquals(route, value.getPath());
        assertEquals(params, value.getQueryParameters());
    }

    @Test
    public void navigateWithParameters_afterServerNavigation()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        Optional<FooBarParamNavigationTarget> newView = ui.navigate(
                FooBarParamNavigationTarget.class,
                new RouteParameters(new RouteParam("fooParam", "flu"),
                        new RouteParam("barParam", "beer")));

        assertEquals(FooBarParamNavigationTarget.class,
                newView.get().getClass());

        assertEquals("foo/flu/beer/bar",
                ui.getInternals().getActiveViewLocation().getPath());
        List<HasElement> chain = ui.getInternals()
                .getActiveRouterTargetsChain();
        assertEquals(2, chain.size());
        assertThat(chain.get(0), instanceOf(FooBarParamNavigationTarget.class));
        assertThat(chain.get(1),
                instanceOf(FooBarParamParentNavigationTarget.class));
    }

    @Test
    public void navigateWithQueryAndRouteParameters_afterServerNavigation()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        Optional<FooBarParamNavigationTarget> newView = ui.navigate(
                FooBarParamNavigationTarget.class,
                new RouteParameters(new RouteParam("fooParam", "flu"),
                        new RouteParam("barParam", "beer")),
                QueryParameters.of("bigBeer", "forMePlease"));

        assertEquals(FooBarParamNavigationTarget.class,
                newView.get().getClass());

        assertEquals("foo/flu/beer/bar?bigBeer=forMePlease", ui.getInternals()
                .getActiveViewLocation().getPathWithQueryParameters());
        List<HasElement> chain = ui.getInternals()
                .getActiveRouterTargetsChain();
        assertEquals(2, chain.size());
        assertThat(chain.get(0), instanceOf(FooBarParamNavigationTarget.class));
        assertThat(chain.get(1),
                instanceOf(FooBarParamParentNavigationTarget.class));
    }

    @Test
    public void localeSet_directionUpdated() {
        MockUI ui = new MockUI();

        ui.setDirection(Direction.RIGHT_TO_LEFT);

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        List<PendingJavaScriptInvocation> pendingJavaScriptInvocations = ui
                .dumpPendingJsInvocations();

        assertEquals(1, pendingJavaScriptInvocations.size());
        assertEquals("rtl", pendingJavaScriptInvocations.get(0).getInvocation()
                .getParameters().get(0));
    }

    @Test
    public void locationAfterClientNavigation()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);

        History history = ui.getPage().getHistory();

        history.getHistoryStateChangeHandler()
                .onHistoryStateChange(new HistoryStateChangeEvent(history, null,
                        new Location("foo/bar"), NavigationTrigger.HISTORY));

        assertEquals("foo/bar",
                ui.getInternals().getActiveViewLocation().getPath());
    }

    @Test
    public void noRouteMatches_404ViewAndCodeReturned()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();

        ArgumentCaptor<Integer> statusCodeCaptor = ArgumentCaptor
                .forClass(Integer.class);

        initUI(ui, "baz", statusCodeCaptor);

        assertEquals(1, ui.getChildren().count());
        Optional<Component> errorComponent = ui.getChildren().findFirst();
        assertThat(errorComponent.get(), instanceOf(RouteNotFoundError.class));
        assertEquals(Integer.valueOf(404), statusCodeCaptor.getValue());
    }

    @Test
    public void addComponent() {
        UI ui = new UI();
        Text text = new Text("foo");
        ui.add(text);
        ComponentTest.assertChildren(ui, text);
    }

    @Test
    public void addComponents() {
        UI ui = new UI();
        Text text = new Text("foo");
        Html html = new Html("<div>foobar</div>");
        ui.add(text, html);
        ComponentTest.assertChildren(ui, text, html);
    }

    @Test
    public void removeComponent() {
        UI ui = new UI();
        Text text = new Text("foo");
        ui.add(text);
        ui.remove(text);

        ComponentTest.assertChildren(ui);
    }

    @Test
    public void setLastHeartbeatTimestamp_heartbeatEventIsFired() {
        UI ui = new UI();
        initUI(ui, "", null);

        long heartbeatTimestamp = System.currentTimeMillis();
        List<HeartbeatEvent> events = new ArrayList<>();
        ui.addHeartbeatListener(events::add);

        ui.getInternals().setLastHeartbeatTimestamp(heartbeatTimestamp);

        assertEquals(1, events.size());
        assertEquals(ui, events.get(0).getSource());
        assertEquals(heartbeatTimestamp, events.get(0).getHeartbeatTime());
    }

    @Test
    public void setLastHeartbeatTimestamp_multipleHeartbeatListenerRegistered_eachHeartbeatListenerIsCalled() {
        UI ui = new UI();
        initUI(ui, "", null);

        List<HeartbeatEvent> events = new ArrayList<>();
        ui.addHeartbeatListener(events::add);
        ui.addHeartbeatListener(events::add);

        ui.getInternals().setLastHeartbeatTimestamp(System.currentTimeMillis());

        assertEquals(2, events.size());
    }

    @Test
    public void setLastHeartbeatTimestamp_heartbeatListenerRemoved_listenerNotRun() {
        UI ui = new UI();
        initUI(ui, "", null);

        AtomicReference<Registration> reference = new AtomicReference<>();
        AtomicInteger runCount = new AtomicInteger();

        Registration registration = ui.addHeartbeatListener(event -> {
            runCount.incrementAndGet();
            reference.get().remove(); // removes the listener on the first
                                      // invocation
        });
        reference.set(registration);

        ui.getInternals().setLastHeartbeatTimestamp(System.currentTimeMillis());
        assertEquals(1, runCount.get(), "Listener should have been run once");

        ui.getInternals().setLastHeartbeatTimestamp(System.currentTimeMillis());
        assertEquals(1, runCount.get(),
                "Listener should not have been run again since it was removed");
    }

    @Test
    public void setSession_attachEventIsFired()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        List<AttachEvent> events = new ArrayList<>();
        ui.addAttachListener(events::add);
        initUI(ui, "", null);

        assertEquals(1, events.size());
        assertEquals(ui, events.get(0).getSource());
    }

    @Test
    public void unsetSession_detachEventIsFired()
            throws InvalidRouteConfigurationException {
        UI ui = createTestUI();
        List<DetachEvent> events = new ArrayList<>();
        ui.addDetachListener(events::add);
        initUI(ui, "", null);

        ui.getSession().access(() -> ui.getInternals().setSession(null));

        // Unlock to run pending access tasks
        ui.getSession().unlock();

        assertEquals(1, events.size());
        assertEquals(ui, events.get(0).getSource());
    }

    @Test
    public void unsetSession_detachEventIsFiredForUIChildren()
            throws InvalidRouteConfigurationException {
        UI ui = createTestUI();
        List<DetachEvent> events = new ArrayList<>();
        initUI(ui, "", null);

        Component childComponent = new AttachableComponent();
        ui.add(childComponent);
        childComponent.addDetachListener(events::add);

        ui.getSession().access(() -> ui.getInternals().setSession(null));

        // Unlock to run pending access tasks
        ui.getSession().unlock();

        assertEquals(1, events.size());
        assertEquals(childComponent, events.get(0).getSource());
    }

    @Test
    public void unsetSession_detachEventIsFiredForElements() {
        UI ui = createTestUI();

        List<ElementDetachEvent> events = new ArrayList<>();

        ui.getElement().addDetachListener(events::add);
        initUI(ui, "", null);

        Component childComponent = new AttachableComponent();
        ui.add(childComponent);
        childComponent.getElement().addDetachListener(events::add);

        ui.getSession().access(() -> ui.getInternals().setSession(null));

        // Unlock to run pending access tasks
        ui.getSession().unlock();

        assertEquals(2, events.size());
        assertEquals(childComponent.getElement(), events.get(0).getSource());
        assertEquals(ui.getElement(), events.get(1).getSource());
    }

    @Test
    public void unsetSession_accessErrorHandlerStillWorks() throws IOException {
        UI ui = createTestUI();
        initUI(ui, "", null);

        ui.getSession().access(() -> ui.getInternals().setSession(null));
        ui.access(() -> {
            fail("We should never get here because the UI is detached");
        });

        // Unlock to run pending access tasks
        ui.getSession().unlock();

        String logOutput = ((MockLogger) ui.getLogger()).getLogs();
        String logOutputNoDebug = logOutput.replaceAll("^\\[Debug\\].*", "");

        assertFalse(logOutput.contains("NullPointerException"),
                "No NullPointerException should be logged but got: "
                        + logOutput);
        assertFalse(logOutputNoDebug.contains("UIDetachedException"),
                "No UIDetachedException should be logged but got: "
                        + logOutputNoDebug);
    }

    @Test
    public void access_currentUIFilledInErrorHandler() {
        UI ui = createTestUI();
        initUI(ui, "", null);
        final AtomicReference<UI> uiInErrorHandler = new AtomicReference<>();
        final AtomicBoolean errorHandlerCalled = new AtomicBoolean();
        ui.getSession().setErrorHandler((ErrorHandler) event -> {
            errorHandlerCalled.set(true);
            uiInErrorHandler.set(UI.getCurrent());
        });
        ui.access(() -> {
            throw new RuntimeException("Simulated");
        });

        // Unlock to run pending access tasks
        ui.getSession().unlock();

        assertTrue(errorHandlerCalled.get());
        assertEquals(ui, uiInErrorHandler.get());
    }

    @Test
    public void beforeClientResponse_regularOrder() {
        UI ui = createTestUI();
        Component rootComponent = new AttachableComponent();
        ui.add(rootComponent);

        List<Integer> results = new ArrayList<>();

        ui.beforeClientResponse(rootComponent, context -> results.add(0));
        ui.beforeClientResponse(rootComponent, context -> results.add(1));
        ui.beforeClientResponse(rootComponent, context -> results.add(2));

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();
        assertTrue(results.size() == 3,
                "There should be 3 results in the list");

        for (int i = 0; i < results.size(); i++) {
            assertEquals(i, results.get(i).intValue(),
                    "The result at index '" + i + "' should be " + i);
        }
    }

    @Test
    public void beforeClientResponse_withInnerRunnables() {
        UI ui = createTestUI();
        Component rootComponent = new AttachableComponent();
        ui.add(rootComponent);

        List<Integer> results = new ArrayList<>();

        ui.beforeClientResponse(rootComponent, context -> results.add(0));
        ui.beforeClientResponse(rootComponent, context -> {
            results.add(1);
            ui.beforeClientResponse(rootComponent, context2 -> results.add(3));
            ui.beforeClientResponse(rootComponent, context2 -> results.add(4));
        });
        ui.beforeClientResponse(rootComponent, context -> results.add(2));

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();
        assertTrue(results.size() == 5,
                "There should be 5 results in the list");

        for (int i = 0; i < results.size(); i++) {
            assertEquals(i, results.get(i).intValue(),
                    "The result at index '" + i + "' should be " + i);
        }
    }

    @Test
    public void beforeClientResponse_withUnattachedNodes() {
        UI ui = createTestUI();
        Component rootComponent = new AttachableComponent();
        ui.add(rootComponent);
        Component emptyComponent = new AttachableComponent();

        List<Integer> results = new ArrayList<>();

        ui.beforeClientResponse(emptyComponent, context -> results.add(0));
        ui.beforeClientResponse(rootComponent, context -> results.add(1));
        ui.beforeClientResponse(emptyComponent, context -> results.add(2));
        ui.beforeClientResponse(rootComponent, context -> results.add(3));

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();
        assertTrue(results.size() == 2,
                "There should be 2 results in the list");

        assertEquals(1, results.get(0).intValue(),
                "The result at index '0' should be " + 1);
        assertEquals(3, results.get(1).intValue(),
                "The result at index '1' should be " + 3);
    }

    @Test
    public void beforeClientResponse_withAttachedNodesDuringExecution() {
        UI ui = createTestUI();
        Component rootComponent = new AttachableComponent();
        ui.add(rootComponent);
        AttachableComponent emptyComponent1 = new AttachableComponent();
        AttachableComponent emptyComponent2 = new AttachableComponent();

        List<Integer> results = new ArrayList<>();

        ui.beforeClientResponse(emptyComponent1, context -> {
            results.add(0);
            ui.add(emptyComponent2);
        });
        ui.beforeClientResponse(rootComponent, context -> {
            results.add(1);
            ui.add(emptyComponent1);
        });
        ui.beforeClientResponse(emptyComponent2, context -> results.add(2));
        ui.beforeClientResponse(rootComponent, context -> results.add(3));

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();
        assertTrue(results.size() == 4,
                "There should be 4 results in the list");

        assertEquals(1, results.get(0).intValue(),
                "The result at index '0' should be 1");
        assertEquals(3, results.get(1).intValue(),
                "The result at index '1' should be 3");
        assertEquals(0, results.get(2).intValue(),
                "The result at index '2' should be 0");
        assertEquals(2, results.get(3).intValue(),
                "The result at index '3' should be 2");
    }

    @Test
    public void beforeClientResponse_withReattachedNodes() {
        UI ui = createTestUI();
        Component root = new AttachableComponent();
        ui.add(root);
        ui.getInternals().getStateTree().collectChanges(change -> {
        });
        AttachableComponent leaf = new AttachableComponent();
        ui.add(leaf);

        AtomicInteger callCounter = new AtomicInteger();

        ui.beforeClientResponse(root, context -> {
            assertTrue(context.isClientSideInitialized(),
                    "Root component should be marked as 'clientSideInitialized'");
            callCounter.incrementAndGet();

        });
        ui.beforeClientResponse(leaf, context -> {
            assertFalse(context.isClientSideInitialized(),
                    "Leaf component should NOT be marked as 'clientSideInitialized'");
            callCounter.incrementAndGet();
        });
        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        ui.remove(root);
        ui.add(root);
        ui.beforeClientResponse(root, context -> {
            assertTrue(context.isClientSideInitialized(),
                    "Reattached root component (in the same request) should be marked as 'clientSideInitialized'");
            callCounter.incrementAndGet();
        });
        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        ui.remove(root);
        ui.getInternals().getStateTree().collectChanges(change -> {
        });
        ui.add(root);
        ui.beforeClientResponse(root, context -> {
            assertFalse(context.isClientSideInitialized(),
                    "Reattached root component (in different requests) should NOT be marked as 'clientSideInitialized'");
            callCounter.incrementAndGet();
        });
        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        assertEquals(4, callCounter.get(), "There should be 4 invocations");
    }

    @Test
    public void beforeClientResponse_componentNotAttachedToUi_noException() {
        UI ui = createTestUI();
        Component component = new AttachableComponent();
        ui.beforeClientResponse(component, context -> {
        });
    }

    @Test()
    public void beforeClientResponse_componentBelongsToAnotherUI_throws() {
        UI firstUI = createTestUI();
        UI anotherUI = createTestUI();
        Component component = new AttachableComponent();
        anotherUI.add(component);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> firstUI.beforeClientResponse(component, context -> {
                }));

        assertEquals(
                "The given component doesn't belong to the UI the task to be executed on",
                exception.getMessage());
    }

    @ListenerPriority(5)
    private static class BeforeEnterListenerFirst
            implements BeforeEnterListener {
        @Override
        public void beforeEnter(BeforeEnterEvent event) {
        }
    }

    private static class BeforeEnterListenerSecond
            implements BeforeEnterListener {
        @Override
        public void beforeEnter(BeforeEnterEvent event) {
        }
    }

    @ListenerPriority(-5)
    private static class BeforeEnterListenerThird
            implements BeforeEnterListener {
        @Override
        public void beforeEnter(BeforeEnterEvent event) {
        }
    }

    @Test
    public void before_enter_listener_priority_should_dictate_sort_order()
            throws InvalidRouteConfigurationException {
        UI ui = createTestUI();
        initUI(ui, "", null);

        ui.addBeforeEnterListener(new BeforeEnterListenerThird());
        ui.addBeforeEnterListener(new BeforeEnterListenerThird());
        ui.addBeforeEnterListener(new BeforeEnterListenerFirst());
        ui.addBeforeEnterListener(new BeforeEnterListenerSecond());

        final List<BeforeEnterHandler> beforeEnterListeners = ui
                .getNavigationListeners(BeforeEnterHandler.class);

        assertEquals(4, beforeEnterListeners.size());

        assertTrue(beforeEnterListeners
                .get(0) instanceof BeforeEnterListenerFirst);
        assertTrue(beforeEnterListeners
                .get(1) instanceof BeforeEnterListenerSecond);
        assertTrue(beforeEnterListeners
                .get(2) instanceof BeforeEnterListenerThird);
        assertTrue(beforeEnterListeners
                .get(3) instanceof BeforeEnterListenerThird);
    }

    @ListenerPriority(5)
    private static class BeforeLeaveListenerFirst
            implements BeforeLeaveListener {
        @Override
        public void beforeLeave(BeforeLeaveEvent event) {
        }
    }

    private static class BeforeLeaveListenerSecond
            implements BeforeLeaveListener {
        @Override
        public void beforeLeave(BeforeLeaveEvent event) {
        }
    }

    @ListenerPriority(-5)
    private static class BeforeLeaveListenerThird
            implements BeforeLeaveListener {
        @Override
        public void beforeLeave(BeforeLeaveEvent event) {
        }
    }

    @Test
    public void before_Leave_listener_priority_should_dictate_sort_order()
            throws InvalidRouteConfigurationException {
        UI ui = createTestUI();
        initUI(ui, "", null);

        ui.addBeforeLeaveListener(new BeforeLeaveListenerFirst());
        ui.addBeforeLeaveListener(new BeforeLeaveListenerThird());
        ui.addBeforeLeaveListener(new BeforeLeaveListenerSecond());
        ui.addBeforeLeaveListener(new BeforeLeaveListenerThird());

        final List<BeforeLeaveHandler> beforeLeaveListeners = ui
                .getNavigationListeners(BeforeLeaveHandler.class);

        assertEquals(4, beforeLeaveListeners.size());

        assertTrue(beforeLeaveListeners
                .get(0) instanceof BeforeLeaveListenerFirst);
        assertTrue(beforeLeaveListeners
                .get(1) instanceof BeforeLeaveListenerSecond);
        assertTrue(beforeLeaveListeners
                .get(2) instanceof BeforeLeaveListenerThird);
        assertTrue(beforeLeaveListeners
                .get(3) instanceof BeforeLeaveListenerThird);
    }

    @ListenerPriority(5)
    private static class AfterNavigationListenerFirst
            implements AfterNavigationListener {
        @Override
        public void afterNavigation(AfterNavigationEvent event) {
        }
    }

    private static class AfterNavigationListenerSecond
            implements AfterNavigationListener {
        @Override
        public void afterNavigation(AfterNavigationEvent event) {
        }
    }

    @ListenerPriority(-5)
    private static class AfterNavigationListenerThird
            implements AfterNavigationListener {
        @Override
        public void afterNavigation(AfterNavigationEvent event) {
        }
    }

    @Test
    public void after_navigation_listener_priority_should_dictate_sort_order()
            throws InvalidRouteConfigurationException {
        UI ui = createTestUI();
        initUI(ui, "", null);

        ui.addAfterNavigationListener(new AfterNavigationListenerThird());
        ui.addAfterNavigationListener(new AfterNavigationListenerThird());
        ui.addAfterNavigationListener(new AfterNavigationListenerFirst());
        ui.addAfterNavigationListener(new AfterNavigationListenerSecond());

        final List<AfterNavigationHandler> AfterNavigationListeners = ui
                .getNavigationListeners(AfterNavigationHandler.class);

        assertEquals(4, AfterNavigationListeners.size());

        assertTrue(AfterNavigationListeners
                .get(0) instanceof AfterNavigationListenerFirst);
        assertTrue(AfterNavigationListeners
                .get(1) instanceof AfterNavigationListenerSecond);
        assertTrue(AfterNavigationListeners
                .get(2) instanceof AfterNavigationListenerThird);
        assertTrue(AfterNavigationListeners
                .get(3) instanceof AfterNavigationListenerThird);
    }

    @Test
    public void accessLaterRunnable_nullHandler_exception() {
        UI ui = createAccessableTestUI();

        assertThrows(NullPointerException.class,
                () -> ui.accessLater((SerializableRunnable) null, () -> {
                }));
    }

    @Test
    public void accessLaterRunnable_attachedUnlockedUi_runnableIsRun() {
        AtomicInteger runCount = new AtomicInteger();

        UI ui = createAccessableTestUI();
        CurrentInstance.clearAll();

        SerializableRunnable wrapped = ui.accessLater(() -> {
            assertSame(ui, UI.getCurrent(), "Current UI should be defined");
            runCount.incrementAndGet();
        }, null);

        assertNull(UI.getCurrent(),
                "Should not have a current UI outside the caller");
        assertEquals(0, runCount.get(), "Task should not yet have run");

        wrapped.run();

        assertNull(UI.getCurrent(),
                "Should not have a current UI outside the caller");
        assertEquals(1, runCount.get(), "Task should have run once");
    }

    @Test
    public void accessLaterRunnable_detachedUiNoHandler_throws() {
        UI ui = createTestUI();

        SerializableRunnable wrapped = ui
                .accessLater(() -> fail("Action should never run"), null);
        assertThrows(UIDetachedException.class, () -> wrapped.run());
    }

    @Test
    public void navigate_navigationNotSupported_throws() {
        UI ui = new UI() {
            @Override
            public boolean isNavigationSupported() {
                return false;
            }
        };
        RouteParameters parameters = RouteParameters.empty();

        NullPointerException exception = assertThrows(
                NullPointerException.class,
                () -> ui.navigate(FooBarNavigationTarget.class, parameters));
        assertEquals("Navigation is not supported by this UI",
                exception.getMessage());
    }

    @Test
    public void accessLaterRunnable_detachedUi_detachHandlerCalled() {
        AtomicInteger runCount = new AtomicInteger();

        UI ui = createTestUI();

        SerializableRunnable wrapped = ui.accessLater(
                () -> fail("Action should never run"),
                runCount::incrementAndGet);

        assertEquals(0, runCount.get(), "Handler should not yet have run");

        wrapped.run();

        assertEquals(1, runCount.get(), "Handler should have run once");
    }

    @Test
    public void getCurrentOrThrow_withCurrentUI_returnsUI() {
        UI ui = createTestUI();
        UI.setCurrent(ui);

        UI result = UI.getCurrentOrThrow();

        assertSame(ui, result,
                "getCurrentOrThrow should return the current UI");
    }

    @Test
    public void getCurrentOrThrow_withoutCurrentUI_throws() {
        CurrentInstance.clearAll();
        assertThrows(IllegalStateException.class, () -> UI.getCurrentOrThrow());
    }

    @Test
    public void getCurrentOrThrow_withoutCurrentUI_throwsWithHelpfulMessage() {
        CurrentInstance.clearAll();
        try {
            UI.getCurrentOrThrow();
            fail("Should have thrown IllegalStateException");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("UI context"),
                    "Exception message should mention UI context");
            assertTrue(e.getMessage().contains("UI.access()"),
                    "Exception message should mention UI.access()");
        }
    }

    @Test
    public void getSessionOrThrow_withSession_returnsSession_withoutSession_throws() {
        MockUI ui = createAccessableTestUI();
        assertSame(ui.getSession(), ui.getSessionOrThrow());

        IllegalStateException exception = assertThrows(
                IllegalStateException.class, new UI()::getSessionOrThrow);
        assertTrue(exception.getMessage()
                .startsWith("UI is not attached to a VaadinSession"));
    }

    @Test
    public void csrfToken_differentUIs_shouldBeUnique() {
        String token1 = new UI().getCsrfToken();
        String token2 = new UI().getCsrfToken();

        assertNotEquals(token1, token2,
                "Each UI should have a unique CSRF token");
    }

    @Test
    public void csrfToken_sameUI_shouldBeSame() {
        UI ui = new UI();
        String token1 = ui.getCsrfToken();
        String token2 = ui.getCsrfToken();

        assertEquals(token1, token2,
                "getCsrfToken() should always return the same value for the same UI");
    }

    @Test
    public void accessLaterConsumer_nullHandler_exception() {
        UI ui = createAccessableTestUI();

        assertThrows(NullPointerException.class, () -> ui
                .accessLater((SerializableConsumer<Object>) null, () -> {
                }));
    }

    @Test
    public void accessLaterConsumer_attachedUnlockedUi_runnableIsRun() {
        AtomicInteger sum = new AtomicInteger();

        UI ui = createAccessableTestUI();
        CurrentInstance.clearAll();

        SerializableConsumer<Integer> wrapped = ui.accessLater(value -> {
            assertSame(ui, UI.getCurrent(), "Current UI should be defined");
            sum.addAndGet(value.intValue());
        }, null);

        assertNull(UI.getCurrent(),
                "Should not have a current UI outside the caller");
        assertEquals(0, sum.get(), "Task should not yet have run");

        wrapped.accept(Integer.valueOf(5));

        assertNull(UI.getCurrent(),
                "Should not have a current UI outside the caller");
        assertEquals(5, sum.get(), "Task should have run once");
    }

    @Test
    public void accessLaterConsumer_detachedUiNoHandler_throws() {
        UI ui = createTestUI();

        SerializableConsumer<Object> wrapped = ui
                .accessLater(value -> fail("Action should never run"), null);
        assertThrows(UIDetachedException.class, () -> wrapped.accept(null));
    }

    @Test
    public void accessLaterConsumer_detachedUi_detachHandlerCalled() {
        AtomicInteger runCount = new AtomicInteger();

        UI ui = createTestUI();

        SerializableConsumer<Object> wrapped = ui.accessLater(
                value -> fail("Action should never run"),
                runCount::incrementAndGet);

        assertEquals(0, runCount.get(), "Handler should not yet have run");

        wrapped.accept(null);

        assertEquals(1, runCount.get(), "Handler should have run once");
    }

    @Test
    public void navigate_useParameterizedTarget_noOptionalAnnotation_navigationSucceded() {
        AtomicReference<String> loc = new AtomicReference<>();
        UI ui = new UI() {
            @Override
            public void navigate(String location) {
                loc.set(location);
            }
        };
        initUI(ui, "", null);

        ui.navigate(Parameterized.class, "baz");
        assertEquals("foo-bar/baz", loc.get());
    }

    @Test
    public void navigate_throws_illegal_argument_exception() {
        UI ui = new UI();
        initUI(ui, "", null);

        try {
            ui.navigate(Parameterized.class);
            fail("IllegalArgumentException expected.");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().endsWith("requires a parameter."));
        }

        try {
            ui.navigate(Parameterized.class, (String) null);
            fail("IllegalArgumentException expected.");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().endsWith("requires a parameter."));
        }

        try {
            ui.navigate(Parameterized.class, RouteParameters.empty());
            fail("IllegalArgumentException expected.");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().endsWith("requires a parameter."));
        }

        try {
            ui.navigate(Parameterized.class,
                    new RouteParameters("some", "value"));
            fail("IllegalArgumentException expected.");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().endsWith("requires a parameter."));
        }
    }

    @Test
    public void navigate_throws_null_pointer_exception() {
        UI ui = new UI();
        initUI(ui, "", null);

        try {
            ui.navigate((String) null);
            fail("NullPointerException expected.");
        } catch (NullPointerException e) {
            assertEquals("Location must not be null", e.getMessage());
        }

        try {
            ui.navigate((String) null, QueryParameters.empty());
            fail("NullPointerException expected.");
        } catch (NullPointerException e) {
            assertEquals("Location must not be null", e.getMessage());
        }

        try {
            ui.navigate("foo-bar", null);
            fail("NullPointerException expected.");
        } catch (NullPointerException e) {
            assertEquals("Query parameters must not be null", e.getMessage());
        }
    }

    @Test
    public void navigate_throws_not_found_exception() {
        UI ui = new UI();
        initUI(ui, "", null);

        try {
            ui.navigate(FooBarParamNavigationTarget.class);
            fail("NotFoundException expected.");
        } catch (NotFoundException e) {
        }

        try {
            ui.navigate(ParameterizedNotRoute.class, 1);
            fail("NotFoundException expected.");
        } catch (NotFoundException e) {
        }

        try {
            ui.navigate(FooBarParamNavigationTarget.class,
                    new RouteParameters("fooParam", "123"));
            fail("NotFoundException expected.");
        } catch (NotFoundException e) {
        }
    }

    @Test
    public void modalComponent_addedAndRemoved_hasModalReturnsCorrectValue() {
        final TestFixture fixture = new TestFixture();
        assertTrue(fixture.ui.hasModalComponent(),
                "Fixture should have set a modal component");

        fixture.ui.setChildComponentModal(fixture.modalComponent, false);

        assertFalse(fixture.ui.hasModalComponent(),
                "Setting modal to false should have removed all modality");
    }

    @Test
    public void modalVisualComponent_addedAndRemoved_hasModalReturnsCorrectValue() {
        final TestFixture fixture = new TestFixture();
        assertTrue(fixture.ui.hasModalComponent(),
                "Fixture should have set a modal component");
        fixture.collectUiChanges();
        verifyInert(fixture.routingComponent, true);

        fixture.ui.setChildComponentModal(fixture.modalComponent,
                ModalityMode.VISUAL);

        assertFalse(fixture.ui.hasModalComponent(),
                "Setting modal to VISUAL should have removed all server side modality");
        assertTrue(fixture.ui.getInternals().hasModalityComponent(),
                "VISUAL component should still be tracked as a component with modality");
        assertEquals(List.of(fixture.modalComponent),
                fixture.ui.getInternals().getModalityComponents(),
                "VISUAL component should be reported as a component with modality");
        fixture.collectUiChanges();
        verifyInert(fixture.routingComponent, false);

        // re-applying the same modality should not track the component twice
        fixture.ui.setChildComponentModal(fixture.modalComponent,
                ModalityMode.VISUAL);

        assertEquals(List.of(fixture.modalComponent),
                fixture.ui.getInternals().getModalityComponents(),
                "VISUAL component should be reported only once");

        fixture.ui.setChildComponentModal(fixture.modalComponent, false);

        assertFalse(fixture.ui.getInternals().hasModalityComponent(),
                "Setting modal to false should remove VISUAL modality");
    }

    @Test
    public void modalityComponents_modalAndVisual_reportedMostRecentFirst() {
        final TestFixture fixture = new TestFixture();
        Component visualComponent = new AttachableComponent();
        fixture.ui.add(visualComponent);
        fixture.ui.setChildComponentModal(visualComponent, ModalityMode.VISUAL);

        assertEquals(List.of(visualComponent, fixture.modalComponent),
                fixture.ui.getInternals().getModalityComponents(),
                "Components with modality should be reported most recently set first");
        fixture.collectUiChanges();
        assertEquals(fixture.modalComponent,
                fixture.ui.getInternals().getActiveModalComponent(),
                "STRICT component below a VISUAL one should stay the active modal component");
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.setChildComponentModal(visualComponent, ModalityMode.STRICT);

        assertEquals(List.of(visualComponent, fixture.modalComponent),
                fixture.ui.getInternals().getModalityComponents(),
                "Switching from VISUAL to STRICT should not report the component twice");
        assertEquals(visualComponent,
                fixture.ui.getInternals().getActiveModalComponent(),
                "Component should have become the active modal component");
        fixture.collectUiChanges();
        verifyInert(fixture.modalComponent, true);
        verifyInert(visualComponent, false);

        fixture.ui.setChildComponentModal(visualComponent,
                ModalityMode.MODELESS);

        assertEquals(List.of(fixture.modalComponent),
                fixture.ui.getInternals().getModalityComponents(),
                "Setting MODELESS should have removed the component from the modality components");
    }

    @Test
    public void modalVisualComponent_removedFromUI_notReportedAsModalityComponent() {
        final TestFixture fixture = new TestFixture();
        fixture.ui.setChildComponentModal(fixture.modalComponent,
                ModalityMode.VISUAL);

        fixture.modalComponent.removeFromParent();

        assertFalse(fixture.ui.getInternals().hasModalityComponent(),
                "Detached component should not be tracked as a component with modality");
        assertTrue(fixture.ui.getInternals().getModalityComponents().isEmpty(),
                "Detached component should not be reported as a component with modality");

        // Re-attaching and setting modality again tracks the component anew,
        // also when switching the mode before detaching
        fixture.ui.add(fixture.modalComponent);
        fixture.ui.setChildComponentModal(fixture.modalComponent,
                ModalityMode.VISUAL);
        fixture.ui.setChildComponentModal(fixture.modalComponent,
                ModalityMode.STRICT);
        assertTrue(fixture.ui.getInternals().hasModalityComponent(),
                "Re-attached component should be tracked as a component with modality");

        fixture.modalComponent.removeFromParent();
        fixture.collectUiChanges();
        assertFalse(fixture.ui.getInternals().hasModalityComponent(),
                "Component detached again should not be tracked as a component with modality");
        verifyInert(fixture.routingComponent, false);
    }

    @Test
    public void setChildComponentModal_directUIChild_overlayUntilDetached() {
        UI ui = createTestUI();
        initUI(ui, "", null);
        Component overlay = new AttachableComponent();
        Component nested = new AttachableComponent();
        ui.add(overlay);
        overlay.getElement().appendChild(nested.getElement());

        ui.setChildComponentModal(nested, ModalityMode.MODELESS);
        assertFalse(ui.getInternals().hasOverlayComponent(),
                "A component that is not a direct UI child is not an overlay");

        ui.setChildComponentModal(overlay, ModalityMode.MODELESS);
        assertTrue(ui.getInternals().hasOverlayComponent());
        assertFalse(ui.hasModalComponent());

        ui.remove(overlay);
        assertFalse(ui.getInternals().hasOverlayComponent(),
                "Detaching should end the overlay registration");
    }

    @Test
    public void modalComponentPresent_getActiveModalComponent_returnsExpectedComponent() {
        final TestFixture fixture = new TestFixture();
        assertEquals(fixture.modalComponent,
                fixture.ui.getInternals().getActiveModalComponent(),
                "modalComponent should be modal");

        fixture.ui.setChildComponentModal(fixture.routingComponent, true);

        assertEquals(fixture.routingComponent,
                fixture.ui.getInternals().getActiveModalComponent(),
                "routingComponent should override modalComponent as active modal component");

        fixture.ui.setChildComponentModal(fixture.routingComponent, false);

        assertEquals(fixture.modalComponent,
                fixture.ui.getInternals().getActiveModalComponent(),
                "modalComponent should return to active modal component when routingComponent made non modal");

    }

    @Test
    public void addToModalComponent_newComponentAdded_isAddedCorrectlyAsChild() {
        final TestFixture fixture = new TestFixture();
        Component test = new AttachableComponent();
        fixture.ui.addToModalComponent(test);

        final Optional<Component> testComponentParent = test.getParent();
        assertTrue(testComponentParent.isPresent(),
                "test component was not attached");
        assertEquals(fixture.ui.getInternals().getActiveModalComponent(),
                testComponentParent.get(),
                "test component should have been attached to modalComponent");
    }

    @Test
    public void addToModalComponent_hasComponentsModal_addedToModal() {
        final TestFixture fixture = new TestFixture();
        ContainerComponent modal = new ContainerComponent();
        fixture.ui.addModal(modal);
        Component test = new AttachableComponent();
        fixture.ui.addToModalComponent(test);

        assertEquals(Optional.of(modal), test.getParent(),
                "test component should have been added to the modal container");
    }

    @Test
    public void addToModalComponent_onlyVisualModalityComponent_addedToVisualComponent() {
        final TestFixture fixture = new TestFixture();
        fixture.ui.setChildComponentModal(fixture.modalComponent,
                ModalityMode.VISUAL);
        Component test = new AttachableComponent();
        fixture.ui.addToModalComponent(test);

        assertEquals(Optional.of(fixture.modalComponent), test.getParent(),
                "test component should have been added to the VISUAL component");
    }

    @Test
    public void addToModalComponent_strictAndVisualModalityInterleaved_addedToMostRecentlySet() {
        final TestFixture fixture = new TestFixture();
        Component visualComponent = new AttachableComponent();
        fixture.ui.addToModalComponent(visualComponent);
        fixture.ui.setChildComponentModal(visualComponent, ModalityMode.VISUAL);

        Component overlay = new AttachableComponent();
        fixture.ui.addToModalComponent(overlay);

        assertEquals(Optional.of(visualComponent), overlay.getParent(),
                "Component should have been added to the VISUAL component opened on top of the STRICT one");

        Component strictComponent = new AttachableComponent();
        fixture.ui.addToModalComponent(strictComponent);
        fixture.ui.setChildComponentModal(strictComponent, ModalityMode.STRICT);
        Component strictOverlay = new AttachableComponent();
        fixture.ui.addToModalComponent(strictOverlay);
        fixture.collectUiChanges();

        assertEquals(Optional.of(visualComponent), strictComponent.getParent(),
                "STRICT component should have been added to the VISUAL component");
        assertEquals(Optional.of(strictComponent), strictOverlay.getParent(),
                "Component should have been added to the STRICT component opened on top of the VISUAL one");
        verifyInert(strictOverlay, false);

        strictComponent.removeFromParent();
        Component nextOverlay = new AttachableComponent();
        fixture.ui.addToModalComponent(nextOverlay);

        assertEquals(Optional.of(visualComponent), nextOverlay.getParent(),
                "Component should have been added to the VISUAL component once the STRICT one is removed");

        visualComponent.removeFromParent();
        Component strictModalOverlay = new AttachableComponent();
        fixture.ui.addToModalComponent(strictModalOverlay);
        fixture.collectUiChanges();

        assertEquals(Optional.of(fixture.modalComponent),
                strictModalOverlay.getParent(),
                "Component should have been added to the STRICT component once the VISUAL one on top of it is removed");
        verifyInert(strictModalOverlay, false);

        fixture.modalComponent.removeFromParent();
        Component uiOverlay = new AttachableComponent();
        fixture.ui.addToModalComponent(uiOverlay);

        assertEquals(Optional.of(fixture.ui), uiOverlay.getParent(),
                "Component should have been added to the UI once no component with modality is left");
    }

    @Test
    public void routingComponentVisible_modalComponentAdded_routingComponentInert() {
        final TestFixture fixture = new TestFixture();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);

        fixture.collectUiChanges(); // the modal add will be visible

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.remove(fixture.modalComponent);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.addModal(fixture.modalComponent);
        fixture.collectUiChanges(); // the modal add will be visible

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void pollListener_uiInertDueToModalComponent_listenerStillInvoked() {
        final TestFixture fixture = new TestFixture();
        fixture.collectUiChanges(); // the modal add makes the UI inert
        verifyInert(fixture.ui, true);

        AtomicInteger count = new AtomicInteger();
        fixture.ui.addPollListener(event -> count.incrementAndGet());

        firePollEvent(fixture.ui);

        assertEquals(1, count.get(),
                "Poll listener should be invoked even while the UI is inert "
                        + "because of an open modal component");
    }

    private void firePollEvent(UI ui) {
        DomEvent pollEvent = new DomEvent(ui.getElement(),
                PollEvent.DOM_EVENT_NAME, JacksonUtils.createObjectNode());
        ui.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(pollEvent);
    }

    @Test
    public void routingComponentAndModalComponentVisible_modalComponentAdded_anotherModalComponentInert() {
        final TestFixture fixture = new TestFixture();
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        final AttachableComponent secondModal = new AttachableComponent();
        fixture.ui.addModal(secondModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, true);
        verifyInert(secondModal, false);

        fixture.ui.remove(secondModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void modalComponentPresent_modalityChanged_routingComponentNotInert() {
        final TestFixture fixture = new TestFixture();
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.setChildComponentModal(fixture.modalComponent, false);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.setChildComponentModal(fixture.modalComponent, true);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void modalComponentsPresent_newComponentAdded_isInert() {
        final TestFixture fixture = new TestFixture();
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        final AttachableComponent component = new AttachableComponent();
        fixture.ui.add(component);

        // inert state inherited from UI immediately
        verifyInert(component, true);

        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
        verifyInert(component, true);
    }

    @Test
    public void modalComponent_addedAndRemovedBeforeResponse_noInertChanged() {
        final TestFixture fixture = new TestFixture();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.remove(fixture.modalComponent);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void modalComponentsPresent_componentMoved_notModal() {
        final TestFixture fixture = new TestFixture();
        fixture.collectUiChanges();

        fixture.ui.add(fixture.modalComponent);

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        fixture.collectUiChanges();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void modalComponentPresent_sameModalAddedAgain_modeless() {
        final TestFixture fixture = new TestFixture();
        fixture.collectUiChanges();

        fixture.ui.add(fixture.modalComponent);

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        fixture.collectUiChanges();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void modalComponentPresent_toggleTopModalAgain_noChanges() {
        final TestFixture fixture = new TestFixture();
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.setChildComponentModal(fixture.modalComponent, true);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void modelessComponentPresent_toggleModelessAgain_noChanges() {
        final TestFixture fixture = new TestFixture();
        fixture.ui.setChildComponentModal(fixture.modalComponent, false);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);

        fixture.ui.setChildComponentModal(fixture.modalComponent, true);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void twoModalComponents_lowerComponentModelssAndTopMostRemoved_routingComponentNotInert() {
        final TestFixture fixture = new TestFixture();
        final AttachableComponent secondModal = new AttachableComponent();
        fixture.ui.addModal(secondModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, true);
        verifyInert(secondModal, false);

        // (not a typical use case but tested anyway)
        // the change of modality has no effect due to another modal component
        // on top
        fixture.ui.setChildComponentModal(fixture.modalComponent, false);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, true);
        verifyInert(secondModal, false);

        fixture.ui.remove(secondModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, false);
        verifyInert(fixture.routingComponent, false);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void twoModalComponents_topComponentMoved_modalComponentSwitches() {
        final TestFixture fixture = new TestFixture();
        final AttachableComponent secondModal = new AttachableComponent();
        fixture.ui.addModal(secondModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, true);
        verifyInert(secondModal, false);

        fixture.ui.add(secondModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
        verifyInert(secondModal, true);
    }

    @Test
    public void twoModalComponents_topComponentVisual_lowerComponentActive() {
        final TestFixture fixture = new TestFixture();
        final AttachableComponent secondModal = new AttachableComponent();
        fixture.ui.addModal(secondModal);
        fixture.collectUiChanges();

        fixture.ui.setChildComponentModal(secondModal, ModalityMode.VISUAL);
        fixture.collectUiChanges();

        assertEquals(fixture.modalComponent,
                fixture.ui.getInternals().getActiveModalComponent());
        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
        verifyInert(secondModal, true);

        fixture.ui.remove(secondModal);
        fixture.collectUiChanges();

        assertEquals(List.of(fixture.modalComponent),
                fixture.ui.getInternals().getModalityComponents());
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
    }

    @Test
    public void twoModalComponents_lowerComponentModalAgain_topComponentInert() {
        final TestFixture fixture = new TestFixture();
        final AttachableComponent secondModal = new AttachableComponent();
        fixture.ui.addModal(secondModal);
        fixture.collectUiChanges();

        fixture.ui.setChildComponentModal(fixture.modalComponent, true);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, false);
        verifyInert(secondModal, true);

        fixture.ui.remove(fixture.modalComponent);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(secondModal, false);
    }

    @Test
    public void threeModalComponents_topComponentRemoved_onlyTopMostNotInert() {
        final TestFixture fixture = new TestFixture();
        final AttachableComponent secondModal = new AttachableComponent();
        final AttachableComponent thirdModal = new AttachableComponent();
        fixture.ui.addModal(secondModal);
        fixture.ui.addModal(thirdModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, true);
        verifyInert(secondModal, true);
        verifyInert(thirdModal, false);

        fixture.ui.remove(thirdModal);
        fixture.collectUiChanges();

        verifyInert(fixture.ui, true);
        verifyInert(fixture.routingComponent, true);
        verifyInert(fixture.modalComponent, true);
        verifyInert(secondModal, false);
    }

    @Test
    public void getCurrentView_routingInitialized_getsCurrentRouteComponent()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        initUI(ui, "", null);
        Component currentRoute = ui.getCurrentView();
        assertThat(currentRoute, instanceOf(RootNavigationTarget.class));

        ui.navigate("foo/bar");
        currentRoute = ui.getCurrentView();
        assertThat(currentRoute, instanceOf(FooBarNavigationTarget.class));
    }

    @Test
    public void getCurrentView_routingNotInitialized_throws()
            throws InvalidRouteConfigurationException {
        UI ui = new UI();
        assertThrows(IllegalStateException.class, ui::getCurrentView);
    }

    private void verifyInert(Component component, boolean inert) {
        assertEquals(inert, component.getElement().getNode().isInert(),
                "Invalid inert state");
    }

    private static class TestFixture {
        public final UI ui;
        public final Component routingComponent;
        public final Component modalComponent;

        public TestFixture() {
            ui = createTestUI();
            initUI(ui, "", null);
            routingComponent = ui.getChildren().findFirst().get();

            modalComponent = new AttachableComponent();
            ui.addModal(modalComponent);
        }

        public void collectUiChanges() {
            ui.getInternals().getStateTree().collectChanges(nodeChange -> {
            });
        }
    }

    @Test
    public void enableViewTransition_featureFlagDisabled_throws() {
        MockVaadinSession session = new MockVaadinSession(
                new MockVaadinServletService());
        session.lock();
        MockUI ui = new MockUI(session);

        DisabledFeatureException exception = assertThrows(
                DisabledFeatureException.class, ui::enableViewTransition);
        assertTrue(
                exception.getMessage().contains(
                        "com.vaadin.experimental.viewTransitions=true"),
                "The exception should tell how to enable the feature, but was: "
                        + exception.getMessage());
        assertFalse(ui.getInternals().isViewTransitionRequested());
    }

    @Test
    public void enableViewTransition_detachedUI_throws() {
        UI ui = new UI();

        assertThrows(IllegalStateException.class, ui::enableViewTransition);
        assertFalse(ui.getInternals().isViewTransitionRequested());
    }

    @Test
    public void enableViewTransition_sessionNotLocked_throws() {
        MockVaadinServletService service = new MockVaadinServletService();
        FeatureFlags.get(service.getContext()).getFeatures().stream()
                .filter(CoreFeatureFlagProvider.VIEW_TRANSITIONS::equals)
                .forEach(feature -> feature.setEnabled(true));
        MockVaadinSession session = new MockVaadinSession(service);
        session.lock();
        MockUI ui = new MockUI(session);
        session.unlock();

        assertThrows(AssertionError.class, ui::enableViewTransition);
        assertFalse(ui.getInternals().isViewTransitionRequested());
    }

    @Test
    public void enableViewTransition_featureFlagEnabled_transitionRequested() {
        MockVaadinServletService service = new MockVaadinServletService();
        FeatureFlags.get(service.getContext()).getFeatures().stream()
                .filter(CoreFeatureFlagProvider.VIEW_TRANSITIONS::equals)
                .forEach(feature -> feature.setEnabled(true));
        MockVaadinSession session = new MockVaadinSession(service);
        session.lock();
        MockUI ui = new MockUI(session);

        ui.enableViewTransition();

        assertTrue(ui.getInternals().isViewTransitionRequested());
    }
}
