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
package com.vaadin.flow.spring;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.core.type.classreading.MetadataReader;

import com.vaadin.base.devserver.hotswap.Hotswapper;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.DevModeHandler;
import com.vaadin.flow.internal.DevModeHandlerManager;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.ErrorParameter;
import com.vaadin.flow.router.HasErrorParameter;
import com.vaadin.flow.router.NotFoundException;
import com.vaadin.flow.router.RouteNotFoundError;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.VaadinServletContext;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.server.startup.ApplicationRouteRegistry;
import com.vaadin.flow.server.startup.ServletDeployer;
import com.vaadin.flow.spring.io.FilterableResourceResolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyCollection;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VaadinServletContextInitializerTest {

    @Mock
    private ApplicationContext applicationContext;

    @Mock
    private Environment environment;

    @Mock
    private ServletContext servletContext;

    @Mock
    private DeploymentConfiguration deploymentConfiguration;

    @Mock
    private Executor executor;

    @Mock
    private ApplicationConfiguration appConfig;

    @Mock
    private Lookup lookup;

    @Mock
    private DevModeHandlerManager devModeHandlerManager;

    private MockedStatic<AutoConfigurationPackages> autoConfigurationPackagesMock;

    private MockedStatic<ServletDeployer> servletDeployerMock;

    @BeforeEach
    void init() {
        MockitoAnnotations.openMocks(this);

        when(applicationContext.getBeansOfType(Executor.class))
                .thenReturn(Collections.singletonMap("foo", executor));

        autoConfigurationPackagesMock = mockStatic(
                AutoConfigurationPackages.class);
        servletDeployerMock = mockStatic(ServletDeployer.class);
    }

    @AfterEach
    void teardown() {
        autoConfigurationPackagesMock.close();
        autoConfigurationPackagesMock = null;
        servletDeployerMock.close();
        servletDeployerMock = null;
    }

    @Test
    void onStartup_devModeNotInitialized_devModeInitialized() throws Exception {
        initDefaultMocks();

        when(devModeHandlerManager.getDevModeHandler()).thenReturn(null);
        when(devModeHandlerManager.getHandlesTypes())
                .thenReturn(new Class<?>[0]);

        VaadinServletContextInitializer vaadinServletContextInitializer = getStubbedVaadinServletContextInitializer();

        // Simulate Spring context start only
        vaadinServletContextInitializer.onStartup(servletContext);

        // In our case, we want to check if Dev Mode has been started within
        // onStartup() call, that means DevModeInitializer.initDevModeHandler()
        // should have been called exactly one time.
        verify(devModeHandlerManager).initDevModeHandler(any(),
                any(VaadinContext.class));
    }

    @Test
    void onStartup_devModeAlreadyInitialized_devModeInitializationSkipped()
            throws Exception {
        initDefaultMocks();

        DevModeHandler devModeHandler = mock(DevModeHandler.class);
        when(devModeHandlerManager.getDevModeHandler())
                .thenReturn(devModeHandler);
        when(devModeHandlerManager.getHandlesTypes())
                .thenReturn(new Class<?>[0]);

        VaadinServletContextInitializer vaadinServletContextInitializer = getStubbedVaadinServletContextInitializer();

        // Simulate Spring context start only
        vaadinServletContextInitializer.onStartup(servletContext);

        // In our case, we want to check if Dev Mode has been started within
        // onStartup() call, that means DevModeInitializer.initDevModeHandler()
        // should not have been called.
        verify(devModeHandlerManager, never()).initDevModeHandler(any(),
                any(VaadinContext.class));
    }

    @Test
    void onStartup_devServerMissing_errorNamesProductionBuildAndDevDependency()
            throws Exception {
        initDefaultMocks();
        when(lookup.lookup(DevModeHandlerManager.class)).thenReturn(null);

        VaadinServletContextInitializer vaadinServletContextInitializer = getStubbedVaadinServletContextInitializer();

        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> vaadinServletContextInitializer
                        .onStartup(servletContext));
        assertThat(exception.getCause()).hasMessageContainingAll(
                "'build-frontend' goal of 'com.vaadin:vaadin-maven-plugin'",
                "-Pvaadin.productionMode=true",
                "add the 'com.vaadin:vaadin-dev' dependency");
    }

    @Test
    void errorParameterServletContextListenerEvent_hasCustomRouteNotFoundViewExtendingRouteNotFoundError_customRouteNotFoundViewIsRegistered()
            throws Exception {
        // given
        initDefaultMocks();
        VaadinServletContextInitializer initializer = getStubbedVaadinServletContextInitializer();
        Runnable when = initRouteNotFoundMocksAndGetContextInitializedMockCall(
                initializer);
        when(devModeHandlerManager.getHandlesTypes())
                .thenReturn(new Class<?>[0]);

        class TestErrorView extends RouteNotFoundError {
        }

        doAnswer(invocation -> Stream.of(TestErrorView.class)).when(initializer)
                .findBySuperType(anyCollection(), eq(HasErrorParameter.class));

        // when
        when.run();

        // then
        ApplicationRouteRegistry registry = ApplicationRouteRegistry
                .getInstance(new VaadinServletContext(servletContext));
        final Class<? extends Component> navigationTarget = registry
                .getErrorNavigationTarget(new NotFoundException()).get()
                .getNavigationTarget();
        assertEquals(TestErrorView.class, navigationTarget);
    }

    @Test
    void errorParameterServletContextListenerEvent_hasCustomRouteNotFoundViewImplementingHasErrorParameter_customRouteNotFoundViewIsRegistered()
            throws Exception {
        // given
        initDefaultMocks();
        VaadinServletContextInitializer initializer = getStubbedVaadinServletContextInitializer();
        Runnable when = initRouteNotFoundMocksAndGetContextInitializedMockCall(
                initializer);
        when(devModeHandlerManager.getHandlesTypes())
                .thenReturn(new Class<?>[0]);

        class TestErrorView extends Component
                implements HasErrorParameter<NotFoundException> {
            @Override
            public int setErrorParameter(BeforeEnterEvent event,
                    ErrorParameter<NotFoundException> parameter) {
                return 0;
            }
        }

        doAnswer(invocation -> Stream.of(TestErrorView.class)).when(initializer)
                .findBySuperType(anyCollection(), eq(HasErrorParameter.class));

        // when
        when.run();

        // then
        ApplicationRouteRegistry registry = ApplicationRouteRegistry
                .getInstance(new VaadinServletContext(servletContext));
        final Class<? extends Component> navigationTarget = registry
                .getErrorNavigationTarget(new NotFoundException()).get()
                .getNavigationTarget();
        assertEquals(TestErrorView.class, navigationTarget);
    }

    @Test
    void customResourceLoader_classpathRootContainsUnicodeCombiningCharacter_resourcesAreMatched(
            @TempDir Path tempDir) throws Exception {
        Path classesRoot = tempDir.resolve("François")
                .resolve("vaadin-c\u0327-repro").resolve("target/classes");
        Path applicationClass = classesRoot
                .resolve("com/example/application/Application.class");
        Files.createDirectories(applicationClass.getParent());
        Files.write(applicationClass, new byte[] { 0 });

        try (URLClassLoader classLoader = new URLClassLoader(
                new URL[] { classesRoot.toUri().toURL() }, null)) {
            Resource[] resources = new VaadinServletContextInitializer.CustomResourceLoader(
                    new DefaultResourceLoader(classLoader)).getResources(
                            "classpath*:com/example/application/**/*.class");

            assertThat(resources).as(Arrays.toString(resources)).anySatisfy(
                    resource -> assertThat(getResourcePath(resource)).endsWith(
                            "/com/example/application/Application.class"));
        }
    }

    @Test
    void onStartup_allowedPackagesSet_devModeScansEveryFrameworkJsDefinition()
            throws Exception {
        initDefaultMocks();
        when(environment.getProperty("vaadin.allowed-packages"))
                .thenReturn("com/example/app");
        when(devModeHandlerManager.getDevModeHandler()).thenReturn(null);
        when(devModeHandlerManager.getHandlesTypes())
                .thenReturn(new Class<?>[] { JsDefinition.class });

        VaadinServletContextInitializer vaadinServletContextInitializer = getStubbedVaadinServletContextInitializer();
        List<String> scannedPackages = new ArrayList<>();
        doAnswer(invocation -> {
            scannedPackages.addAll(invocation.getArgument(0));
            return Stream.empty();
        }).when(vaadinServletContextInitializer).findByAnnotationOrSuperType(
                anyCollection(), any(), anyCollection(), anyCollection());

        vaadinServletContextInitializer.onStartup(servletContext);

        // Development mode generates the declared JavaScript from the scanned
        // classes, so a definition of the framework outside the scanned
        // packages has no function to run in the browser
        List<Class<?>> definitions = new VaadinServletContextInitializer(
                new GenericApplicationContext())
                .findByAnnotationOrSuperType(List.of("com.vaadin"),
                        new DefaultResourceLoader(),
                        List.of(JsDefinition.class), List.of())
                .filter(type -> !isTestClass(type)).toList();
        assertThat(definitions).contains(Element.CallFunctionJs.class,
                Hotswapper.RefreshUiJs.class);
        assertThat(definitions).allSatisfy(type -> assertThat(scannedPackages)
                .as("packages scanned for %s", type.getName())
                .anyMatch(pkg -> type.getPackageName().equals(pkg)
                        || type.getPackageName().startsWith(pkg + ".")));
    }

    @Test
    void classPathScan_reusesApplicationContextSharedMetadataCache() {
        GenericApplicationContext context = new GenericApplicationContext();

        VaadinServletContextInitializer initializer = new VaadinServletContextInitializer(
                context);

        // The shared cache is empty until a scan populates it.
        Map<Resource, MetadataReader> sharedCache = context
                .getResourceCache(MetadataReader.class);
        assertThat(sharedCache).isEmpty();

        // Reading class metadata during a scan must go through the
        // application context's shared, unbounded resource cache instead of a
        // per-scan bounded cache, so the parsed metadata is reused across the
        // many scan passes performed at startup.
        initializer.findBySuperType(
                Collections.singletonList(FilterableResourceResolver.class
                        .getPackage().getName()),
                FilterableResourceResolver.class).count();

        assertThat(context.getResourceCache(MetadataReader.class)).isNotEmpty();
    }

    private static boolean isTestClass(Class<?> type) {
        String location = type.getProtectionDomain().getCodeSource()
                .getLocation().getPath();
        return location.endsWith("-tests.jar")
                || location.contains("/test-classes/");
    }

    private static String getResourcePath(Resource resource) {
        try {
            return resource.getURI().getPath();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private Runnable initRouteNotFoundMocksAndGetContextInitializedMockCall(
            VaadinServletContextInitializer vaadinServletContextInitializer)
            throws Exception {
        initDefaultMocks();

        AtomicReference<ServletContextListener> theListener = new AtomicReference<>();
        doAnswer(answer -> {
            ServletContextListener listener = answer.getArgument(0);
            theListener.set(listener);
            return null;
        }).when(servletContext).addListener(any(ServletContextListener.class));

        vaadinServletContextInitializer.onStartup(servletContext);

        when(applicationContext.getBeanNamesForType(
                VaadinScanPackagesRegistrar.VaadinScanPackages.class))
                .thenReturn(new String[] {});

        autoConfigurationPackagesMock
                .when(() -> AutoConfigurationPackages.has(applicationContext))
                .thenReturn(false);
        ServletContextEvent initEventMock = mock(ServletContextEvent.class);
        when(initEventMock.getServletContext()).thenReturn(servletContext);

        return () -> {
            theListener.get().contextInitialized(initEventMock);
        };
    }

    private VaadinServletContextInitializer getStubbedVaadinServletContextInitializer()
            throws Exception {
        VaadinServletContextInitializer vaadinServletContextInitializerMock = spy(
                new VaadinServletContextInitializer(applicationContext));

        doAnswer(invocation -> Stream.empty())
                .when(vaadinServletContextInitializerMock)
                .findByAnnotationOrSuperType(anyCollection(), any(),
                        anyCollection(), anyCollection());
        doReturn(Collections.emptyList())
                .when(vaadinServletContextInitializerMock).getDefaultPackages();

        doAnswer(invocation -> {
            ServletContextListener devModeListener = invocation.getArgument(0);
            devModeListener.contextInitialized(
                    new ServletContextEvent(servletContext));
            return null;
        }).when(servletContext).addListener(any(ServletContextListener.class));

        return vaadinServletContextInitializerMock;
    }

    private void initDefaultMocks() {
        mockDeploymentConfiguration();
        mockApplicationContext();
        mockEnvironment();
        mockServletContext();
        mockDevModeHandlerManager();
    }

    private void mockServletContext() {
        final Map<String, Object> servletContextAttributesMap = new HashMap<>();
        doAnswer(answer -> {
            String key = answer.getArgument(0, String.class);
            Object value = answer.getArgument(1, Object.class);
            servletContextAttributesMap.putIfAbsent(key, value);
            return null;
        }).when(servletContext).setAttribute(anyString(), any());
        when(servletContext.getAttribute(anyString()))
                .thenAnswer(answer -> servletContextAttributesMap
                        .get(answer.getArgument(0, String.class)));
        when(servletContext.getServletRegistrations())
                .thenReturn(new HashMap<>());

        when(servletContext
                .getAttribute(ApplicationConfiguration.class.getName()))
                .thenReturn(appConfig);
        when(servletContext.getAttribute(Lookup.class.getName()))
                .thenReturn(lookup);
    }

    private void mockEnvironment() {
        when(environment.resolveRequiredPlaceholders("")).thenReturn("");
    }

    private void mockDeploymentConfiguration() {
        when(deploymentConfiguration.isProductionMode()).thenReturn(false);
    }

    private void mockApplicationContext() {
        when(applicationContext.getEnvironment()).thenReturn(environment);
    }

    private void mockDevModeHandlerManager() {
        when(lookup.lookup(DevModeHandlerManager.class))
                .thenReturn(devModeHandlerManager);
    }
}
