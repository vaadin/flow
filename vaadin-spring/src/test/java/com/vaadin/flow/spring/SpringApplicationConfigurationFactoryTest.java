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

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.web.context.WebApplicationContext;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.server.BuildTimeProperties;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.RuntimeParameterNames;
import com.vaadin.flow.server.VaadinServletContext;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.spring.SpringLookupInitializer.SpringApplicationContextInit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_MOCKS;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class SpringApplicationConfigurationFactoryTest {

    @TempDir
    Path temporaryFolder;

    private WebApplicationContext webAppContext = mock(
            WebApplicationContext.class);

    private ServletContext servletContext = mock(ServletContext.class);

    private VaadinServletContext context = new VaadinServletContext(
            servletContext);

    private Environment env = mock(Environment.class);

    private SpringApplicationConfigurationFactory factory = new SpringApplicationConfigurationFactory();

    private Map<String, Object> map = new HashMap<>();

    @BeforeEach
    void setUp() {
        doAnswer(invocation -> {
            map.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(servletContext).setAttribute(anyString(), any());

        doAnswer(invocation -> {
            return map.get(invocation.getArgument(0));
        }).when(servletContext).getAttribute(anyString());

        when(servletContext.getAttribute(
                WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE))
                .thenReturn(webAppContext);

        when(webAppContext.getBean(Environment.class)).thenReturn(env);
    }

    @Test
    void doCreate_vaadinApplicationConfigurationHasSpringPropertiesPrefixedByVaadin() {
        String prefix = "foo_";
        RuntimeParameterNames.getAll()
                .forEach(name -> when(env.getProperty("vaadin." + name))
                        .thenReturn(prefix + name));
        Map<String, String> props = new HashMap<>();
        ApplicationConfiguration config = factory.doCreate(context, props);

        for (String prop : RuntimeParameterNames.getAll()) {
            assertEquals(prefix + prop, config.getStringProperty(prop, null),
                    "'" + prop + "' property is not available via "
                            + ApplicationConfiguration.class);
            assertEquals(prefix + prop, props.get(prop), "'" + prop
                    + "' property is not set in the properties map passed to the "
                    + ApplicationConfiguration.class.getSimpleName() + " CTOR");
        }

        assertEquals(RuntimeParameterNames.getAll().size(), props.size());
    }

    @Test
    void doCreate__servletContextIsNotYetAvailableViaSrpingUtils_vaadinApplicationConfigurationHasSpringPropertiesPrefixedByVaadin() {
        when(webAppContext.getServletContext()).thenReturn(servletContext);
        when(servletContext.getAttribute(
                WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE))
                .thenReturn(null);

        new SpringApplicationContextInit().setApplicationContext(webAppContext);

        doCreate_vaadinApplicationConfigurationHasSpringPropertiesPrefixedByVaadin();
    }

    @Test
    void doCreate_camelCaseParameterSetInDashSeparatedForm_parameterIsAvailable() {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources().addFirst(new MapPropertySource("app", Map
                .of("vaadin.devmode.session-serialization.enabled", "true")));
        ConfigurationPropertySources.attach(springEnv);
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);

        ApplicationConfiguration config = factory.doCreate(context,
                new HashMap<>());

        assertEquals("true", config.getStringProperty(
                InitParameters.APPLICATION_PARAMETER_DEVMODE_ENABLE_SERIALIZE_SESSION,
                null));
    }

    @Test
    @SuppressWarnings("removal")
    void doCreate_parameterNotReadAtRuntime_isNotCopied() {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources().addFirst(new MapPropertySource("app",
                Map.of("vaadin." + InitParameters.CI_BUILD, "true",
                        "vaadin." + InitParameters.COMPRESS_BUNDLE, "true",
                        "vaadin."
                                + InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                        "42")));
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);
        Map<String, String> props = new HashMap<>();

        factory.doCreate(context, props);

        assertEquals(Map.of(InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                "42"), props);
    }

    @Test
    void getRuntimeValue_relaxedSpringProperty_isRead() {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources().addFirst(new MapPropertySource("app",
                Map.of("vaadin.production-mode", "true")));
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);

        assertEquals("true", factory.getRuntimeValue(context,
                InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE));
    }

    @Test
    void getRuntimeValue_notInSpringEnvironment_contextParameterIsRead() {
        when(webAppContext.getBean(Environment.class))
                .thenReturn(new StandardEnvironment());
        when(servletContext.getInitParameter(
                InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE))
                .thenReturn("true");

        assertEquals("true", factory.getRuntimeValue(context,
                InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE));
    }

    @Test
    void getRuntimeValue_noSpringApplicationContext_failsWithClearMessage() {
        when(servletContext.getAttribute(
                WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE))
                .thenReturn(null);

        NullPointerException exception = assertThrows(
                NullPointerException.class,
                () -> factory.getRuntimeValue(context,
                        InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE));
        assertTrue(
                exception.getMessage().contains("Spring application context"));
    }

    @Test
    void create_relaxedSpringPropertyDiffersFromBuildValue_buildValueIsUsedAndErrorLogged()
            throws IOException {
        mockTokenFile("{ \"productionMode\": false }");
        useSpringProperties(Map.of("vaadin.production-mode", "true"));
        Logger logger = mock(Logger.class);

        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            assertFalse(factory.create(context).isProductionMode());
        }
        verify(logger).error(anyString(), anyString());
        verifyNoMoreInteractions(logger);
    }

    @Test
    void systemPropertyAndHigherSpringProperty_noBuildValue_systemPropertyWinsAtBothLevels()
            throws Exception {
        // A Spring property source that Spring ranks above system
        // properties, such as a command line argument
        useSpringProperties(Map.of("vaadin.productionMode", "true"));
        String systemProperty = "vaadin."
                + InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE;
        System.setProperty(systemProperty, "false");
        try {
            assertFalse(createApplicationConfiguration().isProductionMode());
            assertFalse(createSpringServlet(Map.of(
                    InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE, "true"))
                    .createDeploymentConfiguration().isProductionMode());
        } finally {
            System.clearProperty(systemProperty);
        }
    }

    @Test
    void springPropertyAndServletInitParameter_noBuildValue_springPropertyWins()
            throws Exception {
        useSpringProperties(Map.of("vaadin.productionMode", "true"));

        assertTrue(createApplicationConfiguration().isProductionMode());
        assertTrue(createSpringServlet(Map
                .of(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE, "false"))
                .createDeploymentConfiguration().isProductionMode());
    }

    @Test
    void servletInitParameter_noSpringPropertyNoBuildValue_initParameterIsUsed()
            throws Exception {
        useSpringProperties(Map.of());

        assertFalse(createApplicationConfiguration().isProductionMode());
        assertTrue(createSpringServlet(Map
                .of(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE, "true"))
                .createDeploymentConfiguration().isProductionMode());
    }

    @Test
    void packagePrefixedSystemPropertyAndSpringProperty_noBuildValue_systemPropertyWins()
            throws Exception {
        useSpringProperties(Map.of("vaadin.productionMode", "false"));
        String systemProperty = TestSpringServlet.class.getPackageName() + "."
                + InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE;
        System.setProperty(systemProperty, "true");
        try {
            assertFalse(createApplicationConfiguration().isProductionMode());
            assertTrue(createSpringServlet(Map.of())
                    .createDeploymentConfiguration().isProductionMode());
        } finally {
            System.clearProperty(systemProperty);
        }
    }

    @Test
    void springPropertyDiffersFromBuildValue_springServletLogsNoError()
            throws Exception {
        useSpringProperties(Map.of("vaadin.productionMode", "true"));
        mockTokenFile("{ \"productionMode\": false }");
        context.setAttribute(ApplicationConfiguration.class,
                factory.create(context));
        context.setAttribute(Lookup.class, mock(Lookup.class, RETURNS_MOCKS));
        TestSpringServlet servlet = createSpringServlet(Map.of());
        Logger logger = mock(Logger.class);

        // The application configuration has reported it already
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            assertFalse(
                    servlet.createDeploymentConfiguration().isProductionMode());
        }
        verifyNoInteractions(logger);
    }

    @Test
    void servletInitParameterDiffersFromBuildValue_springServletLogsError()
            throws Exception {
        useSpringProperties(Map.of());
        mockTokenFile("{ \"productionMode\": false }");
        context.setAttribute(ApplicationConfiguration.class,
                factory.create(context));
        context.setAttribute(Lookup.class, mock(Lookup.class, RETURNS_MOCKS));
        TestSpringServlet servlet = createSpringServlet(Map
                .of(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE, "true"));
        Logger logger = mock(Logger.class);

        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            assertFalse(
                    servlet.createDeploymentConfiguration().isProductionMode());
        }
        verify(logger).error(anyString(), anyString());
    }

    private ApplicationConfiguration createApplicationConfiguration()
            throws IOException {
        mockTokenFile("{}");
        context.setAttribute(ApplicationConfiguration.class,
                factory.create(context));
        // Read when the servlet configuration checks the feature flags
        context.setAttribute(Lookup.class, mock(Lookup.class, RETURNS_MOCKS));
        return ApplicationConfiguration.get(context);
    }

    private TestSpringServlet createSpringServlet(
            Map<String, String> initParameters) {
        ServletConfig servletConfig = mock(ServletConfig.class);
        when(servletConfig.getServletContext()).thenReturn(servletContext);
        when(servletConfig.getInitParameterNames()).thenAnswer(
                invocation -> Collections.enumeration(initParameters.keySet()));
        when(servletConfig.getInitParameter(anyString()))
                .thenAnswer(invocation -> initParameters
                        .get(invocation.getArgument(0, String.class)));
        return new TestSpringServlet(webAppContext, servletConfig);
    }

    private void useSpringProperties(Map<String, Object> properties) {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources()
                .addFirst(new MapPropertySource("app", properties));
        ConfigurationPropertySources.attach(springEnv);
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);
    }

    private void mockTokenFile(String content) throws IOException {
        File tokenFile = Files.createTempFile(temporaryFolder, "token", ".json")
                .toFile();
        Files.writeString(tokenFile.toPath(), content);
        when(servletContext.getInitParameterNames())
                .thenAnswer(invocation -> Collections
                        .enumeration(List.of(FrontendUtils.PARAM_TOKEN_FILE)));
        when(servletContext.getInitParameter(FrontendUtils.PARAM_TOKEN_FILE))
                .thenReturn(tokenFile.getPath());
    }

    private static class TestSpringServlet extends SpringServlet {

        private final ServletConfig servletConfig;

        TestSpringServlet(ApplicationContext context,
                ServletConfig servletConfig) {
            super(context, false);
            this.servletConfig = servletConfig;
        }

        @Override
        public ServletConfig getServletConfig() {
            return servletConfig;
        }

        @Override
        public ServletContext getServletContext() {
            return servletConfig.getServletContext();
        }

        @Override
        protected DeploymentConfiguration createDeploymentConfiguration()
                throws ServletException {
            return super.createDeploymentConfiguration();
        }
    }
}
