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

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockRequestDispatcher;
import org.springframework.mock.web.MockServletContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpringServletControllerTest {

    private final MockServletContext servletContext = new MockServletContext();
    private final MockHttpServletRequest request = new MockHttpServletRequest(
            servletContext, "GET", "/some/route");
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final SpringServletController controller = new SpringServletController();

    @Test
    void registeredServlet_handlesRequestDirectly() throws Exception {
        SpringServlet servlet = servlet();
        SpringServletController.register(servlet);

        assertNull(controller.handleRequest(request, response));

        verify(servlet).service((ServletRequest) request,
                (ServletResponse) response);
    }

    @Test
    void optionsRequest_answeredWithAllowHeaderWithoutCallingServlet()
            throws Exception {
        SpringServlet servlet = servlet();
        SpringServletController.register(servlet);
        request.setMethod("OPTIONS");

        assertNull(controller.handleRequest(request, response));

        assertTrue(response.getHeader("Allow").contains("PUT"));
        verify(servlet, never()).service(any(ServletRequest.class),
                any(ServletResponse.class));
    }

    @Test
    void putRequest_handledByServlet() throws Exception {
        SpringServlet servlet = servlet();
        SpringServletController.register(servlet);
        request.setMethod("PUT");

        controller.handleRequest(request, response);

        verify(servlet).service((ServletRequest) request,
                (ServletResponse) response);
    }

    @Test
    void noRegisteredServlet_forwardsToServletByName() throws Exception {
        servletContext.registerNamedDispatcher("springServlet",
                new MockRequestDispatcher("/vaadinServlet"));

        assertNull(controller.handleRequest(request, response));

        assertEquals("/vaadinServlet", response.getForwardedUrl());
    }

    @Test
    void noRegisteredServletNorNamedServlet_throws() {
        assertThrows(ServletException.class,
                () -> controller.handleRequest(request, response));
    }

    @Test
    void unregisteredServlet_noLongerHandlesRequests() throws Exception {
        SpringServlet servlet = servlet();
        SpringServletController.register(servlet);
        SpringServletController.unregister(servlet);
        servletContext.registerNamedDispatcher("springServlet",
                new MockRequestDispatcher("/vaadinServlet"));

        controller.handleRequest(request, response);

        assertEquals("/vaadinServlet", response.getForwardedUrl());
    }

    @Test
    void unregisteringReplacedServlet_keepsCurrentServlet() throws Exception {
        SpringServlet replaced = servlet();
        SpringServlet current = servlet();
        SpringServletController.register(replaced);
        SpringServletController.register(current);
        SpringServletController.unregister(replaced);

        controller.handleRequest(request, response);

        verify(current).service((ServletRequest) request,
                (ServletResponse) response);
    }

    private SpringServlet servlet() {
        SpringServlet servlet = mock(SpringServlet.class);
        when(servlet.getServletContext()).thenReturn(servletContext);
        return servlet;
    }
}
