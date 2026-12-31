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

import jakarta.servlet.Servlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRegistration;

import java.util.Collection;
import java.util.EventListener;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockServletContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class VaadinMVCWebAppInitializerTest {

    private final Map<String, ServletRegistration.Dynamic> registrations = new HashMap<>();

    private final MockServletContext servletContext = new MockServletContext() {
        @Override
        public ServletRegistration.Dynamic addServlet(String servletName,
                Servlet servlet) {
            ServletRegistration.Dynamic registration = mock(
                    ServletRegistration.Dynamic.class);
            registrations.put(servletName, registration);
            return registration;
        }

        @Override
        public <T extends EventListener> void addListener(T listener) {
            // The application context is refreshed by the initializer itself
        }
    };

    private String property;

    @AfterEach
    void clearProperty() {
        if (property != null) {
            System.clearProperty(property);
        }
    }

    @ParameterizedTest
    @CsvSource(value = { "NULL, NULL, 1", "vaadin.loadOnStartup, TRUE, 1",
            "vaadin.loadOnStartup, false, -1",
            "vaadin.load-on-startup, false, -1",
            "vaadin.loadOnStartup, '', 1" }, nullValues = "NULL")
    void onStartup_loadOnStartupProperty_appliedToVaadinServlet(String property,
            String value, int expected) throws ServletException {
        setProperty(property, value);

        startUp();

        verify(registrations.get("springServlet")).setLoadOnStartup(expected);
    }

    @ParameterizedTest
    @CsvSource(value = { "NULL, NULL, true", "vaadin.asyncSupported, on, true",
            "vaadin.async-supported, '', true",
            "vaadin.async-supported, false, false" }, nullValues = "NULL")
    void onStartup_asyncSupportedProperty_appliedToVaadinAndDispatcherServlets(
            String property, String value, boolean expected)
            throws ServletException {
        setProperty(property, value);

        startUp();

        verify(registrations.get("springServlet")).setAsyncSupported(expected);
        // With root mapping, the Vaadin servlet runs within the dispatch of
        // the Spring MVC dispatcher servlet
        verify(registrations.get("dispatcher")).setAsyncSupported(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = { "vaadin.load-on-startup",
            "vaadin.asyncSupported" })
    void onStartup_invalidBooleanProperty_exceptionNamesPropertyAndValue(
            String property) {
        setProperty(property, "maybe");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, this::startUp);
        assertEquals("Invalid value 'maybe' for the property '" + property
                + "', expected a boolean value such as 'true' or 'false'",
                exception.getMessage());
    }

    private void setProperty(String property, String value) {
        this.property = property;
        if (property != null) {
            System.setProperty(property, value);
        }
    }

    private void startUp() throws ServletException {
        new VaadinMVCWebAppInitializer() {
            @Override
            protected Collection<Class<?>> getConfigurationClasses() {
                return List.of();
            }
        }.onStartup(servletContext);
    }
}
