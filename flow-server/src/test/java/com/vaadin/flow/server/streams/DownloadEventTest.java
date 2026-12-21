/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.streams;

import java.io.IOException;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import com.vaadin.flow.internal.EncodeUtil;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.VaadinSession;

public class DownloadEventTest {
    private VaadinRequest request;
    private VaadinResponse response;
    private VaadinSession session;

    @Before
    public void setUp() throws IOException {
        request = Mockito.mock(VaadinRequest.class);
        response = Mockito.mock(VaadinResponse.class);
        session = Mockito.mock(VaadinSession.class);
    }

    @Test
    public void setFileName_nonEmptyFileName_setsContentDispositionFilenameQuotedToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        String fileName = "test.txt";
        downloadEvent.setFileName(fileName);
        Mockito.verify(response).setHeader("Content-Disposition",
                "attachment;" + " filename=\"" + fileName + "\"");
    }

    @Test
    public void setFileName_nonEmptyFileName_setsContentDispositionEncodedFilenameQuotedToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        String fileName = "test üñîçødë.txt";
        downloadEvent.setFileName(fileName);
        Mockito.verify(response).setHeader("Content-Disposition", "attachment;"
                + " filename=\"" + EncodeUtil.rfc2047Encode(fileName) + "\";"
                + " filename*=UTF-8''" + EncodeUtil.rfc5987Encode(fileName));
    }

    @Test
    public void setFileName_emptyFileName_setsContentDispositionToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        String fileName = "";
        downloadEvent.setFileName(fileName);
        Mockito.verify(response).setHeader("Content-Disposition", "attachment");
    }

    @Test
    public void setFileName_blankFileName_setsContentDispositionToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        String fileName = "   ";
        downloadEvent.setFileName(fileName);
        Mockito.verify(response).setHeader("Content-Disposition", "attachment");
    }

    @Test
    public void setFileName_nullFileName_doesNotSetContentDispositionToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.setFileName(null);
        Mockito.verify(response, Mockito.times(0))
                .setHeader(Mockito.anyString(), Mockito.anyString());
    }

    @Test
    public void setFileName_headerAlreadySet_doesNotOverrideHeader() {
        Mockito.when(response.containsHeader("Content-Disposition"))
                .thenReturn(true);
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.setFileName("test.txt");
        Mockito.verify(response, Mockito.times(0)).setHeader(
                Mockito.eq("Content-Disposition"), Mockito.anyString());
    }

    @Test
    public void inline_noFileName_setsContentDispositionInlineToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.inline();
        Mockito.verify(response).setHeader("Content-Disposition", "inline");
    }

    @Test
    public void inline_withASCIIFileName_setsContentDispositionInlineWithFilenameToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        String fileName = "document.pdf";
        downloadEvent.inline(fileName);
        Mockito.verify(response).setHeader("Content-Disposition",
                "inline; filename=\"" + fileName + "\"");
    }

    @Test
    public void inline_withNonASCIIFileName_setsContentDispositionInlineWithEncodedFilenameToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        String fileName = "dökümänt üñîçødë.pdf";
        downloadEvent.inline(fileName);
        Mockito.verify(response).setHeader("Content-Disposition",
                "inline;" + " filename=\"" + EncodeUtil.rfc2047Encode(fileName)
                        + "\";" + " filename*=UTF-8''"
                        + EncodeUtil.rfc5987Encode(fileName));
    }

    @Test
    public void inline_nullFileName_setsContentDispositionInlineToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.inline(null);
        Mockito.verify(response).setHeader("Content-Disposition", "inline");
    }

    @Test
    public void inline_emptyFileName_setsContentDispositionInlineToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.inline("");
        Mockito.verify(response).setHeader("Content-Disposition", "inline");
    }

    @Test
    public void inline_blankFileName_setsContentDispositionInlineToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.inline("   ");
        Mockito.verify(response).setHeader("Content-Disposition", "inline");
    }

    @Test
    public void inline_headerAlreadySet_doesNotOverrideHeader() {
        Mockito.when(response.containsHeader("Content-Disposition"))
                .thenReturn(true);
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.inline();
        Mockito.verify(response, Mockito.times(0)).setHeader(
                Mockito.eq("Content-Disposition"), Mockito.anyString());
    }

    @Test
    public void inline_withFileNameHeaderAlreadySet_doesNotOverrideHeader() {
        Mockito.when(response.containsHeader("Content-Disposition"))
                .thenReturn(true);
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        downloadEvent.inline("test.pdf");
        Mockito.verify(response, Mockito.times(0)).setHeader(
                Mockito.eq("Content-Disposition"), Mockito.anyString());
    }

    @Test
    public void setContentType_setsContentTypeToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        String contentType = "application/pdf";
        downloadEvent.setContentType(contentType);
        Mockito.verify(response).setContentType(contentType);
    }

    @Test
    public void setContentLenght_setsContentLengthToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        int contentLength = 1024;
        downloadEvent.setContentLength(contentLength);
        Mockito.verify(response).setContentLengthLong(contentLength);
    }

    @Test
    public void setContentLenght_unknownLength_doesNotSetContentLengthToResponse() {
        DownloadEvent downloadEvent = new DownloadEvent(request, response,
                session, null);
        int contentLength = -1;
        downloadEvent.setContentLength(contentLength);
        Mockito.verify(response, Mockito.times(0))
                .setContentLengthLong(contentLength);
    }
}
