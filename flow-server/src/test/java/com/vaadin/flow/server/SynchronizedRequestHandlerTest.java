/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.io.StringReader;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SynchronizedRequestHandlerTest {

    @Test
    void getRequestBody_underLimit_readsBody() throws Exception {
        String body = "a".repeat(1000);
        assertEquals(body, SynchronizedRequestHandler
                .getRequestBody(new StringReader(body), 1000));
    }

    @Test
    void getRequestBody_overLimit_throws() {
        String body = "a".repeat(1001);
        assertThrows(RequestBodyTooLargeException.class,
                () -> SynchronizedRequestHandler
                        .getRequestBody(new StringReader(body), 1000));
    }

    @Test
    void getRequestBody_negativeLimit_readsWithoutLimit() throws Exception {
        String body = "a".repeat(200_000);
        assertEquals(body, SynchronizedRequestHandler
                .getRequestBody(new StringReader(body), -1));
    }
}
