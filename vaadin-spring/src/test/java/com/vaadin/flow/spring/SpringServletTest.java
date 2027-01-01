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

import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.GenericApplicationContext;

import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.spring.instantiator.SpringInstantiatorTest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SpringServletTest {

    private final HttpServletResponse response = mock(
            HttpServletResponse.class);
    private final ServletOutputStream outputStream = mock(
            ServletOutputStream.class);
    private final PrintWriter writer = mock(PrintWriter.class);

    @Test
    void rootMappedServlet_registersForSpringMvcOnInit() throws Exception {
        SpringServlet servlet = initServlet(true,
                VaadinServletConfiguration.VAADIN_SERVLET_MAPPING);

        verify(servlet.getServletContext()).setAttribute(
                eq(SpringServletController.SERVLET_ATTRIBUTE), same(servlet));
    }

    @Test
    void rootMappedServlet_unregistersOnDestroy() throws Exception {
        SpringServlet servlet = initServlet(true,
                VaadinServletConfiguration.VAADIN_SERVLET_MAPPING);
        ServletContext servletContext = servlet.getServletContext();
        when(servletContext
                .getAttribute(SpringServletController.SERVLET_ATTRIBUTE))
                .thenReturn(servlet);

        servlet.destroy();

        verify(servletContext)
                .removeAttribute(SpringServletController.SERVLET_ATTRIBUTE);
    }

    @Test
    void rootMappedServletNotInitialized_destroyDoesNotThrow() {
        SpringServlet servlet = new SpringServlet(
                new GenericApplicationContext(), true);

        assertDoesNotThrow(servlet::destroy);
    }

    @ParameterizedTest
    @ValueSource(strings = { "/*", "/second/*" })
    void rootMappingServletMappedByApplication_doesNotRegisterOnInit(
            String mapping) throws Exception {
        assertNotRegistered(initServlet(true, mapping));
    }

    @Test
    void rootMappingServletWithoutRegistration_doesNotRegisterOnInit()
            throws Exception {
        assertNotRegistered(initServlet(true, (String[]) null));
    }

    @Test
    void notRootMappedServlet_doesNotRegisterOnInit() throws Exception {
        assertNotRegistered(initServlet(false,
                VaadinServletConfiguration.VAADIN_SERVLET_MAPPING));
    }

    private static void assertNotRegistered(SpringServlet servlet) {
        verify(servlet.getServletContext(), never()).setAttribute(
                eq(SpringServletController.SERVLET_ATTRIBUTE), any());
    }

    @Test
    void forward_closesOutputStreamThroughGivenResponse() throws IOException {
        when(response.getOutputStream()).thenReturn(outputStream);

        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.FORWARD, false), response);

        verify(outputStream).close();
        verify(response, never()).getWriter();
    }

    @Test
    void forwardWrittenWithWriter_closesWriter() throws IOException {
        when(response.getOutputStream())
                .thenThrow(new IllegalStateException("writer in use"));
        when(response.getWriter()).thenReturn(writer);

        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.FORWARD, false), response);

        verify(writer).close();
    }

    @Test
    void forwardToDisconnectedClient_doesNotThrow() throws IOException {
        when(response.getOutputStream()).thenReturn(outputStream);
        doThrow(new IOException("client went away")).when(outputStream).close();

        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.FORWARD, false), response);

        verify(outputStream).close();
    }

    @Test
    void forwardWithOutputStreamFailingToClose_doesNotFallBackToWriter()
            throws IOException {
        when(response.getOutputStream()).thenReturn(outputStream);
        doThrow(new IllegalStateException("already closed")).when(outputStream)
                .close();

        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.FORWARD, false), response);

        verify(response, never()).getWriter();
    }

    @Test
    void forwardWithFailingOutputStream_doesNotFallBackToWriter()
            throws IOException {
        when(response.getOutputStream())
                .thenThrow(new IOException("client went away"));

        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.FORWARD, false), response);

        verify(response, never()).getWriter();
    }

    @Test
    void forwardWithNeitherStreamNorWriterAvailable_doesNotThrow()
            throws IOException {
        when(response.getOutputStream())
                .thenThrow(new IllegalStateException("writer in use"));
        when(response.getWriter())
                .thenThrow(new IOException("client went away"));

        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.FORWARD, false), response);

        verify(response).getWriter();
    }

    @Test
    void asyncForward_leavesResponseOpen() {
        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.FORWARD, true), response);

        verifyNoInteractions(response);
    }

    @Test
    void directRequest_leavesResponseOpen() {
        SpringServlet.closeResponseAfterForward(
                request(DispatcherType.REQUEST, false), response);

        verifyNoInteractions(response);
    }

    private static HttpServletRequest request(DispatcherType type,
            boolean asyncStarted) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getDispatcherType()).thenReturn(type);
        when(request.isAsyncStarted()).thenReturn(asyncStarted);
        return request;
    }

    private static SpringServlet initServlet(boolean rootMapping,
            String... mappings) throws Exception {
        GenericApplicationContext context = new GenericApplicationContext();
        context.refresh();
        VaadinServletService service = (VaadinServletService) SpringInstantiatorTest
                .getService(context, new Properties(), rootMapping,
                        mappings == null ? null : List.of(mappings));
        return (SpringServlet) service.getServlet();
    }
}
