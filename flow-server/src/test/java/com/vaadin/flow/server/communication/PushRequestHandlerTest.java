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
package com.vaadin.flow.server.communication;

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;

import org.atmosphere.cpr.ApplicationConfig;
import org.atmosphere.cpr.AtmosphereFramework;
import org.atmosphere.cpr.AtmosphereResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.HandlerHelper;
import com.vaadin.flow.server.ServiceException;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletResponse;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.shared.ApplicationConstants;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRequestHandlerTest {

    private VaadinServletService service;
    private PushHandler pushHandler;
    private PushRequestHandler handler;
    private ServletConfig servletConfig;
    private ServletContext context;

    @BeforeEach
    void setUp() throws ServiceException {
        Map<String, Object> contextAttributes = new HashMap<>();
        context = mock(ServletContext.class);
        when(context.getClassLoader()).thenReturn(getClass().getClassLoader());
        when(context.getInitParameterNames())
                .thenReturn(Collections.emptyEnumeration());
        when(context.getAttribute(anyString()))
                .thenAnswer(i -> contextAttributes.get(i.getArgument(0)));
        doAnswer(i -> contextAttributes.put(i.getArgument(0), i.getArgument(1)))
                .when(context).setAttribute(anyString(), any());

        servletConfig = mock(ServletConfig.class);
        when(servletConfig.getServletName()).thenReturn("vaadin");
        when(servletConfig.getServletContext()).thenReturn(context);
        when(servletConfig.getInitParameterNames())
                .thenReturn(Collections.emptyEnumeration());

        VaadinServlet servlet = mock(VaadinServlet.class);
        when(servlet.getServletConfig()).thenReturn(servletConfig);
        when(servlet.getServletName()).thenReturn("vaadin");

        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(configuration.getStringProperty(anyString(), anyString()))
                .thenAnswer(i -> i.getArgument(1));

        service = mock(VaadinServletService.class);
        when(service.getServlet()).thenReturn(servlet);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);

        pushHandler = mock(PushHandler.class);
        handler = new PushRequestHandler(service) {
            @Override
            protected PushHandler createPushHandler(
                    VaadinServletService service) {
                return pushHandler;
            }
        };
    }

    @AfterEach
    void tearDown() {
        handler.destroy();
    }

    @Test
    void initAtmosphere_sessionSupportEnabledWithoutInitParameter() {
        // Upstream Atmosphere warns about a missing SessionSupport listener
        // when the init parameter turns session support on
        AtmosphereFramework framework = PushRequestHandler
                .initAtmosphere(servletConfig);
        try {
            assertTrue(framework.getAtmosphereConfig().isSupportSession());
            assertNull(framework.getAtmosphereConfig().getInitParameter(
                    ApplicationConfig.PROPERTY_SESSION_SUPPORT));
        } finally {
            framework.destroy();
        }
    }

    @Test
    void initAtmosphere_webSocketSupportParameterSet_sessionSupportStaysEnabled() {
        when(servletConfig
                .getInitParameter(ApplicationConfig.WEBSOCKET_SUPPORT))
                .thenReturn("true");
        AtmosphereFramework framework = PushRequestHandler
                .initAtmosphere(servletConfig);
        try {
            assertTrue(framework.getAtmosphereConfig().isSupportSession());
        } finally {
            framework.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void initAtmosphere_sessionSupportParameterFalse_sessionSupportDisabled(
            boolean contextParameter) {
        if (contextParameter) {
            when(context.getInitParameter(
                    ApplicationConfig.PROPERTY_SESSION_SUPPORT))
                    .thenReturn("false");
        } else {
            when(servletConfig.getInitParameter(
                    ApplicationConfig.PROPERTY_SESSION_SUPPORT))
                    .thenReturn("false");
        }
        AtmosphereFramework framework = PushRequestHandler
                .initAtmosphere(servletConfig);
        try {
            assertFalse(framework.getAtmosphereConfig().isSupportSession());
        } finally {
            framework.destroy();
        }
    }

    @Test
    void handleSessionExpired_sessionInvalidated_noNewHttpSessionCreated()
            throws Exception {
        HttpServletRequest httpRequest = createPushRequest("close");
        when(httpRequest.getRequestedSessionId()).thenReturn("expired");
        // The session of the request has been invalidated: only a call that
        // is allowed to create a session returns one
        when(httpRequest.getSession(true))
                .thenAnswer(i -> mock(HttpSession.class));
        when(httpRequest.getSession()).thenAnswer(i -> mock(HttpSession.class));

        handler.handleSessionExpired(
                new VaadinServletRequest(httpRequest, service),
                createResponse());

        verify(httpRequest, never()).getSession(true);
        verify(httpRequest, never()).getSession();
    }

    @Test
    void handleRequest_validSession_pushUsesExistingSession() throws Exception {
        HttpServletRequest httpRequest = createPushRequest("long-polling");
        HttpSession existingSession = mock(HttpSession.class);
        when(httpRequest.getSession(false)).thenReturn(existingSession);
        when(httpRequest.getSession(true)).thenReturn(existingSession);
        when(httpRequest.getSession()).thenReturn(existingSession);

        handler.handleRequest(null,
                new VaadinServletRequest(httpRequest, service),
                createResponse());

        ArgumentCaptor<AtmosphereResource> resource = ArgumentCaptor
                .forClass(AtmosphereResource.class);
        verify(pushHandler).onMessage(resource.capture());
        assertSame(existingSession, resource.getValue().session(false));
        verify(httpRequest, never()).getSession(true);
        verify(httpRequest, never()).getSession();
    }

    private static HttpServletRequest createPushRequest(String transport) {
        HttpServletRequest httpRequest = mock(HttpServletRequest.class,
                i -> Enumeration.class.equals(i.getMethod().getReturnType())
                        ? Collections.emptyEnumeration()
                        : RETURNS_DEFAULTS.answer(i));
        when(httpRequest.getMethod()).thenReturn("POST");
        when(httpRequest
                .getParameter(ApplicationConstants.REQUEST_TYPE_PARAMETER))
                .thenReturn(HandlerHelper.RequestType.PUSH.getIdentifier());
        when(httpRequest.getParameter("X-Atmosphere-Transport"))
                .thenReturn(transport);
        when(httpRequest.getRequestURI()).thenReturn("/VAADIN/push");
        when(httpRequest.getRequestURL())
                .thenReturn(new StringBuffer("http://localhost/VAADIN/push"));
        when(httpRequest.getContextPath()).thenReturn("");
        when(httpRequest.getServletPath()).thenReturn("");
        when(httpRequest.getPathInfo()).thenReturn("/VAADIN/push");
        return httpRequest;
    }

    private VaadinServletResponse createResponse() throws IOException {
        HttpServletResponse httpResponse = mock(HttpServletResponse.class);
        when(httpResponse.getWriter())
                .thenReturn(new PrintWriter(new StringWriter()));
        return new VaadinServletResponse(httpResponse, service);
    }
}
