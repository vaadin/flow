/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication;

import java.io.IOException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.SystemMessages;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.VaadinSessionState;
import com.vaadin.flow.server.WrappedSession;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MetadataWriterTest {

    private UI ui;
    private VaadinSession session;
    private SystemMessages messages;

    @BeforeEach
    void setup() {
        ui = Mockito.mock(UI.class);
        session = Mockito.mock(VaadinSession.class);
        Mockito.when(ui.getSession()).thenReturn(session);
        messages = Mockito.mock(SystemMessages.class);
    }

    private void disableSessionExpirationMessages(SystemMessages messages) {
        when(messages.isSessionExpiredNotificationEnabled()).thenReturn(true);
        when(messages.getSessionExpiredMessage()).thenReturn(null);
        when(messages.getSessionExpiredCaption()).thenReturn(null);
    }

    @Test
    void writeAsyncTag() throws Exception {
        assertMetadataOutput(false, true, "{\"async\":true}");
    }

    @Test
    void writeRepaintTag() throws Exception {
        assertMetadataOutput(true, false, "{\"repaintAll\":true}");
    }

    @Test
    void writeRepaintAndAsyncTag() throws Exception {
        assertMetadataOutput(true, true,
                "{\"repaintAll\":true,\"async\":true}");
    }

    @Test
    void writeRedirectWithExpiredSession() throws Exception {
        disableSessionExpirationMessages(messages);

        assertMetadataOutput(false, false, "{}");
    }

    @Test
    void writeRedirectWithActiveSession() throws Exception {
        WrappedSession wrappedSession = mock(WrappedSession.class);
        when(session.getSession()).thenReturn(wrappedSession);

        disableSessionExpirationMessages(messages);

        assertMetadataOutput(false, false,
                "{\"timedRedirect\":{\"interval\":15,\"url\":\"\"}}");
    }

    @Test
    void writeAsyncWithSystemMessages() throws IOException {
        WrappedSession wrappedSession = mock(WrappedSession.class);
        when(session.getSession()).thenReturn(wrappedSession);

        disableSessionExpirationMessages(messages);

        assertMetadataOutput(false, true,
                "{\"async\":true,\"timedRedirect\":{\"interval\":15,\"url\":\"\"}}");
    }

    @Test
    void writeSessionExpiredTag_sessionIsOpen() throws Exception {
        Mockito.when(session.getState()).thenReturn(VaadinSessionState.OPEN);
        assertMetadataOutput(false, false, "{}");
    }

    @Test
    void writeSessionExpiredTag_sessionIsClosing() throws Exception {
        Mockito.when(session.getState()).thenReturn(VaadinSessionState.CLOSING);
        assertMetadataOutput(false, false, "{\"sessionExpired\":true}");

        Mockito.when(session.getState()).thenReturn(VaadinSessionState.CLOSED);
        assertMetadataOutput(false, false, "{\"sessionExpired\":true}");
    }

    @Test
    void writeSessionExpiredTag_sessionIsClosed() throws Exception {
        Mockito.when(session.getState()).thenReturn(VaadinSessionState.CLOSED);
        assertMetadataOutput(false, false, "{\"sessionExpired\":true}");
    }

    private void assertMetadataOutput(boolean repaintAll, boolean async,
            String expectedOutput) {
        ObjectNode meta = new MetadataWriter().createMetadata(ui, repaintAll,
                async, messages);
        assertEquals(expectedOutput, meta.toString());
    }

}
