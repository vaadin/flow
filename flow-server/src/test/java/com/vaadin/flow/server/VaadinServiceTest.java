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
package com.vaadin.flow.server;

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpSessionBindingEvent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import kotlin.KotlinVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.di.Instantiator;
import com.vaadin.flow.di.InstantiatorFactory;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.i18n.DefaultI18NProvider;
import com.vaadin.flow.i18n.I18NProvider;
import com.vaadin.flow.i18n.TranslationFileRequestHandler;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.UsageStatistics;
import com.vaadin.flow.internal.menu.MenuRegistry;
import com.vaadin.flow.internal.streams.ActiveTransfer;
import com.vaadin.flow.router.Layout;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteConfiguration;
import com.vaadin.flow.router.RouteData;
import com.vaadin.flow.router.Router;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.server.communication.PwaHandler;
import com.vaadin.flow.server.communication.StreamRequestHandler;
import com.vaadin.flow.server.communication.WebComponentBootstrapHandler;
import com.vaadin.flow.server.communication.WebComponentProvider;
import com.vaadin.flow.server.menu.AvailableViewInfo;
import com.vaadin.flow.server.startup.ApplicationRouteRegistry;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.theme.Theme;
import com.vaadin.tests.util.MockDeploymentConfiguration;
import com.vaadin.tests.util.TestUtil;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
@Isolated
class VaadinServiceTest {

    @Tag("div")
    public static class TestView extends Component {

    }

    @Route("test")
    @Tag("div")
    public static class AnnotatedTestView extends Component {

    }

    @Route(value = "flow", autoLayout = false)
    @Tag("div")
    public static class OptOutAutoLayoutTestView extends Component {

    }

    /**
     * Stands in for a view written in Kotlin: the Kotlin compiler adds
     * {@code @kotlin.Metadata} to every class it produces.
     */
    @kotlin.Metadata
    @Tag("div")
    public static class KotlinTestView extends Component {

    }

    @Theme("my-theme")
    public static class ThemedAppShell implements AppShellConfigurator {

    }

    private class TestSessionDestroyListener implements SessionDestroyListener {

        int callCount = 0;

        @Override
        public void sessionDestroy(SessionDestroyEvent event) {
            callCount++;
        }
    }

    private class ThrowingSessionDestroyListener
            implements SessionDestroyListener {

        @Override
        public void sessionDestroy(SessionDestroyEvent event) {
            throw new RuntimeException();
        }
    }

    private class TestServiceDestroyListener implements ServiceDestroyListener {

        int callCount = 0;

        @Override
        public void serviceDestroy(ServiceDestroyEvent event) {
            callCount++;
        }
    }

    private class ThrowingServiceDestroyListener
            implements ServiceDestroyListener {

        @Override
        public void serviceDestroy(ServiceDestroyEvent event) {
            throw new RuntimeException();
        }
    }

    private String createCriticalNotification(String caption, String message,
            String details, String url) {
        return VaadinService.createCriticalNotificationJSON(caption, message,
                details, url);
    }

    private abstract static class TestVaadinService extends VaadinService {

        @Override
        protected List<RequestHandler> createRequestHandlers()
                throws ServiceException {
            return super.createRequestHandlers();
        }
    }

    @BeforeEach
    @AfterEach
    void clearCurrentInstances() {
        CurrentInstance.clearAll();
    }

    @Test
    void getCurrentOrThrow_withCurrentService_returnsService_withoutCurrentService_throws() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class, VaadinService::getCurrentOrThrow);
        assertThat(exception.getMessage(),
                containsString("No currently active VaadinService found"));

        MockVaadinServletService service = createService();
        VaadinService.setCurrent(service);
        assertSame(service, VaadinService.getCurrentOrThrow());
    }

    @Test
    void applySessionLockCheckStrategy_productionMode_usesConfiguredStrategy() {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setProductionMode(true);
        configuration.setLockCheckStrategy(SessionLockCheckStrategy.LOG);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration);
        ReentrantLock lock = new ReentrantLock();
        VaadinSessionTest.VaadinSessionWithMockLogger session = new VaadinSessionTest.VaadinSessionWithMockLogger(
                service) {
            @Override
            public Lock getLockInstance() {
                return lock;
            }
        };

        service.applySessionLockCheckStrategy(session);

        session.checkHasLock();
        assertThat(session.mockLogger.getLogs(), containsString(
                "Cannot access state in VaadinSession or UI without locking the session."));
    }

    @Test
    void findVaadinSession_newSessionInDevelopmentMode_unlockedAccessThrows()
            throws SessionExpiredException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setLockCheckStrategy(SessionLockCheckStrategy.LOG);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration);
        Map<String, Object> attributes = new HashMap<>();
        WrappedSession wrappedSession = mock(WrappedSession.class);
        when(wrappedSession.getAttribute(anyString()))
                .thenAnswer(i -> attributes.get(i.getArgument(0)));
        doAnswer(i -> attributes.put(i.getArgument(0), i.getArgument(1)))
                .when(wrappedSession).setAttribute(anyString(), any());
        VaadinRequest request = mock(VaadinRequest.class);
        when(request.getWrappedSession()).thenReturn(wrappedSession);
        when(request.getWrappedSession(true)).thenReturn(wrappedSession);
        when(request.getWrappedSession(false)).thenReturn(wrappedSession);

        VaadinSession session = service.findVaadinSession(request);

        assertFalse(session.hasLock());
        assertThrows(IllegalStateException.class, session::checkHasLock);
    }

    @Test
    void requestEnd_serviceFailure_threadLocalsCleared() {
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            void cleanupSession(VaadinSession session) {
                throw new RuntimeException("BOOM");
            }
        };
        service.init();

        VaadinRequest request = mock(VaadinRequest.class);
        VaadinResponse response = mock(VaadinResponse.class);
        service.requestStart(request, response);

        assertSame(service, VaadinService.getCurrent());
        assertSame(request, VaadinRequest.getCurrent());
        assertSame(response, VaadinResponse.getCurrent());

        VaadinSession session = mock(VaadinSession.class);
        VaadinSession.setCurrent(session);

        try {
            service.requestEnd(request, response, session);
            fail("Should have thrown an exception");
        } catch (Exception e) {
            assertNull(VaadinService.getCurrent(), "VaadinService.current");
            assertNull(VaadinSession.getCurrent(), "VaadinSession.current");
            assertNull(VaadinRequest.getCurrent(), "VaadinRequest.current");
            assertNull(VaadinResponse.getCurrent(), "VaadinResponse.current");
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @Test
    void init_sessionlessHandlerAddedByInitListener_runsBeforeBuiltInOnes() {
        SessionlessRequestHandler builtIn1 = mock(
                SessionlessRequestHandler.class);
        SessionlessRequestHandler builtIn2 = mock(
                SessionlessRequestHandler.class);
        SessionlessRequestHandler added = mock(SessionlessRequestHandler.class);
        MockVaadinServletService service = new MockVaadinServletService() {
            @Override
            protected List<SessionlessRequestHandler> createSessionlessRequestHandlers() {
                // An immutable list must not break adding handlers
                return List.of(builtIn1, builtIn2);
            }
        };

        service.init(new MockInstantiator(event -> {
            assertThrows(NullPointerException.class,
                    () -> event.addSessionlessRequestHandler(null));
            event.addSessionlessRequestHandler(added);
        }));

        assertEquals(List.of(added, builtIn2, builtIn1),
                StreamSupport.stream(
                        service.getSessionlessRequestHandlers().spliterator(),
                        false).toList());
    }

    @Test
    void requestEnd_interceptorFailure_allInterceptorsInvoked_doNotThrowAndThreadLocalsCleared() {
        VaadinRequestInterceptor interceptor1 = mock(
                VaadinRequestInterceptor.class);
        VaadinRequestInterceptor interceptor2 = mock(
                VaadinRequestInterceptor.class);
        doThrow(new RuntimeException("BOOM")).when(interceptor2)
                .requestEnd(any(), any(), any());
        VaadinRequestInterceptor interceptor3 = mock(
                VaadinRequestInterceptor.class);

        VaadinServiceInitListener initListener = event -> {
            event.addVaadinRequestInterceptor(interceptor1);
            event.addVaadinRequestInterceptor(interceptor2);
            event.addVaadinRequestInterceptor(interceptor3);
        };
        MockInstantiator instantiator = new MockInstantiator(initListener);
        MockVaadinServletService service = new MockVaadinServletService();
        service.init(instantiator);

        Map<String, Object> attributes = new HashMap<>();
        VaadinRequest request = mock(VaadinRequest.class);
        when(request.getAttribute(anyString()))
                .then(i -> attributes.get(i.getArgument(0, String.class)));
        doAnswer(i -> attributes.put(i.getArgument(0, String.class),
                i.getArgument(1))).when(request)
                .setAttribute(anyString(), any());
        VaadinResponse response = mock(VaadinResponse.class);
        service.requestStart(request, response);

        assertSame(service, VaadinService.getCurrent());
        assertSame(request, VaadinRequest.getCurrent());
        assertSame(response, VaadinResponse.getCurrent());

        VaadinSession session = mock(VaadinSession.class);
        VaadinSession.setCurrent(session);

        try {
            service.requestEnd(request, response, session);

            assertNull(VaadinService.getCurrent(), "VaadinService.current");
            assertNull(VaadinSession.getCurrent(), "VaadinSession.current");
            assertNull(VaadinRequest.getCurrent(), "VaadinRequest.current");
            assertNull(VaadinResponse.getCurrent(), "VaadinResponse.current");
        } finally {
            CurrentInstance.clearAll();
        }

    }

    @Test
    void should_reported_routing_server() {

        // this test needs a fresh empty statistics, so we need to clear
        // them for resusing forks for unit tests
        UsageStatistics.resetEntries();

        VaadinServiceInitListener initListener = event -> {
            RouteConfiguration.forApplicationScope().setRoute("test",
                    TestView.class);
        };
        MockInstantiator instantiator = new MockInstantiator(initListener);

        MockVaadinServletService service = new MockVaadinServletService();

        service.init(instantiator);

        assertTrue(UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_ROUTING_SERVER.equals(e.getName())));
        assertFalse(UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_HAS_AUTO_LAYOUT.equals(e.getName())));
        assertFalse(UsageStatistics.getEntries()
                .anyMatch(e -> "flow/theme-annotation".equals(e.getName())));
    }

    @Test
    void themeAnnotationOnAppShell_themeAnnotationReported() {
        UsageStatistics.resetEntries();

        VaadinServiceInitListener initListener = event -> AppShellRegistry
                .getInstance(event.getSource().getContext())
                .setShell(ThemedAppShell.class);
        MockVaadinServletService service = new MockVaadinServletService();

        service.init(new MockInstantiator(initListener));

        assertTrue(
                UsageStatistics.getEntries().anyMatch(
                        e -> "flow/theme-annotation".equals(e.getName())),
                "@Theme on the app shell should be reported");
    }

    @ParameterizedTest
    @CsvSource({ "OFF, flow/csp-off", "WARN, flow/csp-warn",
            "STRICT, flow/csp-strict" })
    void contentSecurityPolicyMode_modeReported(ContentSecurityPolicyMode mode,
            String expectedKey) {
        UsageStatistics.resetEntries();
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setContentSecurityPolicyMode(mode);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false);

        service.init(new MockInstantiator());

        assertEquals(List.of(expectedKey),
                getUsageStatisticsNames().stream()
                        .filter(name -> name.startsWith("flow/csp-")).toList(),
                "Only the configured CSP mode should be reported");
    }

    @Test
    void classPath_classPathReported() {
        UsageStatistics.resetEntries();
        MockVaadinServletService service = new MockVaadinServletService();

        service.init(new MockInstantiator());

        assertTrue(getUsageStatisticsNames().contains("flow/class-path"));
        assertFalse(getUsageStatisticsNames().contains("flow/module-path"));
    }

    @Test
    void namedModule_modulePathReported() {
        UsageStatistics.resetEntries();
        assertFalse(getUsageStatisticsNames().contains("flow/module-path"));

        // java.base stands in for Flow loaded as a named module
        UsageStatisticsCollector
                .addModulePathUsageStatistics(Object.class.getModule());

        assertTrue(getUsageStatisticsNames().contains("flow/module-path"));
        assertFalse(getUsageStatisticsNames().contains("flow/class-path"));
    }

    @Test
    void productionMode_noUsageStatisticsCollected() {
        UsageStatistics.resetEntries();
        List<String> defaultEntries = getUsageStatisticsNames();
        @Layout
        class AutoLayout extends Component implements RouterLayout {
        }

        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setProductionMode(true);
        configuration
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        configuration.setApplicationOrSystemProperty(
                InitParameters.SERVLET_PARAMETER_ENABLE_PNPM, "true");
        VaadinServiceInitListener initListener = event -> {
            ApplicationRouteRegistry.getInstance(event.getSource().getContext())
                    .setLayout(AutoLayout.class);
            RouteConfiguration.forApplicationScope()
                    .setAnnotatedRoute(AnnotatedTestView.class);
            RouteConfiguration.forApplicationScope().setRoute("kotlin",
                    KotlinTestView.class);
            AppShellRegistry.getInstance(event.getSource().getContext())
                    .setShell(ThemedAppShell.class);
        };
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false);

        service.init(new MockInstantiator(initListener));

        assertEquals(defaultEntries, getUsageStatisticsNames(),
                "Usage statistics should only be collected in development mode");
    }

    private static List<String> getUsageStatisticsNames() {
        return UsageStatistics.getEntries()
                .map(UsageStatistics.UsageEntry::getName).sorted().toList();
    }

    @Test
    void javaOnlyProject_kotlinNotReported() {
        UsageStatistics.resetEntries();

        VaadinServiceInitListener initListener = event -> RouteConfiguration
                .forApplicationScope()
                .setRoute("test", AnnotatedTestView.class);
        MockVaadinServletService service = new MockVaadinServletService();

        service.init(new MockInstantiator(initListener));

        assertFalse(
                UsageStatistics.getEntries()
                        .anyMatch(e -> "kotlin".equals(e.getName())),
                "Kotlin should not be reported for a project without Kotlin code");
    }

    @Test
    void kotlinView_kotlinReportedWithVersion() {
        UsageStatistics.resetEntries();

        VaadinServiceInitListener initListener = event -> RouteConfiguration
                .forApplicationScope().setRoute("kotlin", KotlinTestView.class);
        MockVaadinServletService service = new MockVaadinServletService();

        service.init(new MockInstantiator(initListener));

        UsageStatistics.UsageEntry kotlinEntry = UsageStatistics.getEntries()
                .filter(e -> "kotlin".equals(e.getName())).findFirst()
                .orElse(null);
        assertNotNull(kotlinEntry,
                "Kotlin should be reported for a project with a Kotlin view");
        // An entry with no version of its own reports the Flow version, so
        // this also verifies that the kotlin-stdlib version is resolved
        assertEquals(KotlinVersion.CURRENT.toString(), kotlinEntry.getVersion(),
                "Kotlin version should be reported along with the usage");
    }

    @Test
    void should_reported_routing_hybrid() {
        UsageStatistics.resetEntries();
        VaadinServiceInitListener initListener = event -> {
            RouteConfiguration.forApplicationScope().setRoute("test",
                    TestView.class);
        };
        UsageStatistics.markAsUsed(Constants.STATISTIC_ROUTING_CLIENT,
                Version.getFullVersion());
        MockInstantiator instantiator = new MockInstantiator(initListener);

        MockVaadinServletService service = new MockVaadinServletService();

        service.init(instantiator);

        assertTrue(UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_ROUTING_HYBRID.equals(e.getName())));
        assertFalse(UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_ROUTING_CLIENT.equals(e.getName())));
        assertFalse(UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_ROUTING_SERVER.equals(e.getName())));
        assertTrue(UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_HAS_FLOW_ROUTE.equals(e.getName())));
        assertFalse(UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_HAS_AUTO_LAYOUT.equals(e.getName())));
    }

    @Test
    void should_reported_auto_layout_server() {
        UsageStatistics.resetEntries();
        @Layout
        class AutoLayout extends Component implements RouterLayout {
        }
        VaadinServiceInitListener initListener = event -> {
            ApplicationRouteRegistry.getInstance(event.getSource().getContext())
                    .setLayout(AutoLayout.class);
            RouteConfiguration.forApplicationScope()
                    .setAnnotatedRoute(AnnotatedTestView.class);
        };
        MockVaadinServletService service = new MockVaadinServletService();
        runWithClientRoute("client-test", false, service, () -> {
            service.init(new MockInstantiator(initListener));

            assertTrue(UsageStatistics.getEntries()
                    .anyMatch(e -> Constants.STATISTIC_HAS_AUTO_LAYOUT
                            .equals(e.getName())));
            assertTrue(UsageStatistics.getEntries().anyMatch(
                    e -> Constants.STATISTIC_HAS_SERVER_ROUTE_WITH_AUTO_LAYOUT
                            .equals(e.getName())));
            assertFalse(UsageStatistics.getEntries().anyMatch(
                    e -> Constants.STATISTIC_HAS_CLIENT_ROUTE_WITH_AUTO_LAYOUT
                            .equals(e.getName())));
        });
    }

    @Test
    void should_reported_auto_layout_client() {
        UsageStatistics.resetEntries();
        @Layout
        class AutoLayout extends Component implements RouterLayout {
        }
        VaadinServiceInitListener initListener = event -> {
            ApplicationRouteRegistry.getInstance(event.getSource().getContext())
                    .setLayout(AutoLayout.class);
        };
        MockVaadinServletService service = new MockVaadinServletService();
        runWithClientRoute("test", true, service, () -> {
            service.init(new MockInstantiator(initListener));

            assertTrue(UsageStatistics.getEntries()
                    .anyMatch(e -> Constants.STATISTIC_HAS_AUTO_LAYOUT
                            .equals(e.getName())));
            assertFalse(UsageStatistics.getEntries().anyMatch(
                    e -> Constants.STATISTIC_HAS_SERVER_ROUTE_WITH_AUTO_LAYOUT
                            .equals(e.getName())));
            assertTrue(UsageStatistics.getEntries().anyMatch(
                    e -> Constants.STATISTIC_HAS_CLIENT_ROUTE_WITH_AUTO_LAYOUT
                            .equals(e.getName())));
        });
    }

    @Test
    void should_reported_auto_layout_routes_not_used() {
        UsageStatistics.resetEntries();
        @Route(value = "not-in-auto-layout")
        @Tag("div")
        class LayoutTestView extends Component {
        }
        @Layout("layout")
        class AutoLayout extends Component implements RouterLayout {
        }
        VaadinServiceInitListener initListener = event -> {
            ApplicationRouteRegistry.getInstance(event.getSource().getContext())
                    .setLayout(AutoLayout.class);
            RouteConfiguration.forApplicationScope()
                    .setAnnotatedRoute(OptOutAutoLayoutTestView.class);
            RouteConfiguration.forApplicationScope()
                    .setAnnotatedRoute(LayoutTestView.class);
        };
        MockVaadinServletService service = new MockVaadinServletService();
        runWithClientRoute("test", false, service, () -> {
            service.init(new MockInstantiator(initListener));

            assertTrue(UsageStatistics.getEntries()
                    .anyMatch(e -> Constants.STATISTIC_HAS_AUTO_LAYOUT
                            .equals(e.getName())));
            assertFalse(UsageStatistics.getEntries().anyMatch(
                    e -> Constants.STATISTIC_HAS_SERVER_ROUTE_WITH_AUTO_LAYOUT
                            .equals(e.getName())));
            assertFalse(UsageStatistics.getEntries().anyMatch(
                    e -> Constants.STATISTIC_HAS_CLIENT_ROUTE_WITH_AUTO_LAYOUT
                            .equals(e.getName())));
        });
    }

    private void runWithClientRoute(String route, boolean flowLayout,
            MockVaadinServletService service, Runnable runnable) {
        try (MockedStatic<MenuRegistry> menuRegistry = mockStatic(
                MenuRegistry.class)) {
            menuRegistry
                    .when(() -> MenuRegistry.collectClientMenuItems(false,
                            service.getDeploymentConfiguration()))
                    .thenReturn(createClientRoutesMap(route, flowLayout));
            runnable.run();
        }
    }

    private static Map<String, AvailableViewInfo> createClientRoutesMap(
            String route, boolean flowLayout) {
        Map<String, AvailableViewInfo> clientViews = new HashMap<>();
        clientViews.put(route, new AvailableViewInfo(route, null, false, route,
                false, false, null, null, null, flowLayout, null));
        return clientViews;
    }

    @Test
    void testFireSessionDestroy() {
        VaadinService service = createService();

        TestSessionDestroyListener listener = new TestSessionDestroyListener();

        service.addSessionDestroyListener(listener);

        MockVaadinSession vaadinSession = new MockVaadinSession(service);
        service.fireSessionDestroy(vaadinSession);
        assertEquals(1, vaadinSession.getCloseCount(),
                "'fireSessionDestroy' method doesn't call 'close' for the session");

        vaadinSession.valueUnbound(mock(HttpSessionBindingEvent.class));

        assertEquals(1, vaadinSession.getCloseCount(),
                "'fireSessionDestroy' method may not call 'close' "
                        + "method for closing session");

        assertEquals(1, listener.callCount,
                "SessionDestroyListeners not called exactly once");
    }

    @Test
    void testSessionDestroyListenerCalled_whenAnotherListenerThrows() {
        VaadinService service = createService();

        ThrowingSessionDestroyListener throwingListener = new ThrowingSessionDestroyListener();
        TestSessionDestroyListener listener = new TestSessionDestroyListener();

        service.addSessionDestroyListener(throwingListener);
        service.addSessionDestroyListener(listener);

        final AtomicInteger errorCount = new AtomicInteger();
        MockVaadinSession vaadinSession = new MockVaadinSession(service);
        vaadinSession.lock();
        vaadinSession.setErrorHandler(e -> errorCount.getAndIncrement());
        vaadinSession.unlock();
        service.fireSessionDestroy(vaadinSession);

        assertEquals(1, errorCount.get(),
                "ErrorHandler not called exactly once");

        assertEquals(1, listener.callCount,
                "SessionDestroyListener not called exactly once");
    }

    @Test
    void testSessionDestroyListenerCalled_andOtherUiDetachCalled_whenUiClosingThrows() {
        VaadinService service = createService();

        TestSessionDestroyListener listener = new TestSessionDestroyListener();

        service.addSessionDestroyListener(listener);

        final AtomicBoolean secondUiDetached = new AtomicBoolean();
        List<UI> uis = new ArrayList<>();
        MockVaadinSession vaadinSession = new MockVaadinSession(service) {
            @Override
            public Collection<UI> getUIs() {
                return uis;
            }
        };
        vaadinSession.lock();
        UI throwingUI = new UI() {
            @Override
            protected void onDetach(DetachEvent detachEvent) {
                throw new RuntimeException();
            }

            @Override
            public VaadinSession getSession() {
                return vaadinSession;
            }
        };

        throwingUI.getInternals().setSession(vaadinSession);
        uis.add(throwingUI);

        UI detachingUI = new UI() {
            @Override
            protected void onDetach(DetachEvent detachEvent) {
                secondUiDetached.set(true);
            }

            @Override
            public VaadinSession getSession() {
                return vaadinSession;
            }
        };
        detachingUI.getInternals().setSession(vaadinSession);
        uis.add(detachingUI);

        vaadinSession.unlock();

        service.fireSessionDestroy(vaadinSession);

        assertTrue(secondUiDetached.get(),
                "Second UI detach not called properly");

        assertEquals(1, listener.callCount,
                "SessionDestroyListener not called exactly once");
    }

    @Test
    void testServiceDestroyListenerCalled_whenAnotherListenerThrows() {
        VaadinService service = createService();

        ThrowingServiceDestroyListener throwingListener = new ThrowingServiceDestroyListener();
        TestServiceDestroyListener listener = new TestServiceDestroyListener();

        service.addServiceDestroyListener(throwingListener);
        service.addServiceDestroyListener(listener);

        assertThrows(RuntimeException.class, service::destroy);

        assertEquals(1, listener.callCount,
                "ServiceDestroyListener not called exactly once");
    }

    @Test
    void captionIsSetToACriticalNotification() {
        String notification = createCriticalNotification("foobar", "message",
                "details", "url");

        assertThat(notification, containsString("\"caption\":\"foobar\""));
    }

    @Test
    void nullCaptionIsSetToACriticalNotification() {
        String notification = createCriticalNotification(null, "message",
                "details", "url");

        assertThat(notification, containsString("\"caption\":null"));
    }

    @Test
    void messageWithDetailsIsSetToACriticalNotification() {
        String notification = createCriticalNotification("caption", "foo",
                "bar", "url");

        assertThat(notification, containsString("\"details\":\"bar\""));
    }

    @Test
    void nullMessageSentAsNullInACriticalNotification() {
        String notification = createCriticalNotification("caption", null,
                "foobar", "url");

        assertThat(notification, containsString("\"message\":null"));
    }

    @Test
    void nullMessageIsSetToACriticalNotification() {
        String notification = createCriticalNotification("caption", null, null,
                "url");

        assertThat(notification, containsString("\"message\":null"));
    }

    @Test
    void messageSetToACriticalNotification() {
        String notification = createCriticalNotification("caption", "foobar",
                null, "url");

        assertThat(notification, containsString("\"message\":\"foobar\""));
    }

    @Test
    void urlIsSetToACriticalNotification() {
        String notification = createCriticalNotification("caption", "message",
                "details", "foobar");

        assertThat(notification, containsString("\"url\":\"foobar\""));
    }

    @Test
    void nullUrlIsSetToACriticalNotification() {
        String notification = createCriticalNotification("caption", "message",
                "details", null);

        assertThat(notification, containsString("\"url\":null"));
    }

    @Test
    void serviceContainsStreamRequestHandler()
            throws ServiceException, ServletException {
        ServletConfig servletConfig = new MockServletConfig();
        Lookup lookup = mock(Lookup.class);
        servletConfig.getServletContext().setAttribute(Lookup.class.getName(),
                lookup);
        StaticFileHandlerFactory factory = mock(StaticFileHandlerFactory.class);
        when(lookup.lookup(StaticFileHandlerFactory.class)).thenReturn(factory);
        VaadinServlet servlet = new VaadinServlet() {
            @Override
            protected DeploymentConfiguration createDeploymentConfiguration() {
                return new MockDeploymentConfiguration();
            }
        };
        servlet.init(servletConfig);
        VaadinService service = servlet.getService();
        assertTrue(service.createRequestHandlers().stream()
                .filter(StreamRequestHandler.class::isInstance).findAny()
                .isPresent());
    }

    @Test
    void currentInstancesAfterPendingAccessTasks() {
        VaadinService service = createService();

        MockVaadinSession session = new MockVaadinSession(service);
        session.lock();
        service.accessSession(session, () -> {
            CurrentInstance.set(String.class, "Set in task");
        });

        CurrentInstance.set(String.class, "Original value");
        service.runPendingAccessTasks(session);
        assertEquals("Original value", CurrentInstance.get(String.class),
                "Original CurrentInstance should be set after the task has been run");
    }

    @Test
    void testServiceInitListener_accessApplicationRouteRegistry_registryAvailable() {

        VaadinServiceInitListener initListener = event -> {
            assertNotNull(VaadinService.getCurrent(),
                    "service init should have set thread local");

            Router router = event.getSource().getRouter();
            assertNotNull(router, "Router should be initialized");

            assertNotNull(router.getRegistry(),
                    "registry should be initialized");

            RouteConfiguration.forApplicationScope().setRoute("test",
                    TestView.class);
        };
        MockInstantiator instantiator = new MockInstantiator(initListener);

        MockVaadinServletService service = new MockVaadinServletService();

        service.init(instantiator);

        // the following will allow the route configuration call to work
        VaadinService.setCurrent(service);
        List<RouteData> availableRoutes = RouteConfiguration
                .forApplicationScope().getAvailableRoutes();
        VaadinService.setCurrent(null);

        assertEquals(1, availableRoutes.size());
        assertEquals("test", availableRoutes.get(0).getTemplate());
    }

    @Test
    void dependencyFilterOrder_bundeFiltersAfterApplicationFilters() {
        DependencyFilter applicationFilter = (dependencies,
                service) -> dependencies;

        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();

        // Service that pretends to have a proper bundle
        MockVaadinServletService service = new MockVaadinServletService(
                configuration);

        service.init(new MockInstantiator(evt -> {
            evt.addDependencyFilter(applicationFilter);
        }));

        List<DependencyFilter> filters = new ArrayList<>();
        service.getDependencyFilters().forEach(filters::add);

        assertEquals(1, filters.size());

        assertSame(applicationFilter, filters.get(0));
    }

    @Test
    void loadInstantiators_instantiatorIsLoadedUsingFactoryFromLookup()
            throws ServiceException {
        MockVaadinServletService service = createService();

        Lookup lookup = service.getLookup();

        InstantiatorFactory factory = createInstantiatorFactory();

        when(lookup.lookupAll(InstantiatorFactory.class))
                .thenReturn(Collections.singletonList(factory));

        Optional<Instantiator> loadedInstantiator = service.loadInstantiators();

        Instantiator instantiator = factory.createInstantitor(null);

        assertSame(instantiator, loadedInstantiator.get());
    }

    @Test
    void loadInstantiators_twoFactoriesInLookup_throws()
            throws ServiceException {
        MockVaadinServletService service = createService();

        Lookup lookup = service.getLookup();

        InstantiatorFactory factory1 = createInstantiatorFactory();
        InstantiatorFactory factory2 = createInstantiatorFactory();

        when(lookup.lookupAll(InstantiatorFactory.class))
                .thenReturn(Arrays.asList(factory1, factory2));

        assertThrows(ServiceException.class, service::loadInstantiators);
    }

    @Test
    void createRequestHandlers_webComponentHandlersAreInList_pwaHandlerIsSessionless()
            throws ServiceException {
        TestVaadinService service = mock(TestVaadinService.class);
        I18NProvider i18NProvider = mock(DefaultI18NProvider.class);
        Instantiator instantiator = mock(Instantiator.class);
        when(instantiator.getI18NProvider()).thenReturn(i18NProvider);
        when(service.getInstantiator()).thenReturn(instantiator);
        doCallRealMethod().when(service).createRequestHandlers();
        doCallRealMethod().when(service).createSessionlessRequestHandlers();

        List<RequestHandler> handlers = service.createRequestHandlers();
        Set<?> set = handlers.stream().map(Object::getClass)
                .collect(Collectors.toSet());
        assertTrue(set.contains(WebComponentBootstrapHandler.class));
        assertFalse(set.contains(PwaHandler.class));
        Set<?> sessionless = service.createSessionlessRequestHandlers().stream()
                .map(Object::getClass).collect(Collectors.toSet());
        assertEquals(
                Set.of(WebComponentProvider.class,
                        TranslationFileRequestHandler.class, PwaHandler.class),
                sessionless);
    }

    @Test
    void fireSessionDestroy_sessionStateIsSetToClosed() {
        VaadinService service = createService();

        AtomicReference<VaadinSessionState> stateRef = new AtomicReference<>();
        MockVaadinSession vaadinSession = new MockVaadinSession(service) {
            @Override
            protected void setState(VaadinSessionState state) {
                stateRef.set(state);
            }
        };

        service.fireSessionDestroy(vaadinSession);

        assertEquals(VaadinSessionState.CLOSED, stateRef.get());
    }

    @Test
    void removeFromHttpSession_setExplicitSessionCloseAttribute()
            throws ServiceException {
        WrappedSession httpSession = mock(WrappedSession.class);
        VaadinSession session = mock(VaadinSession.class);
        VaadinService service = new MockVaadinServletService() {

            @Override
            protected VaadinSession readFromHttpSession(
                    WrappedSession wrappedSession) {
                return session;
            }
        };

        service.init();

        service.removeFromHttpSession(httpSession);

        assertTrue(session.sessionClosedExplicitly);
    }

    @Test
    void reinitializeSession_setVaadinSessionAttriuteWithLock() {
        VaadinRequest request = mock(VaadinRequest.class);

        VaadinSession vaadinSession = mock(VaadinSession.class);
        VaadinSession newVaadinSession = mock(VaadinSession.class);

        WrappedSession session = mockSession(request, vaadinSession, "foo");

        doAnswer(invocation -> {
            mockSession(request, newVaadinSession, "bar");
            return null;
        }).when(session).invalidate();

        VaadinService.reinitializeSession(request);

        verify(vaadinSession, times(2)).lock();
        verify(vaadinSession).setAttribute(
                VaadinService.PRESERVE_UNBOUND_SESSION_ATTRIBUTE, Boolean.TRUE);
        verify(vaadinSession).setAttribute(
                VaadinService.PRESERVE_UNBOUND_SESSION_ATTRIBUTE, null);
        verify(vaadinSession, times(2)).unlock();
    }

    @Test
    void getExecutor_getsDefaultVaadinExecutor() throws InterruptedException {
        VaadinService service = createService();
        Executor executor = service.getExecutor();
        AtomicReference<String> threadName = new AtomicReference<>();
        assertNotNull(executor);
        CountDownLatch latch = new CountDownLatch(1);
        executor.execute(() -> {
            threadName.set(Thread.currentThread().getName());
            latch.countDown();
        });
        latch.await();
        assertNotNull(threadName.get(), "Task has not been not executed");
        assertTrue(threadName.get().startsWith("VaadinTaskExecutor-"),
                "Task was not executed by Vaadin default executor");
    }

    @Test
    void serviceDestroy_defaultExecutor_executorStopped() {
        VaadinService service = createService();
        Executor executor = service.getExecutor();
        assertTrue(executor instanceof ExecutorService,
                "Expected the default executor to be an ExecutorService instance");
        assertFalse(((ExecutorService) executor).isShutdown(),
                "Expected executor service to be started");
        service.destroy();
        assertTrue(((ExecutorService) executor).isShutdown(),
                "Expected executor service to be stopped");
    }

    @Test
    void getExecutor_customExecutorProvided_getsCustomExecutor()
            throws InterruptedException {
        AtomicBoolean taskSubmitted = new AtomicBoolean(false);
        Executor executor = command -> {
            taskSubmitted.set(true);
            command.run();
        };
        VaadinServiceInitListener initListener = event -> {
            event.setExecutor(executor);
        };
        CountDownLatch latch = new CountDownLatch(1);
        MockInstantiator instantiator = new MockInstantiator(initListener);
        MockVaadinServletService service = new MockVaadinServletService(false);
        service.init(instantiator);
        assertSame(executor, service.getExecutor(),
                "Expected VaadinService to return the custom executor");
        service.getExecutor().execute(latch::countDown);
        latch.await();
        assertTrue(taskSubmitted.get(),
                "Task should have been submitted to the custom executor");
    }

    @Test
    void serviceDestroy_customExecutorProvided_executorNotStopped() {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        VaadinServiceInitListener initListener = event -> {
            event.setExecutor(executor);
        };
        MockInstantiator instantiator = new MockInstantiator(initListener);
        MockVaadinServletService service = new MockVaadinServletService(false);
        service.init(instantiator);

        assertSame(executor, service.getExecutor(),
                "Expected VaadinService to return the custom executor");

        service.destroy();
        assertFalse(executor.isShutdown(),
                "Expected custom executor not to be stopped");

    }

    @Test
    void getExecutor_nullExecutorProvided_resetsToDefaultVaadinExecutor() {
        Executor executor = command -> {
        };
        VaadinServiceInitListener setExecutorInitListener = event -> {
            event.setExecutor(executor);
        };
        VaadinServiceInitListener resetExecutorInitListener = event -> {
            event.setExecutor(null);
        };
        MockInstantiator instantiator = new MockInstantiator(
                setExecutorInitListener, resetExecutorInitListener);
        MockVaadinServletService service = new MockVaadinServletService(false);
        service.init(instantiator);
        assertNotSame(executor, service.getExecutor(),
                "Custom executor should not be used");
    }

    @Test
    void init_nullExecutor_throws() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> {
            // init method is called by the mock service constructor
            new MockVaadinServletService() {
                @Override
                protected Executor createDefaultExecutor() {
                    return null;
                }
            };
        });
        if (error.getCause() instanceof ServiceException serviceException) {
            assertTrue(
                    serviceException.getMessage()
                            .contains("Unable to create the default Executor"),
                    "Expected VaadinService initialization to fail with null executor");
        } else {
            fail("Expected ServiceException to be thrown");
        }
    }

    private WrappedSession mockSession(VaadinRequest request,
            VaadinSession vaadinSession, String attributeName) {
        WrappedSession session = mock(WrappedSession.class);
        when(request.getWrappedSession()).thenReturn(session);

        when(session.getAttributeNames())
                .thenReturn(Collections.singleton(attributeName));

        when(session.getAttribute(attributeName)).thenReturn(vaadinSession);

        VaadinService service = mock(VaadinService.class);

        when(vaadinSession.getService()).thenReturn(service);
        return session;
    }

    @Test
    void whenInitialized_registeredBeforeInit_runsWhenInitCompletes()
            throws InterruptedException {
        MockVaadinServletService service = new MockVaadinServletService(false);

        AtomicReference<Boolean> ready = new AtomicReference<>();
        AtomicReference<VaadinService> currentService = new AtomicReference<>();
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(1);
        service.whenInitialized(serviceReady -> {
            ready.set(serviceReady);
            currentService.set(VaadinService.getCurrent());
            runs.incrementAndGet();
            done.countDown();
        });
        assertEquals(0, runs.get(),
                "Action should not run before init() has been called");

        service.init();
        awaitAction(done);

        assertEquals(1, runs.get(), "Action should run once init() completes");
        assertTrue(ready.get(),
                "Action should be told the service is ready after a successful init()");
        assertSame(service, currentService.get(),
                "Action should run with the service as the current one");
    }

    @Test
    void whenInitialized_actionThrows_initSucceedsAndOtherActionsRun()
            throws InterruptedException {
        MockVaadinServletService service = new MockVaadinServletService(false);

        AtomicInteger runs = new AtomicInteger();
        service.whenInitialized(serviceReady -> {
            throw new RuntimeException("intentional failure");
        });
        CountDownLatch done = new CountDownLatch(1);
        service.whenInitialized(serviceReady -> {
            runs.incrementAndGet();
            done.countDown();
        });

        service.init();
        awaitAction(done);

        assertTrue(service.isInitialized(),
                "A failing action should not prevent the service from being initialized");
        assertEquals(1, runs.get(),
                "A failing action should not prevent other actions from running");
    }

    @Test
    void whenInitialized_executorThrowsUndeclaredCheckedException_actionStillRuns()
            throws InterruptedException {
        // Application code can throw a checked exception it does not declare
        AtomicBoolean executorUsed = new AtomicBoolean();
        Executor executor = command -> {
            executorUsed.set(true);
            throw TestUtil.sneakyThrow(new IOException("executor failed"));
        };
        VaadinServiceInitListener initListener = event -> event
                .setExecutor(executor);
        MockVaadinServletService service = new MockVaadinServletService(false);

        CountDownLatch done = new CountDownLatch(1);
        service.whenInitialized(serviceReady -> done.countDown());
        service.init(new MockInstantiator(initListener));

        awaitAction(done);
        assertTrue(executorUsed.get(),
                "The action should have been handed to the executor first");
    }

    @Test
    void whenInitialized_initFailed_runsWithTheFailure()
            throws InterruptedException {
        MockVaadinServletService service = new MockVaadinServletService(false) {
            @Override
            protected Instantiator createInstantiator()
                    throws ServiceException {
                throw new ServiceException("intentional failure");
            }
        };

        AtomicReference<Boolean> ready = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        service.whenInitialized(serviceReady -> {
            ready.set(serviceReady);
            done.countDown();
        });
        assertThrows(RuntimeException.class, service::init);
        awaitAction(done);

        assertFalse(ready.get(),
                "Action should be told the service is not ready when init() fails");
        assertFalse(service.isInitialized(),
                "A service whose init() failed should not report itself as initialized");
    }

    /**
     * Waits for the latch an action registered through
     * {@link VaadinService#whenInitialized(java.util.function.Consumer)} counts
     * down. Actions run on the service executor, independently of each other,
     * so each one has to be waited for on its own.
     */
    private void awaitAction(CountDownLatch done) throws InterruptedException {
        assertTrue(done.await(10, TimeUnit.SECONDS),
                "An action registered to run once the service is initialized should have run");
    }

    @Test
    void closeAbandonedUIs_allUIsMissedHeartbeats_uisDetachedAndSessionDestroyedWithoutRequest()
            throws InterruptedException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setCloseSessionsWhenUIsClosed(
                SessionCloseTrigger.HEARTBEAT_TIMEOUT);
        configuration.setHeartbeatInterval(1);
        SessionClosingService service = new SessionClosingService(configuration,
                true);
        try {
            MockVaadinSession session = createSessionServedByRequest(service);
            List<Throwable> errors = Collections
                    .synchronizedList(new ArrayList<>());
            CountDownLatch detached = new CountDownLatch(2);
            CountDownLatch destroyed = new CountDownLatch(1);
            service.addSessionDestroyListener(event -> destroyed.countDown());
            List<String> detachContexts = Collections
                    .synchronizedList(new ArrayList<>());
            session.lock();
            try {
                session.setErrorHandler(
                        event -> errors.add(event.getThrowable()));
                List<UI> uis = List.of(addUI(session), addUI(session));
                // The end of the last request this session gets
                service.cleanupSession(session);
                for (UI ui : uis) {
                    ui.addDetachListener(event -> {
                        detachContexts.add((UI.getCurrent() == ui) + ","
                                + (VaadinSession.getCurrent() == session) + ","
                                + (VaadinRequest.getCurrent() == null));
                        detached.countDown();
                    });
                    ui.getInternals().setLastHeartbeatTimestamp(
                            System.currentTimeMillis() - 10_000);
                }
            } finally {
                session.unlock();
                CurrentInstance.clearAll();
            }

            assertTrue(detached.await(10, TimeUnit.SECONDS),
                    "UIs that missed their heartbeats should be detached without waiting for a request, errors: "
                            + errors);
            assertEquals(List.of(), errors);
            assertEquals(List.of("true,true,true", "true,true,true"),
                    detachContexts);
            Runnable closeCheck = service.closeChecks.poll(10,
                    TimeUnit.SECONDS);
            assertNotNull(closeCheck,
                    "Closing the session should be scheduled once its UIs are gone");
            assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
            closeCheck.run();
            assertEquals(0, destroyed.getCount());
            assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
            verify(session.getSession())
                    .removeAttribute(service.getSessionAttributeName());
        } finally {
            service.destroy();
        }
    }

    @Test
    void closeAbandonedUIs_oneUIStillSendsHeartbeats_nothingClosedUntilItStops() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        List<UI> detached = new ArrayList<>();
        UI alive;
        session.lock();
        try {
            alive = addUI(session);
            UI abandoned = addUI(session);
            alive.addDetachListener(event -> detached.add(alive));
            abandoned.addDetachListener(event -> detached.add(abandoned));
            // The end of the last request so far
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        service.closeAbandonedUIs();
        assertEquals(List.of(), detached);
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));

        session.lock();
        try {
            alive.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
        }
        service.closeAbandonedUIs();
        assertEquals(2, detached.size());
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void destroy_abandonedUIOfServedSession_staysAttached()
            throws InterruptedException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setHeartbeatInterval(1);
        configuration.setCloseSessionsWhenUIsClosed(
                SessionCloseTrigger.HEARTBEAT_TIMEOUT);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false);
        // An executor that destroy() does not shut down, as an application
        // can provide
        CountDownLatch scheduledCleanupRan = new CountDownLatch(1);
        service.init(new MockInstantiator(event -> event.setExecutor(task -> {
            task.run();
            scheduledCleanupRan.countDown();
        })));
        MockVaadinSession session = createSessionServedByRequest(service);
        AtomicInteger detachCount = new AtomicInteger();

        service.destroy();
        // A request that ends while the service shuts down
        session.lock();
        try {
            UI abandoned = addUI(session);
            abandoned.addDetachListener(event -> detachCount.incrementAndGet());
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        // The cleanup scheduled before destroy() still fires
        assertTrue(scheduledCleanupRan.await(10, TimeUnit.SECONDS));

        assertEquals(0, detachCount.get());
    }

    @Test
    void closeAbandonedUIs_abandonedUIHasActiveTransfer_sessionClosedByCheckAfterTransferEnds() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        UI abandoned;
        Registration transfer;
        session.lock();
        try {
            abandoned = addUI(session);
            service.cleanupSession(session);
            transfer = abandoned.getInternals()
                    .registerActiveTransfer(mock(ActiveTransfer.class));
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        service.closeAbandonedUIs();

        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        session.lock();
        try {
            assertEquals(List.of(abandoned), List.copyOf(session.getUIs()));
            // The end of the request that served the last of the transfer
            transfer.remove();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        // The session is only closed once its delay has passed
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void cleanupSession_requestRemovesLastAbandonedUI_sessionClosedByLaterCheck() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            UI abandoned = addUI(session);
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);

            // A request, such as a download, that is not from the UI
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        // The session is only closed once its delay has passed
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void closeAbandonedUIs_uiKeptForTransferByRequestThenOtherUIAbandoned_sessionClosedByCheckAfterTransferEnds() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        UI other;
        Registration transfer;
        session.lock();
        try {
            UI uploading = addUI(session);
            other = addUI(session);
            transfer = uploading.getInternals()
                    .registerActiveTransfer(mock(ActiveTransfer.class));
            uploading.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
            // A request from the other tab closes the uploading one, which
            // stays for its transfer
            service.cleanupSession(session);
            other.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.closeAbandonedUIs();

        session.lock();
        try {
            transfer.remove();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        // The session is only closed once its delay has passed
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void cleanupSession_newUIClosedByApplicationAfterSessionEmptied_sessionStaysOpen() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            UI abandoned = addUI(session);
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
            service.cleanupSession(session);
            // A request whose new UI the application closes right away
            addUI(session).close();
            service.cleanupSession(session);
            assertTrue(session.getUIs().isEmpty());
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.closeAbandonedUIs();
        service.runCloseChecks();

        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
    }

    @Test
    void cleanupSession_requestWithoutUIAfterSessionEmptied_waitRestarts() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            UI abandoned = addUI(session);
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        Runnable firstCheck = service.closeChecks.remove();
        // A page request that has not created its UI yet
        session.lock();
        try {
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        firstCheck.run();
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void cleanupSession_sessionWithoutUIs_sessionStaysOpen() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.closeAbandonedUIs();
        service.runCloseChecks();

        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
    }

    @Test
    void closeAbandonedUIs_userReturnsBeforeTransferEnds_sessionStaysOpenAfterLastUIRemoved() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        Registration transfer;
        session.lock();
        try {
            UI abandoned = addUI(session);
            service.cleanupSession(session);
            transfer = abandoned.getInternals()
                    .registerActiveTransfer(mock(ActiveTransfer.class));
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.closeAbandonedUIs();

        UI returned;
        session.lock();
        try {
            returned = addUI(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.closeAbandonedUIs();

        session.lock();
        try {
            transfer.remove();
            service.cleanupSession(session);
            // The returning user's tab is closed with a working close notice
            returned.close();
            service.cleanupSession(session);
            assertTrue(session.getUIs().isEmpty());
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.closeAbandonedUIs();
        service.runCloseChecks();

        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
    }

    @Test
    void closeAbandonedUIs_uiClosedByApplication_uiRemovedAndSessionStaysOpen() {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            UI closed = addUI(session);
            service.cleanupSession(session);
            closed.close();
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        service.closeAbandonedUIs();
        service.runCloseChecks();

        session.lock();
        try {
            assertTrue(session.getUIs().isEmpty());
            assertEquals(VaadinSessionState.OPEN, session.getState());
        } finally {
            session.unlock();
        }
    }

    @Test
    void cleanupSession_triggerAlways_sessionClosedAfterDelayUnlessUIComesBack() {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.ALWAYS);
        MockVaadinSession session = createSessionServedByRequest(service);
        UI reloaded;
        session.lock();
        try {
            UI ui = addUI(session);
            service.cleanupSession(session);
            // The page is reloaded: the old tab sends its close notice
            ui.close();
            service.cleanupSession(session);
            // The reloaded page creates its UI before the delay has passed
            reloaded = addUI(session);
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.runCloseChecks();
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));

        session.lock();
        try {
            // The application closes the last UI
            reloaded.close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
        assertEquals(List.of(60, 60), service.closeCheckDelays);
    }

    @Test
    void closeSessionCheck_leftOverFromBeforeNewUI_doesNotCloseSessionEarly() {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.ALWAYS);
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            addUI(session).close();
            service.cleanupSession(session);
            UI reloaded = addUI(session);
            service.cleanupSession(session);
            reloaded.close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        // The check scheduled when the first UI was closed
        service.closeChecks.remove().run();
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void closeSessionCheck_delayBelowMinimum_minimumUsed() {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setCloseSessionsWhenUIsClosed(SessionCloseTrigger.ALWAYS);
        configuration.setCloseSessionsWhenUIsClosedDelay(1);
        SessionClosingService service = new SessionClosingService(configuration,
                true);
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            addUI(session).close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        assertEquals(List.of(5), service.closeCheckDelays);
    }

    @Test
    void cleanupSession_sessionEmptiedAgainWhileWaiting_oneCheckWaitsOnceMore() {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.ALWAYS);
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            addUI(session).close();
            service.cleanupSession(session);
            // A new UI comes and goes before the next request ends
            addUI(session).close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        assertEquals(1, service.closeChecks.size());

        service.closeChecks.remove().run();
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
        service.runCloseChecks();
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void closeSessionCheck_executorRejectsOnce_sessionStillClosed()
            throws InterruptedException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setCloseSessionsWhenUIsClosed(SessionCloseTrigger.ALWAYS);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false) {
            @Override
            void scheduleSessionCloseCheck(Runnable check, int delaySeconds) {
                // The real scheduling, without waiting for the delay
                super.scheduleSessionCloseCheck(check, 0);
            }
        };
        AtomicBoolean reject = new AtomicBoolean();
        AtomicBoolean rejected = new AtomicBoolean();
        service.init(new MockInstantiator(event -> event.setExecutor(task -> {
            if (reject.compareAndSet(true, false)) {
                rejected.set(true);
                throw new RejectedExecutionException("Queue full");
            }
            task.run();
        })));
        try {
            CountDownLatch destroyed = new CountDownLatch(1);
            service.addSessionDestroyListener(event -> destroyed.countDown());
            MockVaadinSession session = createSessionServedByRequest(service);
            session.lock();
            try {
                addUI(session).close();
                reject.set(true);
                service.cleanupSession(session);
            } finally {
                session.unlock();
                CurrentInstance.clearAll();
            }

            assertTrue(destroyed.await(10, TimeUnit.SECONDS),
                    "A rejected close check should be scheduled again");
            assertTrue(rejected.get());
        } finally {
            service.destroy();
        }
    }

    @Test
    void closeSessionCheck_lostCheck_replacedOnceOverdue() {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.ALWAYS);
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            addUI(session).close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        // An executor accepted the check but never ran it
        service.closeChecks.clear();

        service.closeAbandonedUIs();
        assertTrue(service.closeChecks.isEmpty(),
                "A check that is not overdue yet should not be replaced");

        service.timeOffset = TimeUnit.SECONDS.toMillis(121);
        service.closeAbandonedUIs();
        service.runCloseChecks();

        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void closeSessionCheck_serviceDestroyedMeanwhile_sessionStaysOpen() {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.ALWAYS);
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            addUI(session).close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        service.destroy();
        service.runCloseChecks();

        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
    }

    @Test
    @Timeout(10)
    void closeSessionCheck_sessionLockedByOtherThread_checkedAgainLater()
            throws InterruptedException {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.ALWAYS);
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            addUI(session).close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            session.getLockInstance().lock();
            try {
                locked.countDown();
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                session.getLockInstance().unlock();
            }
        });
        holder.start();
        try {
            assertTrue(locked.await(5, TimeUnit.SECONDS));
            service.runCloseChecks();
        } finally {
            release.countDown();
            holder.join();
        }
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));

        service.runCloseChecks();

        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void closeSessionCheck_requestQueuedForLock_checkedAgainLater()
            throws InterruptedException {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.ALWAYS);
        MockVaadinSession session = createSessionServedByRequest(service);
        session.lock();
        try {
            addUI(session).close();
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        ReentrantLock lock = (ReentrantLock) session.getLockInstance();
        Thread request = new Thread(() -> {
            lock.lock();
            lock.unlock();
        });
        // Holding the lock here keeps the request queued while the check
        // runs, and the lock is reentrant, so only the guard for queued
        // threads keeps the check from closing the session
        lock.lock();
        try {
            request.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!lock.hasQueuedThreads() && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertTrue(lock.hasQueuedThreads());
            service.runCloseChecks();
            assertEquals(VaadinSessionState.OPEN, session.getState());
        } finally {
            lock.unlock();
            request.join();
        }

        service.runCloseChecks();

        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void closeAbandonedUIs_closeIdleSessionsTimeoutExpired_uisClosedAndSessionDestroyed() {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setCloseSessionsWhenUIsClosed(
                SessionCloseTrigger.HEARTBEAT_TIMEOUT);
        configuration.setCloseIdleSessions(true);
        SessionClosingService service = new SessionClosingService(configuration,
                true);
        MockVaadinSession session = createSessionServedByRequest(service);
        when(session.getSession().getMaxInactiveInterval()).thenReturn(1800);
        AtomicInteger detachCount = new AtomicInteger();
        session.lock();
        try {
            UI abandoned = addUI(session);
            abandoned.addDetachListener(event -> detachCount.incrementAndGet());
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
            session.setLastRequestTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        service.closeAbandonedUIs();
        service.runCloseChecks();

        assertEquals(1, detachCount.get());
        assertEquals(VaadinSessionState.CLOSED, getStateLocked(session));
    }

    @Test
    void closeAbandonedUIs_uiAbandonedAfterFirstCleanup_laterCleanupClosesIt()
            throws InterruptedException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setHeartbeatInterval(1);
        configuration.setCloseSessionsWhenUIsClosed(
                SessionCloseTrigger.HEARTBEAT_TIMEOUT);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false);
        CountDownLatch firstCleanupDone = new CountDownLatch(1);
        service.init(new MockInstantiator(event -> event.setExecutor(task -> {
            task.run();
            firstCleanupDone.countDown();
        })));
        try {
            assertTrue(firstCleanupDone.await(10, TimeUnit.SECONDS));
            MockVaadinSession session = createSessionServedByRequest(service);
            CountDownLatch detached = new CountDownLatch(1);
            session.lock();
            try {
                UI abandoned = addUI(session);
                abandoned.addDetachListener(event -> detached.countDown());
                service.cleanupSession(session);
                abandoned.getInternals().setLastHeartbeatTimestamp(
                        System.currentTimeMillis() - 3_600_000);
            } finally {
                session.unlock();
                CurrentInstance.clearAll();
            }

            assertTrue(detached.await(10, TimeUnit.SECONDS),
                    "Cleanups should keep running after the first one");
        } finally {
            service.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, 0 })
    void init_heartbeatsDisabled_noCleanupScheduled(int heartbeatInterval)
            throws InterruptedException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setHeartbeatInterval(heartbeatInterval);
        configuration.setCloseSessionsWhenUIsClosed(
                SessionCloseTrigger.HEARTBEAT_TIMEOUT);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false);
        AtomicInteger executed = new AtomicInteger();
        CountDownLatch manyExecuted = new CountDownLatch(100);
        service.init(new MockInstantiator(event -> event.setExecutor(task -> {
            executed.incrementAndGet();
            manyExecuted.countDown();
            task.run();
        })));
        try {
            // A cleanup scheduled without a delay would reschedule itself
            // right away, over and over
            assertFalse(manyExecuted.await(1, TimeUnit.SECONDS),
                    "No cleanup should run while heartbeats are disabled, but the executor ran "
                            + executed.get() + " tasks");
        } finally {
            service.destroy();
        }
    }

    @Test
    void closeAbandonedUIs_executorRejectsOrFails_cleanupStillRuns()
            throws InterruptedException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setHeartbeatInterval(1);
        configuration.setCloseSessionsWhenUIsClosed(
                SessionCloseTrigger.HEARTBEAT_TIMEOUT);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false);
        AtomicInteger failures = new AtomicInteger();
        service.init(new MockInstantiator(event -> event.setExecutor(task -> {
            switch (failures.getAndIncrement()) {
            case 0 -> throw new RejectedExecutionException("Queue full");
            case 1 -> throw new IllegalStateException("Not initialized");
            default -> task.run();
            }
        })));
        try {
            MockVaadinSession session = createSessionServedByRequest(service);
            CountDownLatch detached = new CountDownLatch(1);
            session.lock();
            try {
                UI abandoned = addUI(session);
                abandoned.addDetachListener(event -> detached.countDown());
                service.cleanupSession(session);
                abandoned.getInternals().setLastHeartbeatTimestamp(
                        System.currentTimeMillis() - 3_600_000);
            } finally {
                session.unlock();
                CurrentInstance.clearAll();
            }

            assertTrue(detached.await(10, TimeUnit.SECONDS),
                    "Cleanups should continue after the executor rejected or failed one");
            assertTrue(failures.get() > 2);
        } finally {
            service.destroy();
        }
    }

    @Test
    void closeAbandonedUIs_triggerNever_sessionNotTrackedAndNotClosed() {
        SessionClosingService service = createServiceClosingSessions(
                SessionCloseTrigger.NEVER);
        MockVaadinSession session = createSessionServedByRequest(service);
        AtomicInteger detachCount = new AtomicInteger();
        session.lock();
        try {
            UI abandoned = addUI(session);
            abandoned.addDetachListener(event -> detachCount.incrementAndGet());
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }

        service.closeAbandonedUIs();

        assertEquals(0, detachCount.get());
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));

        // A later request removes the stale UI, which empties the session
        session.lock();
        try {
            service.cleanupSession(session);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        service.runCloseChecks();

        assertEquals(1, detachCount.get());
        assertTrue(service.closeCheckDelays.isEmpty(),
                "No session close should be scheduled with NEVER");
        assertEquals(VaadinSessionState.OPEN, getStateLocked(session));
    }

    @Test
    void init_triggerNever_noCleanupScheduled() throws InterruptedException {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setHeartbeatInterval(1);
        MockVaadinServletService service = new MockVaadinServletService(
                configuration, false);
        CountDownLatch executed = new CountDownLatch(1);
        service.init(new MockInstantiator(event -> event.setExecutor(task -> {
            executed.countDown();
            task.run();
        })));
        try {
            // A cleanup would run once a second
            assertFalse(executed.await(2500, TimeUnit.MILLISECONDS),
                    "No cleanup should run when sessions are not closed with their UIs");
        } finally {
            service.destroy();
        }
    }

    @Test
    void closeAbandonedUIs_sessionLockedByOtherThread_noUIDetached()
            throws InterruptedException {
        SessionClosingService service = createServiceClosingAbandonedSessions();
        MockVaadinSession session = createSessionServedByRequest(service);
        AtomicInteger detachCount = new AtomicInteger();
        session.lock();
        try {
            UI abandoned = addUI(session);
            abandoned.addDetachListener(event -> detachCount.incrementAndGet());
            service.cleanupSession(session);
            abandoned.getInternals().setLastHeartbeatTimestamp(
                    System.currentTimeMillis() - 3_600_000);
        } finally {
            session.unlock();
            CurrentInstance.clearAll();
        }
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> {
            session.getLockInstance().lock();
            try {
                locked.countDown();
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                session.getLockInstance().unlock();
            }
        });
        holder.start();
        try {
            assertTrue(locked.await(5, TimeUnit.SECONDS));

            service.closeAbandonedUIs();

            assertEquals(0, detachCount.get());
        } finally {
            release.countDown();
            holder.join();
        }
    }

    private static SessionClosingService createServiceClosingAbandonedSessions() {
        return createServiceClosingSessions(
                SessionCloseTrigger.HEARTBEAT_TIMEOUT);
    }

    private static SessionClosingService createServiceClosingSessions(
            SessionCloseTrigger trigger) {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setCloseSessionsWhenUIsClosed(trigger);
        return new SessionClosingService(configuration, true);
    }

    /**
     * Collects the checks that close a session once its delay has passed, so
     * that a test runs them instead of waiting.
     */
    private static class SessionClosingService
            extends MockVaadinServletService {

        private final BlockingQueue<Runnable> closeChecks = new LinkedBlockingQueue<>();

        private final List<Integer> closeCheckDelays = new CopyOnWriteArrayList<>();

        private volatile long timeOffset;

        private SessionClosingService(DeploymentConfiguration configuration,
                boolean init) {
            super(configuration, init);
        }

        @Override
        void scheduleSessionCloseCheck(Runnable check, int delaySeconds) {
            closeCheckDelays.add(delaySeconds);
            closeChecks.add(check);
        }

        @Override
        long getCloseCheckTime() {
            return super.getCloseCheckTime() + timeOffset;
        }

        private void runCloseChecks() {
            List<Runnable> checks = new ArrayList<>();
            closeChecks.drainTo(checks);
            checks.forEach(Runnable::run);
        }
    }

    private static MockVaadinSession createSessionServedByRequest(
            VaadinService service) {
        WrappedSession wrappedSession = mock(WrappedSession.class);
        when(wrappedSession.getId()).thenReturn("abandoned-session");
        MockVaadinSession session = new MockVaadinSession(service) {
            @Override
            public WrappedSession getSession() {
                return wrappedSession;
            }
        };
        when(wrappedSession.getAttribute(service.getServiceName() + ".lock"))
                .thenReturn(session.getLockInstance());
        return session;
    }

    private static VaadinSessionState getStateLocked(VaadinSession session) {
        session.lock();
        try {
            return session.getState();
        } finally {
            session.unlock();
        }
    }

    private static UI addUI(VaadinSession session) {
        UI ui = new UI();
        ui.getInternals().setSession(session);
        ui.doInit(mock(VaadinRequest.class), session.getNextUIid(), "app");
        session.addUI(ui);
        return ui;
    }

    private InstantiatorFactory createInstantiatorFactory() {
        InstantiatorFactory factory = mock(InstantiatorFactory.class);

        Instantiator instantiator = mock(Instantiator.class);
        when((factory.createInstantitor(any()))).thenReturn(instantiator);

        return factory;
    }

    private static MockVaadinServletService createService() {
        return new MockVaadinServletService();
    }
}
