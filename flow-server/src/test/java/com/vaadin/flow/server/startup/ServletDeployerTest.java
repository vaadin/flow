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
package com.vaadin.flow.server.startup;

import jakarta.servlet.Registration;
import jakarta.servlet.Servlet;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletRegistration;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.di.ResourceProvider;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.InitParameters;

import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServletDeployerTest {
    private final ServletDeployer deployer = new ServletDeployer();

    private List<String> servletNames;
    private List<String> servletMappings;
    private List<Integer> servletLoadOnStartup;

    private boolean disableAutomaticServletRegistration = false;
    private boolean productionMode = false;
    private boolean servletCreationFails = false;
    @TempDir
    Path tempFolder;

    private static class TestServlet implements Servlet {
        @Override
        public void init(ServletConfig config) {
        }

        @Override
        public ServletConfig getServletConfig() {
            return null;
        }

        @Override
        public void service(ServletRequest req, ServletResponse res) {
        }

        @Override
        public String getServletInfo() {
            return null;
        }

        @Override
        public void destroy() {
        }
    }

    @Route
    private static class ComponentWithRoute extends Component {
    }

    @BeforeEach
    void clearCaptures() {
        servletNames = new ArrayList<>();
        servletMappings = new ArrayList<>();
        servletLoadOnStartup = new ArrayList<>();
    }

    @Test
    void automaticallyRegisterTwoServletsWhenNoServletsPresent()
            throws Exception {
        deployer.contextInitialized(getContextEvent());

        assertMappingsCount(1, 1);
        assertMappingIsRegistered(ServletDeployer.class.getName(), "/*");
        assertLoadOnStartupSet();
    }

    @Test
    void doNotRegisterAnythingIfRegistrationIsDisabled() throws Exception {
        disableAutomaticServletRegistration = true;
        deployer.contextInitialized(getContextEvent(
                getServletRegistration("testServlet", TestServlet.class,
                        singletonList("/test/*"), Collections.emptyMap())));

        assertMappingsCount(0, 0);
    }

    @Test
    void registeredNonVaadinServlets_vaadinServletsAreRegistered()
            throws Exception {
        deployer.contextInitialized(getContextEvent(
                getServletRegistration("testServlet", TestServlet.class,
                        singletonList("/test/*"), Collections.emptyMap())));

        assertMappingsCount(1, 1);
        assertLoadOnStartupSet();
    }

    @Test
    void frontendServletIsNotRegisteredWhenProductionModeIsActive()
            throws Exception {
        deployer.contextInitialized(getContextEvent(getServletRegistration(
                "testServlet", TestServlet.class, singletonList("/test/*"),
                singletonMap(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE,
                        "true"))));

        assertMappingsCount(1, 1);
        assertMappingIsRegistered(ServletDeployer.class.getName(), "/*");
        assertLoadOnStartupSet();
    }

    @Test
    void frontendServletIsNotRegistered_whenMainServletIsRegistered()
            throws Exception {
        deployer.contextInitialized(getContextEvent());

        assertMappingsCount(1, 1);
        assertMappingIsRegistered(ServletDeployer.class.getName(), "/*");
        assertLoadOnStartupSet();
    }

    @Test
    void servletsWithoutClassName_registrationDoesNotFail() throws Exception {
        deployer.contextInitialized(getContextEvent(getServletRegistration(
                "test", null, singletonList("/WEB-INF/test.jsp"),
                Collections.emptyMap())));

        assertMappingsCount(1, 1);
        assertMappingIsRegistered(ServletDeployer.class.getName(), "/*");
        assertLoadOnStartupSet();
    }

    @Test
    void servletIsNotRegisteredWhenAnotherHasTheSamePathMapping_mainServlet()
            throws Exception {
        deployer.contextInitialized(getContextEvent(
                getServletRegistration("test", TestServlet.class,
                        singletonList("/*"), Collections.emptyMap())));

        assertMappingsCount(0, 0);
    }

    @Test
    void servletIsNotRegisteredWhenAnotherHasTheSamePathMapping_frontendServlet()
            throws Exception {
        deployer.contextInitialized(getContextEvent(
                getServletRegistration("test", TestServlet.class,
                        singletonList("/frontend/*"), Collections.emptyMap())));

        assertMappingsCount(1, 1);
        assertMappingIsRegistered(ServletDeployer.class.getName(), "/*");
        assertLoadOnStartupSet();
    }

    @Test
    void nonVaadinServlet_initParametersAreNotRead() throws Exception {
        ServletRegistration registration = getServletRegistration("test",
                TestServlet.class, singletonList("/test/*"),
                singletonMap(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE,
                        "true"));

        deployer.contextInitialized(getContextEvent(registration));

        verify(registration, never()).getInitParameters();
        verify(registration, never()).getInitParameter(anyString());
    }

    @Test
    void productionModeAndServletNotCreated_noVaadinServletRegistered_messageLoggedAsInfo()
            throws Exception {
        productionMode = true;
        servletCreationFails = true;
        ServletContextEvent event = getContextEvent(
                getServletRegistration("test", TestServlet.class,
                        singletonList("/test/*"), Collections.emptyMap()));
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(ServletDeployer.class.getName()))
                    .thenReturn(logger);

            deployer.contextInitialized(event);
        }

        verify(logger).info(
                "Skipping automatic servlet registration because there is already a servlet with the name "
                        + ServletDeployer.class.getName());
        verify(logger, never()).warn(anyString());
    }

    private void assertMappingsCount(int numServlets, int numMappings) {
        assertEquals(servletNames.size(), numServlets, String.format(
                "Expected to have exactly '%d' servlets, but got '%d': '%s'",
                numServlets, servletNames.size(), servletNames));
        assertEquals(servletMappings.size(), numMappings, String.format(
                "Expected to have exactly '%d' mappings, but got '%d': '%s'",
                numMappings, servletMappings.size(), servletMappings));
    }

    private void assertMappingIsRegistered(String servletName,
            String mappedPath) {
        int servletNameIndex = servletNames.indexOf(servletName);
        int pathIndex = servletMappings.indexOf(mappedPath);
        assertTrue(servletNameIndex >= 0, String.format(
                "Did not find servlet name '%s' among added servlet names: '%s'",
                servletName, servletNames));
        assertTrue(pathIndex >= 0,
                String.format(
                        "Did not find mapped path '%s' among added paths: '%s'",
                        mappedPath, servletMappings));
        assertEquals(pathIndex, servletNameIndex,
                "Expected servlet name '%s' and mapped path '%s' to be added for the same servlet in the same time");
    }

    private void assertLoadOnStartupSet() {
        assertEquals(1, servletLoadOnStartup.size(),
                "Servlet loadOnStartup should be invoked only once");
        assertEquals((Integer) 1, servletLoadOnStartup.get(0),
                String.format(
                        "Expected servlet loadOnStartup to be '%d' but was '%d",
                        1, servletLoadOnStartup.get(0)));
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private ServletContextEvent getContextEvent(
            ServletRegistration... servletRegistrations) throws Exception {
        ServletRegistration.Dynamic dynamicMock = mock(
                ServletRegistration.Dynamic.class);

        when(dynamicMock.addMapping(anyString())).thenAnswer(answer -> {
            String mappings = answer.getArgument(0);
            this.servletMappings.addAll(Arrays.asList(mappings));
            return Collections.emptySet();
        });
        doAnswer(i -> this.servletLoadOnStartup.add(i.getArgument(0)))
                .when(dynamicMock).setLoadOnStartup(anyInt());

        ServletContext contextMock = mock(ServletContext.class);

        Lookup lookup = mock(Lookup.class);
        when(contextMock.getAttribute(Lookup.class.getName()))
                .thenReturn(lookup);

        ResourceProvider resourceProvider = mock(ResourceProvider.class);

        when(resourceProvider.getApplicationResources(any()))
                .thenReturn(Collections.emptyList());

        when(lookup.lookup(ResourceProvider.class))
                .thenReturn(resourceProvider);

        ApplicationConfiguration appConfig = mock(
                ApplicationConfiguration.class);

        when(appConfig.getPropertyNames())
                .thenReturn(Collections.emptyEnumeration());
        when(appConfig.isProductionMode()).thenReturn(productionMode);

        when(appConfig.disableAutomaticServletRegistration())
                .thenReturn(disableAutomaticServletRegistration);

        when(contextMock.getAttribute(ApplicationConfiguration.class.getName()))
                .thenReturn(appConfig);

        when(contextMock.getContextPath()).thenReturn("");
        when(contextMock.getClassLoader())
                .thenReturn(this.getClass().getClassLoader());

        when(contextMock.addServlet(anyString(), any(Class.class)))
                .thenAnswer(answer -> {
                    String servletName = answer.getArgument(0);
                    if (servletCreationFails) {
                        return null;
                    }
                    servletNames.add(servletName);
                    return dynamicMock;
                });

        // seems to be a compiler bug, since fails to compile with the
        // actual
        // types specified (or being inlined) but works with raw type
        Map hack = Stream.of(servletRegistrations).collect(
                Collectors.toMap(Registration::getName, Function.identity()));
        when(contextMock.getServletRegistrations()).thenReturn(hack);

        File token = Files.createTempFile(tempFolder, "temp", null).toFile();
        FileUtils.write(token, "{}", StandardCharsets.UTF_8);

        when(contextMock.getInitParameterNames())
                .thenReturn(Collections.enumeration(Collections
                        .singletonList(FrontendUtils.PARAM_TOKEN_FILE)));
        when(contextMock.getInitParameter(FrontendUtils.PARAM_TOKEN_FILE))
                .thenReturn(token.getPath());

        return new ServletContextEvent(contextMock);
    }

    private ServletRegistration getServletRegistration(String servletName,
            Class<?> servletClass, Collection<String> pathMappings,
            Map<String, String> initParameters) {
        ServletRegistration registrationMock = mock(ServletRegistration.class);
        when(registrationMock.getClassName()).thenReturn(
                servletClass != null ? servletClass.getName() : null);
        when(registrationMock.getMappings()).thenReturn(pathMappings);
        when(registrationMock.getName()).thenReturn(servletName);
        when(registrationMock.getInitParameters()).thenReturn(initParameters);
        when(registrationMock.getInitParameter(anyString()))
                .thenAnswer(answer -> {
                    String name = answer.getArgument(0);
                    return initParameters.get(name);
                });
        return registrationMock;
    }

}
