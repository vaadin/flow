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
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRegistration;

import java.util.Collection;
import java.util.EventListener;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockServletContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class VaadinMVCWebAppInitializerTest {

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
        this.property = property;
        if (property != null) {
            System.setProperty(property, value);
        }
        verify(startUp()).setLoadOnStartup(expected);
    }

    @ParameterizedTest
    @CsvSource(value = { "NULL, NULL, true", "vaadin.asyncSupported, on, true",
            "vaadin.async-supported, '', true",
            "vaadin.async-supported, false, false" }, nullValues = "NULL")
    void onStartup_asyncSupportedProperty_appliedToVaadinServlet(
            String property, String value, boolean expected)
            throws ServletException {
        this.property = property;
        if (property != null) {
            System.setProperty(property, value);
        }

        verify(startUp()).setAsyncSupported(expected);
    }

    @ParameterizedTest
    @CsvSource({ "vaadin.load-on-startup, loadOnStartup",
            "vaadin.asyncSupported, asyncSupported" })
    void onStartup_invalidBooleanProperty_exceptionNamesPropertyAndValue(
            String property, String parameterName) {
        this.property = property;
        System.setProperty(property, "maybe");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                VaadinMVCWebAppInitializerTest::startUp);
        assertEquals(
                "Invalid value 'maybe' for the property 'vaadin."
                        + parameterName + "', expected 'true' or 'false'",
                exception.getMessage());
    }

    private static ServletRegistration.Dynamic startUp()
            throws ServletException {
        ServletContext servletContext = spy(new MockServletContext());
        ServletRegistration.Dynamic registration = mock(
                ServletRegistration.Dynamic.class);
        doReturn(registration).when(servletContext).addServlet(anyString(),
                any(Servlet.class));
        doNothing().when(servletContext).addListener(any(EventListener.class));

        new VaadinMVCWebAppInitializer() {
            @Override
            protected Collection<Class<?>> getConfigurationClasses() {
                return List.of();
            }
        }.onStartup(servletContext);
        return registration;
    }
}
