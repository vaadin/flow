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

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockServletContext;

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

    @Test
    void rootMapping_dispatcherSupportsAsync_vaadinServletLoadedOnStartup()
            throws ServletException {
        new TestInitializer().onStartup(servletContext);

        verify(registrations.get("dispatcher")).setAsyncSupported(true);
        ServletRegistration.Dynamic vaadin = registrations.get("springServlet");
        verify(vaadin).setAsyncSupported(true);
        verify(vaadin).setLoadOnStartup(1);
    }

    @Test
    void rootMappingWithAsyncDisabled_dispatcherDoesNotSupportAsync()
            throws ServletException {
        servletContext.setInitParameter("vaadin.asyncSupported", "false");

        new TestInitializer().onStartup(servletContext);

        verify(registrations.get("dispatcher")).setAsyncSupported(false);
        verify(registrations.get("springServlet")).setAsyncSupported(false);
    }

    private static class TestInitializer extends VaadinMVCWebAppInitializer {
        @Override
        protected Collection<Class<?>> getConfigurationClasses() {
            return List.of();
        }
    }
}
