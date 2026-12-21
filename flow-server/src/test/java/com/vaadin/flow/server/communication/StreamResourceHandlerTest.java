/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.vaadin.flow.server.HttpStatusCode;
import com.vaadin.flow.server.InputStreamFactory;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.MockVaadinSession;
import com.vaadin.flow.server.ServiceException;
import com.vaadin.flow.server.StreamResource;
import com.vaadin.flow.server.StreamResourceWriter;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletResponse;
import com.vaadin.tests.util.AlwaysLockedVaadinSession;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StreamResourceHandlerTest {

    private StreamResourceHandler handler = new StreamResourceHandler();
    private MockVaadinSession session;
    private VaadinServletRequest request;
    private VaadinServletResponse response;

    @BeforeEach
    void setUp() throws ServletException, ServiceException {
        VaadinService service = new MockVaadinServletService();

        session = new AlwaysLockedVaadinSession(service);
        request = Mockito.mock(VaadinServletRequest.class);
        ServletContext context = Mockito.mock(ServletContext.class);
        Mockito.when(request.getServletContext()).thenReturn(context);
        response = Mockito.mock(VaadinServletResponse.class);
    }

    @Test
    void inputStreamFactoryThrowsException_responseStatusIs500()
            throws IOException {
        StreamResource res = new StreamResource("readme.md",
                (InputStreamFactory) () -> {
                    throw new RuntimeException("Simulated-1");
                });
        try {
            handler.handleRequest(session, request, response, res);
        } catch (RuntimeException exception) {
            // Exception is expected; verify it's the same one we threw.
            assertEquals("Simulated-1", exception.getMessage());
        }
        Mockito.verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    @Test
    void inputStreamResourceWriterThrows_responseStatusIs500()
            throws IOException {
        StreamResource res = new StreamResource("readme.md",
                (StreamResourceWriter) (stream, session) -> {
                    throw new RuntimeException("Simulated-2");
                });
        try {
            handler.handleRequest(session, request, response, res);
        } catch (RuntimeException exception) {
            // Exception is expected; verify it's the same one we threw.
            assertEquals("Simulated-2", exception.getMessage());
        }
        Mockito.verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    @Test
    void inputStreamResourceWriterIsNull_responseStatusIs500()
            throws IOException {
        @SuppressWarnings("serial")
        StreamResource res = new StreamResource("readme.md",
                () -> new ByteArrayInputStream(new byte[0])) {
            @Override
            public StreamResourceWriter getWriter() {
                return null;
            }
        };
        try {
            handler.handleRequest(session, request, response, res);
        } catch (IOException ignore) {
            // Exception is expected
        }
        Mockito.verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    @Test
    void inputStreamResourceWriterAndResponseThrows_streamResourceWriterExceptionIsPropagated()
            throws IOException {
        ServletOutputStream servletOutputStream = Mockito
                .mock(ServletOutputStream.class);
        Mockito.when(response.getOutputStream())
                .thenReturn(servletOutputStream);
        Mockito.doThrow(new RuntimeException("Error on close"))
                .when(servletOutputStream).close();
        StreamResource res = new StreamResource("readme.md",
                (StreamResourceWriter) (stream, session) -> {
                    throw new RuntimeException("Simulated-3");
                });
        try {
            handler.handleRequest(session, request, response, res);
        } catch (RuntimeException exception) {
            assertEquals("Simulated-3", exception.getMessage());
        }
        Mockito.verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    @Test
    void inputStreamResourceHasHeader_headerIsWritten() throws IOException {
        StreamResource res = new StreamResource("readme.md",
                () -> new ByteArrayInputStream(new byte[0]));

        res.setHeader("foo", "bar");

        handler.handleRequest(session, request, response, res);

        Mockito.verify(response).setHeader("foo", "bar");
    }
}
