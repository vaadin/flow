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
package com.vaadin.flow.internal;

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletRegistration;
import jakarta.servlet.http.HttpServlet;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.vaadin.flow.server.VaadinServlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VaadinServletRegistrationUtilTest {

    @ParameterizedTest
    @CsvSource({ "com.vaadin.flow.server.VaadinServlet, true",
            "jakarta.servlet.http.HttpServlet, false",
            "com.example.DoesNotExist, false" })
    void isVaadinServlet_checksRegisteredServletClass(String className,
            boolean expected) {
        ServletRegistration registration = mock(ServletRegistration.class);
        when(registration.getClassName()).thenReturn(className);
        ServletContext context = mock(ServletContext.class);
        when(context.getClassLoader()).thenReturn(getClass().getClassLoader());

        assertEquals(expected, VaadinServletRegistrationUtil
                .isVaadinServlet(registration, context));
    }

    @ParameterizedTest
    @CsvSource({ "/gui/*, /gui/*", "/gui/*;/VAADIN/*, /gui/*",
            "/vaadinServlet/*, /*", "/vaadinServlet/*;/extra/*, /*",
            "/ui/*;/app2/*, /app2/*" })
    void findVaadinServletUrlMapping_singleVaadinServlet_usesItsMapping(
            String servletMappings, String expected) {
        ServletContext context = contextWith(
                registration("vaadin", VaadinServlet.class,
                        servletMappings.split(";")),
                registration("other", HttpServlet.class, "/api/*"));

        assertEquals(Optional.of(expected), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context));
    }

    @Test
    void findVaadinServletUrlMapping_severalVaadinServlets_usesInitializedServlet() {
        ServletContext context = contextWith(
                registration("first", VaadinServlet.class, "/first/*"),
                registration("second", VaadinServlet.class, "/second/*"));

        // Which servlet is used is unknown until one is initialized
        assertEquals(Optional.empty(), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context));

        VaadinServlet servlet = mock(VaadinServlet.class);
        ServletConfig servletConfig = mock(ServletConfig.class);
        when(servlet.getServletConfig()).thenReturn(servletConfig);
        when(servletConfig.getServletName()).thenReturn("second");
        when(servletConfig.getServletContext()).thenReturn(context);
        when(context.getAttribute(VaadinServlet.class.getName()))
                .thenReturn(servlet);

        assertEquals(Optional.of("/second/*"), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context));
    }

    @Test
    void findVaadinServletUrlMapping_initializedServletNotRegistered_usesOnlyRegistration() {
        ServletContext context = contextWith(
                registration("vaadin", VaadinServlet.class, "/gui/*"));
        VaadinServlet servlet = mock(VaadinServlet.class);
        ServletConfig servletConfig = mock(ServletConfig.class);
        when(servlet.getServletConfig()).thenReturn(servletConfig);
        when(servletConfig.getServletName()).thenReturn("unregistered");
        when(servletConfig.getServletContext()).thenReturn(context);
        when(context.getAttribute(VaadinServlet.class.getName()))
                .thenReturn(servlet);

        assertEquals(Optional.of("/gui/*"), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context));
    }

    @Test
    void findVaadinServletUrlMapping_registrationsNotReadable_empty() {
        ServletContext context = mock(ServletContext.class);
        when(context.getServletRegistrations())
                .thenThrow(UnsupportedOperationException.class);

        assertEquals(Optional.empty(), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context));
        assertEquals(Optional.empty(), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context, "/*"));
    }

    @ParameterizedTest
    @CsvSource({ "/ui/*, /ui/*", "/ui/, /ui/*", "/second/*, /second/*",
            "/ui, /app2/*", "/api/*, /app2/*", "/VAADIN/*, /app2/*" })
    void findVaadinServletUrlMapping_preferredMapping_usedWhenAVaadinServletHasIt(
            String preferred, String expected) {
        ServletContext context = contextWith(
                registration("vaadin", VaadinServlet.class, "/ui/*", "/app2/*",
                        "/VAADIN/*"),
                registration("second", VaadinServlet.class, "/second/"),
                registration("other", HttpServlet.class, "/api/*"));
        initialize(context, "vaadin");

        assertEquals(Optional.of(expected), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context, preferred));
    }

    @Test
    void findVaadinServletUrlMapping_preferredRootAndForwardMapping_root() {
        ServletContext context = contextWith(
                registration("vaadin", VaadinServlet.class, "/vaadinServlet/*",
                        "/extra/*"),
                registration("second", VaadinServlet.class, "/second/*"));
        // Without the preference, the initialized servlet's mapping is used
        initialize(context, "second");

        assertEquals(Optional.of("/*"), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context, "/*"));
    }

    @Test
    void findVaadinServletUrlMapping_preferredMappingNoServletInitialized_usesPreferred() {
        ServletContext context = contextWith(
                registration("first", VaadinServlet.class, "/first/*"),
                registration("second", VaadinServlet.class, "/second/*"));

        assertEquals(Optional.of("/second/*"), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context, "/second/"));
    }

    @Test
    void findVaadinServletUrlMapping_noPreferredMapping_usesRegistration() {
        ServletContext context = contextWith(
                registration("vaadin", VaadinServlet.class, "/gui/*"));

        assertEquals(Optional.of("/gui/*"), VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context, null));
    }

    private static void initialize(ServletContext context, String servletName) {
        VaadinServlet servlet = mock(VaadinServlet.class);
        ServletConfig servletConfig = mock(ServletConfig.class);
        when(servlet.getServletConfig()).thenReturn(servletConfig);
        when(servletConfig.getServletName()).thenReturn(servletName);
        when(servletConfig.getServletContext()).thenReturn(context);
        when(context.getAttribute(VaadinServlet.class.getName()))
                .thenReturn(servlet);
    }

    private ServletContext contextWith(ServletRegistration... registrations) {
        Map<String, ServletRegistration> byName = new LinkedHashMap<>();
        for (ServletRegistration registration : registrations) {
            byName.put(registration.getName(), registration);
        }
        ServletContext context = mock(ServletContext.class);
        when(context.getClassLoader()).thenReturn(getClass().getClassLoader());
        when(context.getServletRegistrations()).thenReturn((Map) byName);
        return context;
    }

    private static ServletRegistration registration(String name,
            Class<?> servletClass, String... mappings) {
        ServletRegistration registration = mock(ServletRegistration.class);
        when(registration.getName()).thenReturn(name);
        when(registration.getClassName()).thenReturn(servletClass.getName());
        when(registration.getMappings()).thenReturn(List.of(mappings));
        return registration;
    }
}
