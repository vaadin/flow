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
package com.vaadin.flow.router.internal;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.description.modifier.SyntheticState;
import net.bytebuddy.description.modifier.Visibility;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.BaseJsonNode;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.Text;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.ExtendedClientDetails;
import com.vaadin.flow.component.page.History;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.i18n.LocaleChangeEvent;
import com.vaadin.flow.i18n.LocaleChangeObserver;
import com.vaadin.flow.internal.ReflectTools;
import com.vaadin.flow.internal.UsageStatistics;
import com.vaadin.flow.internal.menu.MenuRegistry;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Layout;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.NavigationEvent;
import com.vaadin.flow.router.NavigationState;
import com.vaadin.flow.router.NavigationStateBuilder;
import com.vaadin.flow.router.NavigationTrigger;
import com.vaadin.flow.router.ParentLayout;
import com.vaadin.flow.router.PreserveOnRefresh;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteAlias;
import com.vaadin.flow.router.RouteConfiguration;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.Router;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.router.TestRouteRegistry;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.MockInstantiator;
import com.vaadin.flow.server.MockVaadinContext;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.MockVaadinSession;
import com.vaadin.flow.server.RouteRegistry;
import com.vaadin.flow.server.WrappedSession;
import com.vaadin.flow.server.menu.AvailableViewInfo;
import com.vaadin.flow.server.startup.ApplicationRouteRegistry;
import com.vaadin.tests.util.AlwaysLockedVaadinSession;
import com.vaadin.tests.util.MockDeploymentConfiguration;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Isolated
class NavigationStateRendererTest {

    @Route(value = "preserved")
    @PreserveOnRefresh
    private static class PreservedView extends Text {
        PreservedView() {
            super("");
        }
    }

    @Route(value = "preserved")
    @PreserveOnRefresh
    private static class PreservedEventView extends Text
            implements BeforeEnterObserver, AfterNavigationObserver {
        static boolean refreshBeforeEnter;
        static boolean refreshAfterNavigation;

        PreservedEventView() {
            super("");
        }

        @Override
        public void beforeEnter(BeforeEnterEvent event) {
            refreshBeforeEnter = event.isRefreshEvent();
        }

        @Override
        public void afterNavigation(AfterNavigationEvent event) {
            refreshAfterNavigation = event.isRefreshEvent();

        }
    }

    @Route(value = "preserved-redirect")
    @PreserveOnRefresh
    private static class PreservedRedirectingView extends Text
            implements BeforeEnterObserver {
        static boolean reroute;

        PreservedRedirectingView() {
            super("");
        }

        @Override
        public void beforeEnter(BeforeEnterEvent event) {
            if (reroute) {
                event.rerouteTo(PreservedEventView.class);
            } else {
                event.forwardTo(PreservedEventView.class);
            }
        }
    }

    @Route(value = "preserved")
    @PreserveOnRefresh
    private static class PreservedLocaleView extends Text
            implements LocaleChangeObserver {
        private Locale lastLocale;

        PreservedLocaleView() {
            super("");
        }

        @Override
        public void localeChange(LocaleChangeEvent event) {
            lastLocale = event.getLocale();
        }
    }

    @Route(value = "regular")
    public static class RegularView extends Text {
        public RegularView() {
            super("");
        }
    }

    @Route(value = "preservedLayout")
    @Tag("div")
    private static class PreservedLayout extends Component
            implements RouterLayout {
        PreservedLayout() {
            addAttachListener(e -> layoutAttachCount.getAndIncrement());
            layoutUUID = UUID.randomUUID().toString();
        }
    }

    @PreserveOnRefresh
    @Route(value = "preservedNested", layout = PreservedLayout.class)
    private static class PreservedNestedView extends Text {
        PreservedNestedView() {
            super("");
            addAttachListener(e -> viewAttachCount.getAndIncrement());
            viewUUID = UUID.randomUUID().toString();
        }
    }

    @Route(value = "proxyable")
    public static class ProxyableView extends Text {
        public ProxyableView() {
            super("");
        }
    }

    private Router router;

    @BeforeEach
    void init() {
        RouteRegistry registry = ApplicationRouteRegistry
                .getInstance(new MockVaadinContext());
        router = new Router(registry);

        RouteParentLayout.creationCount.set(0);
        ConditionalForwardView.shouldForward = false;
        ConditionalRerouteView.shouldReroute = false;
    }

    @Test
    void getRouterLayoutForSingle() {
        NavigationStateRenderer childRenderer = new NavigationStateRenderer(
                navigationStateFromTarget(RouteParentLayout.class));

        List<Class<? extends RouterLayout>> routerLayoutTypes = childRenderer
                .getRouterLayoutTypes(RouteParentLayout.class, router);

        assertEquals(0, routerLayoutTypes.size(),
                "Found layout even though RouteParentLayout doesn't have any parents.");
    }

    @Test
    void getRouterLayoutForSingleParent() {
        NavigationStateRenderer childRenderer = new NavigationStateRenderer(
                navigationStateFromTarget(SingleView.class));
        RouteConfiguration.forRegistry(router.getRegistry())
                .setAnnotatedRoute(SingleView.class);

        List<Class<? extends RouterLayout>> routerLayoutTypes = childRenderer
                .getRouterLayoutTypes(SingleView.class, router);

        assertEquals(1, routerLayoutTypes.size(),
                "Not all expected layouts were found");
        assertEquals(RouteParentLayout.class, routerLayoutTypes.get(0),
                "Wrong class found");
    }

    @Test
    void getRouterLayoutForMulipleLayers() {
        NavigationStateRenderer childRenderer = new NavigationStateRenderer(
                navigationStateFromTarget(ChildConfiguration.class));
        RouteConfiguration.forRegistry(router.getRegistry())
                .setAnnotatedRoute(ChildConfiguration.class);

        List<Class<? extends RouterLayout>> routerLayoutTypes = childRenderer
                .getRouterLayoutTypes(ChildConfiguration.class, router);

        assertEquals(2, routerLayoutTypes.size(),
                "Not all expected layouts were found");
        assertEquals(MiddleLayout.class, routerLayoutTypes.get(0),
                "Wrong class found as first in array");
        assertEquals(RouteParentLayout.class, routerLayoutTypes.get(1),
                "Wrong class found as second in array");
    }

    @Test
    void instantiatorUse() {

        MockVaadinServletService service = new MockVaadinServletService();
        service.init(new MockInstantiator() {
            @Override
            public <T extends HasElement> T createRouteTarget(
                    Class<T> routeTargetType, NavigationEvent event) {
                assertEquals(Component.class, routeTargetType);
                return (T) new Text("foo");
            }
        });
        MockUI ui = new MockUI(new AlwaysLockedVaadinSession(service));

        NavigationEvent event = new NavigationEvent(
                new Router(new TestRouteRegistry()), new Location(""), ui,
                NavigationTrigger.PAGE_LOAD);
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(ChildConfiguration.class));

        Component routeTarget = renderer.getRouteTarget(Component.class, event,
                true);

        assertEquals(Text.class, routeTarget.getClass());

        UI.setCurrent(null);
    }

    @Test
    void getRouteTarget_supportsProxyClasses() {
        try {
            Class<? extends ProxyableView> routeProxyClass = new ByteBuddy()
                    .subclass(ProxyableView.class)
                    .modifiers(Visibility.PUBLIC, SyntheticState.SYNTHETIC)
                    .make().load(ProxyableView.class.getClassLoader(),
                            ClassLoadingStrategy.Default.WRAPPER)
                    .getLoaded();

            AtomicInteger routeCreationCounter = new AtomicInteger(0);
            MockVaadinServletService service = new MockVaadinServletService();
            service.init(new MockInstantiator() {
                @Override
                public <T extends HasElement> T createRouteTarget(
                        Class<T> routeTargetType, NavigationEvent event) {
                    assertEquals(ProxyableView.class, routeTargetType);
                    routeCreationCounter.incrementAndGet();
                    return (T) ReflectTools.createInstance(routeProxyClass);
                }
            });
            DeploymentConfiguration configuration = mock(
                    DeploymentConfiguration.class);
            AlwaysLockedVaadinSession session = new AlwaysLockedVaadinSession(
                    service) {
                @Override
                public DeploymentConfiguration getConfiguration() {
                    return configuration;
                }
            };
            when(configuration.isReactEnabled()).thenReturn(true);
            MockUI ui = new MockUI(session);

            NavigationEvent event = new NavigationEvent(
                    new Router(new TestRouteRegistry()), new Location("child"),
                    ui, NavigationTrigger.UI_NAVIGATE);
            NavigationStateRenderer renderer = new NavigationStateRenderer(
                    navigationStateFromTarget(ProxyableView.class));
            renderer.handle(event);
            HasElement view = ui.getInternals().getActiveRouterTargetsChain()
                    .get(0);

            Component routeTarget = renderer.getRouteTarget(ProxyableView.class,
                    event, true);

            // Getting route target should not create a new instance
            assertEquals(1, routeCreationCounter.get(),
                    "Only one view instance should have been created");
            assertSame(view, routeTarget);
        } finally {
            UI.setCurrent(null);
        }
    }

    @Route("parent")
    @Tag("div")
    private static class RouteParentLayout extends Component
            implements RouterLayout {
        private static final AtomicInteger creationCount = new AtomicInteger(0);

        RouteParentLayout() {
            creationCount.incrementAndGet();
            addAttachListener(e -> layoutAttachCount.getAndIncrement());
            layoutUUID = UUID.randomUUID().toString();
        }
    }

    @ParentLayout(RouteParentLayout.class)
    private static class MiddleLayout extends Component
            implements RouterLayout {

    }

    @Route(value = "child", layout = MiddleLayout.class)
    private static class ChildConfiguration extends Component {
    }

    @Route(value = "single", layout = RouteParentLayout.class)
    @Tag("div")
    private static class SingleView extends Component {
        SingleView() {
            addAttachListener(e -> viewAttachCount.getAndIncrement());
            viewUUID = UUID.randomUUID().toString();
        }
    }

    @Route(value = "forward-target", layout = RouteParentLayout.class)
    @Tag("div")
    private static class ForwardTargetView extends Component {
    }

    @Route(value = "reroute-target", layout = RouteParentLayout.class)
    @Tag("div")
    private static class RerouteTargetView extends Component {
    }

    @Route(value = "conditional-forward", layout = RouteParentLayout.class)
    @Tag("div")
    private static class ConditionalForwardView extends Component
            implements BeforeEnterObserver {
        static boolean shouldForward = false;

        @Override
        public void beforeEnter(BeforeEnterEvent event) {
            if (shouldForward) {
                event.forwardTo(ForwardTargetView.class);
            }
        }
    }

    @Route(value = "conditional-reroute", layout = RouteParentLayout.class)
    @Tag("div")
    private static class ConditionalRerouteView extends Component
            implements BeforeEnterObserver {
        static boolean shouldReroute = false;

        @Override
        public void beforeEnter(BeforeEnterEvent event) {
            if (shouldReroute) {
                event.rerouteTo(RerouteTargetView.class);
            }
        }
    }

    @Route(value = "/:samplePersonID?/:action?(edit)")
    @RouteAlias(value = "")
    @Tag("div")
    private static class RootRouteWithParam extends Component
            implements BeforeEnterObserver {
        RootRouteWithParam() {
            addAttachListener(e -> viewAttachCount.getAndIncrement());
        }

        @Override
        public void beforeEnter(BeforeEnterEvent event) {
            beforeEnterCount.getAndIncrement();
        }
    }

    @Test
    void handle_preserveOnRefreshAndWindowNameNotKnown_clientSideCallTriggered() {
        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedView
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedView.class));

        // given the session has a cache of something at this location
        AbstractNavigationStateRenderer.setPreservedChain(session, "",
                new Location("preserved"), new ArrayList<>(
                        Collections.singletonList(mock(Component.class))));

        // given a UI that contain no window name with an instrumented Page
        // that records JS invocations
        AtomicBoolean jsInvoked = new AtomicBoolean(false);
        MockUI ui = new MockUI(session) {
            final Page page = new Page(this) {
                @Override
                public PendingJavaScriptResult executeJs(String expression,
                        Object... params) {
                    jsInvoked.set(true);
                    return super.executeJs(expression, params);
                }

                @Override
                public <T extends JsInvokers> T executeJs(
                        Class<T> definitionType) {
                    // The details are asked for through declared JavaScript
                    jsInvoked.set(true);
                    return super.executeJs(definitionType);
                }
            };

            @Override
            public Page getPage() {
                return page;
            }
        };

        // when a navigation event reaches the renderer
        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("preserved"), ui, NavigationTrigger.PAGE_LOAD));

        // then client-side JS was invoked
        assertTrue(jsInvoked.get(), "Expected JS invocation");
    }

    @Test
    void handle_preserveOnRefreshAndWindowNameKnown_componentIsCachedRetrievedAndFlushed() {
        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a UI that contain a window name ROOT.123
        MockUI ui1 = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui1.getInternals().setExtendedClientDetails(details);

        // given a NavigationStateRenderer mapping to PreservedView
        NavigationStateRenderer renderer1 = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedView.class));

        // when a navigation event reaches the renderer
        renderer1.handle(new NavigationEvent(
                new Router(new TestRouteRegistry()), new Location("preserved"),
                ui1, NavigationTrigger.PAGE_LOAD));

        // then the session has a cached record of the view
        assertTrue(
                AbstractNavigationStateRenderer.getPreservedChain(session,
                        "ROOT.123", new Location("preserved")).isPresent(),
                "Session expected to have cached view");

        // given the recently instantiated view
        final Component view = ui1.getCurrentView();

        // given a new UI with the same window name
        MockUI ui2 = new MockUI(session);
        ui2.getInternals().setExtendedClientDetails(details);

        // given a new NavigationStateRenderer mapping to PreservedView
        NavigationStateRenderer renderer2 = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedView.class));

        // when another navigation targets the same location
        renderer2.handle(new NavigationEvent(
                new Router(new TestRouteRegistry()), new Location("preserved"),
                ui2, NavigationTrigger.PAGE_LOAD));

        // then the same view is routed to
        assertEquals(view,
                ui1.getInternals().getActiveRouterTargetsChain().get(0),
                "Expected same view");

        // given yet another new UI with the same window name
        MockUI ui3 = new MockUI(session);
        ui3.getInternals().setExtendedClientDetails(details);

        // given a new NavigationStateRenderer mapping to another location
        NavigationStateRenderer renderer3 = new NavigationStateRenderer(
                navigationStateFromTarget(RegularView.class));

        // when a navigation event targets that other location
        renderer3.handle(new NavigationEvent(
                new Router(new TestRouteRegistry()), new Location("regular"),
                ui2, NavigationTrigger.PAGE_LOAD));

        // then session no longer has a cached record at location "preserved"
        assertFalse(
                AbstractNavigationStateRenderer.hasPreservedChainOfLocation(
                        session, new Location("preserved")),
                "Session expected to not have cached view");
    }

    @Test
    void handle_preserveOnRefresh_refreshIsFlaggedInEvent() {
        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a UI that contain a window name ROOT.123
        MockUI ui = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui.getInternals().setExtendedClientDetails(details);

        // given a NavigationStateRenderer mapping to PreservedEventView
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedEventView.class));

        // when a navigation event reaches the renderer
        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("preserved"), ui, NavigationTrigger.PAGE_LOAD));

        // then the session has a cached record of the view
        assertTrue(
                AbstractNavigationStateRenderer.getPreservedChain(session,
                        "ROOT.123", new Location("preserved")).isPresent(),
                "Session expected to have cached view");

        // given the recently instantiated view
        final PreservedEventView view = (PreservedEventView) ui.getInternals()
                .getActiveRouterTargetsChain().get(0);
        assertFalse(view.refreshBeforeEnter,
                "Initial view load should not be a refresh for before");
        assertFalse(view.refreshAfterNavigation,
                "Initial view load should not be a refresh for after");

        // when another navigation targets the same location
        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("preserved"), ui, NavigationTrigger.PAGE_LOAD));

        // then the same view is routed to
        assertEquals(view,
                ui.getInternals().getActiveRouterTargetsChain().get(0),
                "Expected same view");

        assertTrue(view.refreshBeforeEnter,
                "Reload should be flagged for before");
        assertTrue(view.refreshAfterNavigation,
                "Reload should be flagged for after");
    }

    @ParameterizedTest
    @EnumSource(value = NavigationTrigger.class, names = { "ROUTER_LINK",
            "HISTORY", "UI_NAVIGATE", "PROGRAMMATIC", "PAGE_LOAD" })
    void handle_preserveOnRefresh_queryChange_onlyReloadIsRefreshAndOnlyUINavigatePushes(
            NavigationTrigger trigger) {
        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        List<String> pushedLocations = new ArrayList<>();
        MockUI ui = createPushStateRecordingUI(session,
                location -> pushedLocations
                        .add(location.getPathWithQueryParameters()));
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui.getInternals().setExtendedClientDetails(details);

        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedEventView.class));
        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("preserved"), ui, NavigationTrigger.PAGE_LOAD));
        final PreservedEventView view = (PreservedEventView) ui.getInternals()
                .getActiveRouterTargetsChain().get(0);

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("preserved", QueryParameters.of("id", "1")), ui,
                trigger));

        assertSame(view, ui.getInternals().getActiveRouterTargetsChain().get(0),
                "Preserved view should be reused");
        boolean reload = trigger == NavigationTrigger.PAGE_LOAD;
        assertEquals(reload, view.refreshBeforeEnter,
                "Only a reload should be a refresh for " + trigger);
        assertEquals(reload, view.refreshAfterNavigation,
                "Only a reload should be a refresh for " + trigger);
        assertEquals(
                trigger == NavigationTrigger.UI_NAVIGATE
                        ? List.of("preserved?id=1")
                        : List.of(),
                pushedLocations,
                "Only server initiated navigation should push history state, "
                        + "the browser has already updated history for "
                        + trigger);
    }

    @ParameterizedTest
    @CsvSource({ "PAGE_LOAD, false", "PAGE_LOAD, true", "ROUTER_LINK, false",
            "ROUTER_LINK, true" })
    void handle_preserveOnRefresh_redirectToPreservedView_onlyReloadIsRefresh(
            NavigationTrigger trigger, boolean reroute) {
        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);
        router = session.getService().getRouter();
        RouteConfiguration routeConfiguration = RouteConfiguration
                .forRegistry(router.getRegistry());
        routeConfiguration.setAnnotatedRoute(PreservedEventView.class);
        routeConfiguration.setAnnotatedRoute(PreservedRedirectingView.class);
        PreservedRedirectingView.reroute = reroute;

        MockUI ui = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui.getInternals().setExtendedClientDetails(details);

        router.navigate(ui, new Location("preserved-redirect"),
                NavigationTrigger.PAGE_LOAD);
        final PreservedEventView view = (PreservedEventView) ui.getInternals()
                .getActiveRouterTargetsChain().get(0);

        router.navigate(ui, new Location("preserved-redirect"), trigger);

        assertSame(view, ui.getInternals().getActiveRouterTargetsChain().get(0),
                "Preserved view should be reused");
        boolean reload = trigger == NavigationTrigger.PAGE_LOAD;
        assertEquals(reload, view.refreshBeforeEnter,
                "Only a reload should be a refresh for " + trigger);
        assertEquals(reload, view.refreshAfterNavigation,
                "Only a reload should be a refresh for " + trigger);
    }

    @Test
    void handle_preserveOnRefresh_otherUIChildrenAreMoved() {
        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedView
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedView.class));

        // given the session has a cache of PreservedView at this location
        final PreservedView view = new PreservedView();
        AbstractNavigationStateRenderer.setPreservedChain(session, "ROOT.123",
                new Location("preserved"), new ArrayList<>(List.of(view)));

        // given an old UI that contains the component and an extra element
        MockUI ui0 = new MockUI(session);
        ui0.add(view);
        final Element otherElement = new Element("div");
        ui0.getElement().insertChild(1, otherElement);

        // given a new UI after a refresh with the same window name
        MockUI ui1 = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui1.getInternals().setExtendedClientDetails(details);

        // when a navigation event reaches the renderer
        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("preserved"), ui1, NavigationTrigger.PAGE_LOAD));

        // then both the view element and the other element are expected to be
        // transferred from the previous UI to the new UI
        final Set<Element> uiChildren = ui1.getElement().getChildren()
                .collect(Collectors.toSet());
        assertEquals(2, uiChildren.size());
        assertTrue(uiChildren.contains(view.getElement()),
                "Component element expected transferred");
        assertTrue(uiChildren.contains(otherElement),
                "Extra element expected transferred");
    }

    @Test
    void handle_preserveOnRefresh_localeOfPreviousUIIsKept() {
        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedLocaleView.class));

        final PreservedLocaleView view = new PreservedLocaleView();
        AbstractNavigationStateRenderer.setPreservedChain(session, "ROOT.123",
                new Location("preserved"), new ArrayList<>(List.of(view)));

        // given an old UI where the locale has been changed from the default
        MockUI ui0 = new MockUI(session);
        ui0.add(view);
        ui0.setLocale(Locale.CHINA);

        // given a new UI after a refresh with the same window name
        MockUI ui1 = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui1.getInternals().setExtendedClientDetails(details);
        assertNotEquals(Locale.CHINA, ui1.getLocale());
        view.lastLocale = null;

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("preserved"), ui1, NavigationTrigger.PAGE_LOAD));

        assertEquals(Locale.CHINA, ui1.getLocale());
        assertEquals(Locale.CHINA, view.lastLocale,
                "Preserved view should be attached with the kept locale");
    }

    @Test
    void handle_preserveOnRefreshView_routerLayoutIsPreserved_oldUiIsClosed() {
        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedNestedView
        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router)
                        .withTarget(PreservedNestedView.class)
                        .withPath("preservedNested").build());
        router.getRegistry().setRoute("preservedNested",
                PreservedNestedView.class, List.of(PreservedLayout.class));

        // given the session has a cache of PreservedNestedView at this location
        final PreservedLayout layout = new PreservedLayout();
        final PreservedNestedView nestedView = new PreservedNestedView();

        MockUI previousUi = new MockUI(session);
        previousUi.add(nestedView);

        AbstractNavigationStateRenderer.setPreservedChain(session, "ROOT.123",
                new Location("preservedNested"),
                new ArrayList<>(Arrays.asList(nestedView, layout)));

        // given a UI that contain a window name ROOT.123
        MockUI ui = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui.getInternals().setExtendedClientDetails(details);

        // when a navigation event reaches the renderer
        renderer.handle(
                new NavigationEvent(router, new Location("preservedNested"), ui,
                        NavigationTrigger.PAGE_LOAD));

        // then the view and the router layout are preserved
        assertEquals(nestedView,
                ui.getInternals().getActiveRouterTargetsChain().get(0),
                "Expected same view");
        assertEquals(layout,
                ui.getInternals().getActiveRouterTargetsChain().get(1),
                "Expected same router layout");

        assertTrue(previousUi.isClosing());
        assertEquals(previousUi.getUIId(),
                ui.getInternals().getPreservedChainSourceUIId());
    }

    @Test
    void handle_preserveOnRefreshView_routeTargetDetached_handOverIsRecorded() {
        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router)
                        .withTarget(PreservedNestedView.class)
                        .withPath("preservedNested").build());
        router.getRegistry().setRoute("preservedNested",
                PreservedNestedView.class, List.of(PreservedLayout.class));

        // given a previous UI whose layout keeps the route target detached
        final PreservedLayout layout = new PreservedLayout();
        final PreservedNestedView nestedView = new PreservedNestedView();
        MockUI previousUi = new MockUI(session);
        previousUi.add(layout);

        AbstractNavigationStateRenderer.setPreservedChain(session, "ROOT.123",
                new Location("preservedNested"),
                new ArrayList<>(Arrays.asList(nestedView, layout)));

        MockUI ui = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui.getInternals().setExtendedClientDetails(details);

        renderer.handle(
                new NavigationEvent(router, new Location("preservedNested"), ui,
                        NavigationTrigger.PAGE_LOAD));

        assertEquals(layout,
                ui.getInternals().getActiveRouterTargetsChain().get(1));
        assertEquals(previousUi.getUIId(),
                ui.getInternals().getPreservedChainSourceUIId());
    }

    @Test
    void handle_preserveOnRefresh_sameUI_uiIsNotClosed_childrenAreNotRemoved() {
        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // the path is the same, location params will be different
        String path = "foo";

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedView
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(PreservedView.class));

        // given the session has a cache of PreservedView at this location
        final PreservedView view = new PreservedView();
        MockUI ui = new MockUI(session);

        ui.add(view);

        AbstractNavigationStateRenderer.setPreservedChain(session, "ROOT.123",
                new Location(path,
                        new QueryParameters(Collections.singletonMap("a",
                                Collections.emptyList()))),
                new ArrayList<>(List.of(view)));

        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui.getInternals().setExtendedClientDetails(details);

        AtomicInteger count = new AtomicInteger();

        view.addDetachListener(event -> count.getAndIncrement());

        NavigationEvent event = new NavigationEvent(
                new Router(new TestRouteRegistry()),
                new Location(path,
                        new QueryParameters(Collections.singletonMap("b",
                                Collections.emptyList()))),
                ui, NavigationTrigger.ROUTER_LINK,
                new ObjectMapper().createObjectNode(), false);
        renderer.handle(event);

        assertFalse(ui.isClosing());
        assertEquals(0, count.get());
        assertEquals(-1, ui.getInternals().getPreservedChainSourceUIId());
    }

    private static AtomicInteger layoutAttachCount;
    private static AtomicInteger viewAttachCount;
    private static AtomicInteger beforeEnterCount;
    private static String layoutUUID;
    private static String viewUUID;

    @Test
    void handle_preserveOnRefreshView_refreshCurrentRouteRecreatesComponents() {
        layoutAttachCount = new AtomicInteger();
        viewAttachCount = new AtomicInteger();

        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedNestedView
        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router)
                        .withTarget(PreservedNestedView.class)
                        .withPath("preservedNested").build());
        router.getRegistry().setRoute("preservedNested",
                PreservedNestedView.class, List.of(PreservedLayout.class));

        // given a UI that contain a window name ROOT.123
        MockUI ui = new MockUI(session);
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn("ROOT.123");
        ui.getInternals().setExtendedClientDetails(details);

        // when a navigation event reaches the renderer
        renderer.handle(
                new NavigationEvent(router, new Location("preservedNested"), ui,
                        NavigationTrigger.PAGE_LOAD));

        String currentLayoutUUID = layoutUUID;
        String currentViewUUID = viewUUID;

        assertEquals(1, layoutAttachCount.get());
        assertEquals(1, viewAttachCount.get());

        ui.getInternals().clearLastHandledNavigation();

        // Should recreate route component only
        ui.refreshCurrentRoute(false);
        assertEquals(1, layoutAttachCount.get());
        assertEquals(2, viewAttachCount.get());
        assertEquals(currentLayoutUUID, layoutUUID);
        assertNotEquals(currentViewUUID, viewUUID);
        currentViewUUID = viewUUID;

        // Should recreate route component and parent layout
        ui.refreshCurrentRoute(true);
        assertEquals(2, layoutAttachCount.get());
        assertEquals(3, viewAttachCount.get());
        assertNotEquals(currentLayoutUUID, layoutUUID);
        assertNotEquals(currentViewUUID, viewUUID);

    }

    @Test
    void handle_normalView_refreshCurrentRouteRecreatesComponents() {
        layoutAttachCount = new AtomicInteger();
        viewAttachCount = new AtomicInteger();

        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedNestedView
        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router).withTarget(SingleView.class)
                        .withPath("single").build());
        router.getRegistry().setRoute("single", SingleView.class,
                List.of(RouteParentLayout.class));

        MockUI ui = new MockUI(session);

        renderer.handle(new NavigationEvent(router, new Location("single"), ui,
                NavigationTrigger.PAGE_LOAD));

        String currentLayoutUUID = layoutUUID;
        String currentViewUUID = viewUUID;

        assertEquals(1, layoutAttachCount.get());
        assertEquals(1, viewAttachCount.get());

        ui.getInternals().clearLastHandledNavigation();

        // Should recreate route component only
        ui.refreshCurrentRoute(false);
        assertEquals(1, layoutAttachCount.get());
        assertEquals(2, viewAttachCount.get());
        assertEquals(currentLayoutUUID, layoutUUID);
        assertNotEquals(currentViewUUID, viewUUID);
        currentViewUUID = viewUUID;

        // Should recreate route component and parent layout
        ui.refreshCurrentRoute(true);
        assertEquals(2, layoutAttachCount.get());
        assertEquals(3, viewAttachCount.get());
        assertNotEquals(currentLayoutUUID, layoutUUID);
        assertNotEquals(currentViewUUID, viewUUID);

    }

    @ParameterizedTest
    @EnumSource(value = ModalityMode.class, names = { "STRICT", "VISUAL" })
    void handle_modalComponentOpen_refreshCurrentRouteRecreatesRouteChain(
            ModalityMode modalityMode) {
        layoutAttachCount = new AtomicInteger();
        viewAttachCount = new AtomicInteger();

        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router).withTarget(SingleView.class)
                        .withPath("single").build());
        router.getRegistry().setRoute("single", SingleView.class,
                List.of(RouteParentLayout.class));

        MockUI ui = new MockUI(session);

        renderer.handle(new NavigationEvent(router, new Location("single"), ui,
                NavigationTrigger.PAGE_LOAD));

        String currentLayoutUUID = layoutUUID;
        String currentViewUUID = viewUUID;

        @Tag("modal-component")
        class ModalComponent extends Component {
        }
        ModalComponent modalComponent = new ModalComponent();
        ui.add(modalComponent);
        ui.setChildComponentModal(modalComponent, modalityMode);

        ui.getInternals().clearLastHandledNavigation();

        // A component with modality forces the whole route chain to be
        // recreated
        ui.refreshCurrentRoute(false);
        assertEquals(2, layoutAttachCount.get());
        assertEquals(2, viewAttachCount.get());
        assertNotEquals(currentLayoutUUID, layoutUUID);
        assertNotEquals(currentViewUUID, viewUUID);
    }

    @Test
    void handle_refreshCurrentRoute_withForwardTo_recreatesComponents() {
        layoutAttachCount = new AtomicInteger();
        viewAttachCount = new AtomicInteger();

        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router)
                        .withTarget(ConditionalForwardView.class)
                        .withPath("conditional-forward").build());
        router.getRegistry().setRoute("conditional-forward",
                ConditionalForwardView.class, List.of(RouteParentLayout.class));
        router.getRegistry().setRoute("forward-target", ForwardTargetView.class,
                List.of(RouteParentLayout.class));

        MockUI ui = new MockUI(session);

        // Initial navigation without forward
        renderer.handle(
                new NavigationEvent(router, new Location("conditional-forward"),
                        ui, NavigationTrigger.PAGE_LOAD));

        ui.getInternals().clearLastHandledNavigation();

        // Enable forwarding and refresh with recreateLayoutChain=true
        RouteParentLayout.creationCount.set(0);
        ConditionalForwardView.shouldForward = true;
        ui.refreshCurrentRoute(true);

        assertEquals(2, RouteParentLayout.creationCount.get(),
                "Layout should be recreated by both refresh and forward");
    }

    @Test
    void handle_refreshCurrentRoute_withRerouteTo_recreatesComponents() {
        layoutAttachCount = new AtomicInteger();
        viewAttachCount = new AtomicInteger();

        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router)
                        .withTarget(ConditionalRerouteView.class)
                        .withPath("conditional-reroute").build());
        router.getRegistry().setRoute("conditional-reroute",
                ConditionalRerouteView.class, List.of(RouteParentLayout.class));
        router.getRegistry().setRoute("reroute-target", RerouteTargetView.class,
                List.of(RouteParentLayout.class));

        MockUI ui = new MockUI(session);

        // Initial navigation without reroute
        renderer.handle(
                new NavigationEvent(router, new Location("conditional-reroute"),
                        ui, NavigationTrigger.PAGE_LOAD));

        ui.getInternals().clearLastHandledNavigation();

        // Enable rerouting and refresh with recreateLayoutChain=true
        RouteParentLayout.creationCount.set(0);
        ConditionalRerouteView.shouldReroute = true;
        ui.refreshCurrentRoute(true);

        assertEquals(2, RouteParentLayout.creationCount.get(),
                "Layout should be recreated by both refresh and reroute");
    }

    @Test
    void handle_clientNavigation_withMatchingFlowRoute() {
        viewAttachCount = new AtomicInteger();
        beforeEnterCount = new AtomicInteger();

        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedNestedView
        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router)
                        .withTarget(RootRouteWithParam.class).withPath("")
                        .build());
        router.getRegistry().setRoute("", RootRouteWithParam.class, null);

        MockUI ui = new MockUI(session);

        renderer.handle(new NavigationEvent(router, new Location(""), ui,
                NavigationTrigger.PAGE_LOAD));

        assertEquals(1, beforeEnterCount.get());
        assertEquals(1, viewAttachCount.get());

        ui.getInternals().clearLastHandledNavigation();

        try (MockedStatic<MenuRegistry> menuRegistry = mockStatic(
                MenuRegistry.class, CALLS_REAL_METHODS)) {

            menuRegistry.when(() -> MenuRegistry.getClientRoutes(true))
                    .thenReturn(Collections.singletonMap("/client-route",
                            new AvailableViewInfo("", null, false,
                                    "/client-route", false, false, null, null,
                                    null, false, null)));

            // This should not call attach or beforeEnter on root route
            renderer.handle(
                    new NavigationEvent(router, new Location("client-route"),
                            ui, NavigationTrigger.CLIENT_SIDE));

            assertEquals(1, beforeEnterCount.get());
            assertEquals(1, viewAttachCount.get());
        }
    }

    @ParameterizedTest
    @EnumSource(ModalityMode.class)
    void handle_refreshRoute_componentsWithModalityDetached(
            ModalityMode modalityMode) {
        beforeEnterCount = new AtomicInteger();
        viewAttachCount = new AtomicInteger();

        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();

        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        // given a NavigationStateRenderer mapping to PreservedNestedView
        router = session.getService().getRouter();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                new NavigationStateBuilder(router)
                        .withTarget(RootRouteWithParam.class).withPath("")
                        .build());
        router.getRegistry().setRoute("", RootRouteWithParam.class, null);

        @Tag("modal-component")
        class ModalComponent extends Component {
            private int attachCount;
            private int detachCount;

            @Override
            protected void onAttach(AttachEvent attachEvent) {
                attachCount++;
                super.onAttach(attachEvent);
            }

            @Override
            protected void onDetach(DetachEvent detachEvent) {
                detachCount++;
                super.onDetach(detachEvent);
            }
        }

        // a strict modal component opened below the one under test, so that
        // removal of several components with modality is covered
        ModalComponent strictComponent = new ModalComponent();
        ModalComponent modalComponent = new ModalComponent();
        ModalComponent uiChild = new ModalComponent();
        MockUI ui = new MockUI(session);
        ui.add(strictComponent);
        ui.setChildComponentModal(strictComponent, ModalityMode.STRICT);
        // a component with modality nested inside the strict one, which goes
        // away together with it and must stay inside it
        ModalComponent nestedComponent = new ModalComponent();
        strictComponent.getElement().appendChild(nestedComponent.getElement());
        ui.setChildComponentModal(nestedComponent, ModalityMode.VISUAL);
        ui.add(modalComponent, uiChild);
        ui.setChildComponentModal(modalComponent, modalityMode);
        modalComponent.getElement().setProperty("opened", true);

        renderer.handle(new NavigationEvent(router, new Location(""), ui,
                NavigationTrigger.REFRESH_ROUTE, (BaseJsonNode) null, false,
                true, true));

        // Overlays, such as dialogs and notifications, are attached to the UI
        // instead of the route, so they have to be removed on refresh in any
        // modality mode, since they would otherwise show outdated contents.
        assertEquals(1, modalComponent.attachCount);
        assertEquals(1, modalComponent.detachCount);
        assertFalse(modalComponent.getElement().getProperty("opened", true),
                "A removed overlay should be closed, so that it can be opened again");
        assertEquals(1, strictComponent.attachCount);
        assertEquals(1, strictComponent.detachCount);
        assertEquals(1, nestedComponent.detachCount);
        assertEquals(strictComponent.getElement(),
                nestedComponent.getElement().getParent());
        assertEquals(0, uiChild.detachCount,
                "A UI child that is not an overlay should stay attached");
    }

    private MockVaadinServletService createMockServiceWithInstantiator() {
        MockVaadinServletService service = new MockVaadinServletService();
        service.init(new MockInstantiator() {
            @Override
            public <T extends HasElement> T createRouteTarget(
                    Class<T> routeTargetType, NavigationEvent event) {
                try {
                    return routeTargetType.getDeclaredConstructor()
                            .newInstance();
                } catch (InstantiationException | IllegalAccessException
                        | NoSuchMethodException | InvocationTargetException e) {
                    throw new RuntimeException(e);
                }
            }
        });
        return service;
    }

    private NavigationState navigationStateFromTarget(
            Class<? extends Component> target) {
        return new NavigationStateBuilder(router).withTarget(target).build();
    }

    @Test
    // In any of the following criteria, pushState shouldn't be invoked:
    // - forwardTo is true
    // - the navigation location is the same as the current location (repeated
    // navigation)
    // - navigation trigger is PAGE_LOAD, HISTORY, or PROGRAMMATIC
    void handle_variousInputs_checkPushStateShouldBeCalledOrNot() {
        // given a service with instantiator
        MockVaadinServletService service = createMockServiceWithInstantiator();
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setReactEnabled(false);
        // given a locked session
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        // When using react router we have the sever do the update in all cases
        // to control the correct timing for url updates
        configuration.setReactEnabled(false);

        // given a NavigationStateRenderer mapping to RegularView
        new NavigationStateBuilder(router).withTarget(RegularView.class)
                .build();
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(RegularView.class));

        // given a UI with an instrumented Page that records
        // getHistory().pushState calls
        AtomicBoolean pushStateCalled = new AtomicBoolean(false);
        List<Location> pushStateLocations = new ArrayList<>();
        MockUI ui = createPushStateRecordingUI(session, location -> {
            pushStateCalled.set(true);
            pushStateLocations.add(location);
        });

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("regular"), ui, NavigationTrigger.UI_NAVIGATE,
                (BaseJsonNode) null, true));
        assertFalse(pushStateCalled.get(),
                "No pushState invocation is expected when forwardTo is true.");

        ui.getInternals().clearLastHandledNavigation();

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("regular"), ui, NavigationTrigger.PROGRAMMATIC));
        assertFalse(pushStateCalled.get(),
                "No pushState invocation is expected when navigation trigger is PROGRAMMATIC.");

        ui.getInternals().clearLastHandledNavigation();

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("regular"), ui, NavigationTrigger.HISTORY));
        assertFalse(pushStateCalled.get(),
                "No pushState invocation is expected when navigation trigger is HISTORY.");

        ui.getInternals().clearLastHandledNavigation();

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("regular"), ui, NavigationTrigger.PAGE_LOAD));
        assertFalse(pushStateCalled.get(),
                "No pushState invocation is expected when navigation trigger is PAGE_LOAD.");

        pushStateCalled.set(false);
        pushStateLocations.clear();
        ui.getInternals().clearLastHandledNavigation();

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("regular"), ui, NavigationTrigger.UI_NAVIGATE));
        assertFalse(pushStateCalled.get(),
                "No pushState invocation is expected when navigating to the current location.");
    }

    @ParameterizedTest
    @EnumSource(value = NavigationTrigger.class, names = { "UI_NAVIGATE",
            "HISTORY", "PAGE_LOAD" })
    // With the React router the server pushes the state also when the location
    // does not change, but only for the triggers that push at all
    void handle_reactEnabledForward_pushStateOnlyForPushingTriggers(
            NavigationTrigger trigger) {
        MockVaadinServletService service = createMockServiceWithInstantiator();
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setReactEnabled(true);
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(RegularView.class));
        List<Location> pushStateLocations = new ArrayList<>();
        MockUI ui = createPushStateRecordingUI(session,
                pushStateLocations::add);

        renderer.handle(new NavigationEvent(new Router(new TestRouteRegistry()),
                new Location("regular"), ui, trigger, (BaseJsonNode) null,
                true));

        assertEquals(
                trigger == NavigationTrigger.UI_NAVIGATE ? List.of("regular")
                        : List.of(),
                pushStateLocations.stream().map(Location::getPath).toList());
    }

    private static MockUI createPushStateRecordingUI(MockVaadinSession session,
            Consumer<Location> pushStateRecorder) {
        return new MockUI(session) {
            final Page page = new Page(this) {
                final History history = new History(getUI().get()) {
                    @Override
                    public void pushState(BaseJsonNode state,
                            Location location) {
                        pushStateRecorder.accept(location);
                    }
                };

                @Override
                public History getHistory() {
                    return history;
                }
            };

            @Override
            public Page getPage() {
                return page;
            }
        };
    }

    @Test
    void purgeInactiveUIPreservedChainCache_activeUI_throws() {
        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        MockUI activeUI = new MockUI(session);
        Component attachedToActiveUI = new PreservedView();
        activeUI.add(attachedToActiveUI);

        assertThrows(IllegalStateException.class,
                () -> AbstractNavigationStateRenderer
                        .purgeInactiveUIPreservedChainCache(activeUI));

    }

    @Test
    void purgeInactiveUIPreservedChainCache_inactiveUI_clearsCache() {
        MockVaadinServletService service = createMockServiceWithInstantiator();
        WrappedSession wrappedSession = mock(WrappedSession.class);
        when(wrappedSession.getId()).thenReturn("A-SESSION-ID");
        MockVaadinSession session = new AlwaysLockedVaadinSession(service) {
            @Override
            public WrappedSession getSession() {
                return wrappedSession;
            }
        };

        MockUI activeUI = new MockUI(session);
        Component attachedToActiveUI = new PreservedView();
        activeUI.add(attachedToActiveUI);

        MockUI inActiveUI = new MockUI(session);
        Component attachedToInactiveUI = new PreservedView();
        inActiveUI.add(attachedToInactiveUI);
        inActiveUI.close();

        // Simulate two tabs on the same view, but one has been closed
        Location location = new Location("preserved");
        AbstractNavigationStateRenderer.setPreservedChain(session, "ACTIVE",
                location,
                new ArrayList<>(Collections.singletonList(attachedToActiveUI)));
        AbstractNavigationStateRenderer.setPreservedChain(session, "INACTIVE",
                location, new ArrayList<>(
                        Collections.singletonList(attachedToInactiveUI)));

        AbstractNavigationStateRenderer
                .purgeInactiveUIPreservedChainCache(inActiveUI);

        Optional<ArrayList<HasElement>> active = AbstractNavigationStateRenderer
                .getPreservedChain(session, "ACTIVE", location);
        assertTrue(active.isPresent(),
                "Expected preserved chain for active window to be present");

        Optional<ArrayList<HasElement>> inactive = AbstractNavigationStateRenderer
                .getPreservedChain(session, "INACTIVE", location);
        assertFalse(inactive.isPresent(),
                "Expected preserved chain for inactive window to be removed");

    }

    @Test
    void getRouteTarget_usageStatistics() {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        MockVaadinServletService service = new MockVaadinServletService();
        AlwaysLockedVaadinSession session = new AlwaysLockedVaadinSession(
                service) {
            @Override
            public DeploymentConfiguration getConfiguration() {
                return configuration;
            }
        };
        when(configuration.isReactEnabled()).thenReturn(true);

        MockUI ui = new MockUI(session);
        NavigationEvent event = new NavigationEvent(
                new Router(new TestRouteRegistry()), new Location("home"), ui,
                NavigationTrigger.UI_NAVIGATE);
        NavigationStateRenderer renderer = new NavigationStateRenderer(
                navigationStateFromTarget(RegularView.class));

        UsageStatistics.removeEntry(Constants.STATISTICS_FLOW_ROUTER);

        renderer.handle(event);

        assertTrue(UsageStatistics.getEntries().anyMatch(entry -> entry
                .getName().equals(Constants.STATISTICS_FLOW_ROUTER)));
    }

    @Layout
    @Tag("div")
    public static class MainLayout extends Component implements RouterLayout {
        private final Element element = new Element("div");

        @Override
        public Element getElement() {
            return element;
        }
    }

    @Test
    void handle_clientNavigationToFlowLayout_setTitleFromClientRoute() {
        testClientNavigationTitle("Client", true);
    }

    @Test
    void handle_clientNavigation_doNotSetTitleFromClientRoute() {
        testClientNavigationTitle(null, false);
    }

    private void testClientNavigationTitle(String expectedDocumentTitle,
            boolean clientRouteHasFlowLayout) {
        UI ui = createTestClientNavigationTitleUIForTitleTests();
        try (MockedStatic<MenuRegistry> menuRegistry = mockStatic(
                MenuRegistry.class, CALLS_REAL_METHODS)) {

            menuRegistry.when(() -> MenuRegistry.getClientRoutes(true))
                    .thenReturn(Collections.singletonMap("/client-route",
                            new AvailableViewInfo("Client", null, false,
                                    "/client-route", false, false, null, null,
                                    null, clientRouteHasFlowLayout, null)));

            NavigationEvent event = new NavigationEvent(
                    new Router(new TestRouteRegistry()),
                    new Location("client-route"), ui,
                    NavigationTrigger.UI_NAVIGATE);
            NavigationStateRenderer renderer = new NavigationStateRenderer(
                    new NavigationStateBuilder(router)
                            .withTarget(MainLayout.class)
                            .withPath("client-route").build());

            renderer.handle(event);

            assertNotNull(ui.getPage());
            if (expectedDocumentTitle == null) {
                verify(ui.getPage(), never()).setTitle("Client");
            } else {
                verify(ui.getPage()).setTitle(expectedDocumentTitle);
            }
        }
    }

    private UI createTestClientNavigationTitleUIForTitleTests() {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration);
        AlwaysLockedVaadinSession session = new AlwaysLockedVaadinSession(
                service) {
            @Override
            public DeploymentConfiguration getConfiguration() {
                return configuration;
            }
        };
        when(configuration.isReactEnabled()).thenReturn(false);
        Page page = mock(Page.class);
        when(page.getHistory()).thenReturn(mock(History.class));
        return new MockUI(session) {
            @Override
            public Page getPage() {
                return page;
            }
        };
    }

    // Test views for forward/reroute to same view with different parameters
    // (issue #23232)
    static abstract class RedirectToSameViewWithParams extends Component
            implements BeforeEnterObserver {
        static int instanceCount = 0;
        static int beforeEnterCount = 0;
        static List<String> receivedIds = new ArrayList<>();
        final int instanceId;

        public RedirectToSameViewWithParams() {
            instanceCount++;
            instanceId = instanceCount;
        }

        @Override
        public void beforeEnter(BeforeEnterEvent event) {
            beforeEnterCount++;
            String id = event.getRouteParameters().get("id").orElse("");
            receivedIds.add(id);
            // Forward to valid-id if current id is "unknown"
            if ("unknown".equals(id)) {
                selfRedirect(event, "valid-id");
            }
        }

        protected abstract void selfRedirect(BeforeEnterEvent event, String id);

        static void reset() {
            instanceCount = 0;
            beforeEnterCount = 0;
            receivedIds.clear();
        }
    }

    @Route("forward-param/:id")
    @Tag("div")
    public static class ForwardToSameViewWithParams
            extends RedirectToSameViewWithParams {

        @SuppressWarnings("unchecked")
        @Override
        protected void selfRedirect(BeforeEnterEvent event, String id) {
            event.forwardTo(
                    (Class<? extends Component>) event.getNavigationTarget(),
                    new RouteParameters("id", id));
        }
    }

    @Route("reroute-param/:id")
    @Tag("div")
    public static class RerouteToSameViewWithParams
            extends RedirectToSameViewWithParams {

        @SuppressWarnings("unchecked")
        @Override
        protected void selfRedirect(BeforeEnterEvent event, String id) {
            event.rerouteTo(
                    (Class<? extends Component>) event.getNavigationTarget(),
                    new RouteParameters("id", id));
        }
    }

    @Test
    void forwardToSameViewWithDifferentParams_reusesInstance() {
        // Issue #23232: Forward to same view with different route parameters
        // should reuse the view instance instead of creating a new one
        redirectToSameViewWithDifferentParams_reusesInstance(
                ForwardToSameViewWithParams.class, "forward");
    }

    @Test
    void rerouteToSameViewWithDifferentParams_reusesInstance() {
        // Reroute to same view with different route parameters
        // should reuse the view instance instead of creating a new one
        redirectToSameViewWithDifferentParams_reusesInstance(
                RerouteToSameViewWithParams.class, "reroute");
    }

    private void redirectToSameViewWithDifferentParams_reusesInstance(
            Class<? extends Component> targetView, String redirectType) {
        // Redirect (forward/reroute) to same view with different route
        // parameters
        // should reuse the view instance instead of creating a new one

        RedirectToSameViewWithParams.reset();

        MockVaadinServletService service = createMockServiceWithInstantiator();
        MockVaadinSession session = new AlwaysLockedVaadinSession(service);

        router = session.getService().getRouter();
        // Use RouteConfiguration to properly register the annotated route
        RouteConfiguration routeConfiguration = RouteConfiguration
                .forRegistry(router.getRegistry());
        routeConfiguration.setAnnotatedRoute(targetView);

        MockUI ui = new MockUI(session);

        // Use router.navigate() which properly handles the full navigation flow
        router.navigate(ui, new Location(redirectType + "-param/unknown"),
                NavigationTrigger.UI_NAVIGATE);

        // Should only create one instance, not two
        assertEquals(1, RedirectToSameViewWithParams.instanceCount,
                "View should be instantiated only once when redirecting ("
                        + redirectType + ") to same view");

        // beforeEnter should be called twice: once for "unknown", once for
        // "valid-id"
        assertEquals(2, RedirectToSameViewWithParams.beforeEnterCount,
                "beforeEnter should be called twice (original + " + redirectType
                        + ")");

        // Verify the parameters received
        assertEquals(2, RedirectToSameViewWithParams.receivedIds.size(),
                "Should receive both parameter values");
        assertEquals("unknown", RedirectToSameViewWithParams.receivedIds.get(0),
                "First call should have 'unknown'");
        assertEquals("valid-id",
                RedirectToSameViewWithParams.receivedIds.get(1),
                "Second call should have 'valid-id'");
    }

}
