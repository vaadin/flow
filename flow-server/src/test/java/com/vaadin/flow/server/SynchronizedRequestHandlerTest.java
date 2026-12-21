/**
 * Copyright (C) 2024 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See {@literal <https://vaadin.com/commercial-license-and-service-terms>}  for the full
 * license.
 */
package com.vaadin.flow.server;

import java.io.StringReader;
import java.util.Arrays;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SynchronizedRequestHandlerTest {

    @Test
    public void getRequestBody_underLimit_readsBody() throws Exception {
        String body = repeat('a', 1000);
        assertEquals(body, SynchronizedRequestHandler
                .getRequestBody(new StringReader(body), 1000));
    }

    @Test
    public void getRequestBody_overLimit_throws() {
        String body = repeat('a', 1001);
        assertThrows(RequestBodyTooLargeException.class,
                () -> SynchronizedRequestHandler
                        .getRequestBody(new StringReader(body), 1000));
    }

    @Test
    public void getRequestBody_negativeLimit_readsWithoutLimit()
            throws Exception {
        String body = repeat('a', 200_000);
        assertEquals(body, SynchronizedRequestHandler
                .getRequestBody(new StringReader(body), -1));
    }

    private static String repeat(char c, int count) {
        char[] chars = new char[count];
        Arrays.fill(chars, c);
        return new String(chars);
    }
}
