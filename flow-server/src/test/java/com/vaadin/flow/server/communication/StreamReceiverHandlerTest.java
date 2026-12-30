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

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.server.ErrorHandler;
import com.vaadin.flow.server.HttpStatusCode;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.StreamReceiver;
import com.vaadin.flow.server.StreamResourceRegistry;
import com.vaadin.flow.server.StreamVariable;
import com.vaadin.flow.server.UploadException;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.ApplicationConstants;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StreamReceiverHandlerTest {

    private StreamReceiverHandler handler;
    @Mock
    private VaadinResponse response;
    @Mock
    private StreamVariable streamVariable;
    @Mock
    private StateNode stateNode;
    // @Mock
    private VaadinRequest request;
    @Mock
    private UI ui;
    @Mock
    private UIInternals uiInternals;
    @Mock
    private StateTree stateTree;
    @Mock
    private VaadinSession session;
    @Mock
    private OutputStream responseOutput;
    @Mock
    private StreamReceiver streamReceiver;
    @Mock
    private StreamResourceRegistry registry;
    @Mock
    private ErrorHandler errorHandler;

    private VaadinServletService mockService;

    private final int uiId = 123;
    private final int nodeId = 1233;
    private final String variableName = "name";
    private final String expectedSecurityKey = "key";

    private String contentLength;
    private ServletInputStream inputStream;
    private OutputStream outputStream;
    private String contentType;
    private List<Part> parts;

    private boolean isGetContentLengthLongCalled;
    private String requestCharacterEncoding;
    private String xFilenameHeader;

    private final List<UI> inErrorHandler = new ArrayList<>();

    private final List<Boolean> lockedInErrorHandler = new ArrayList<>();

    @BeforeEach
    void setup() throws Exception {
        contentLength = "6";
        inputStream = createInputStream("foobar");
        outputStream = mock(OutputStream.class);
        contentType = "foobar";
        parts = Collections.emptyList();
        MockitoAnnotations.initMocks(this);

        handler = new StreamReceiverHandler();

        mockService = new MockVaadinServletService();

        mockRequest();
        mockReceiverAndRegistry();
        mockUi();

        when(streamReceiver.getNode()).thenReturn(stateNode);
        when(stateNode.isAttached()).thenReturn(true);
        when(streamVariable.getOutputStream())
                .thenAnswer(invocationOnMock -> outputStream);
        when(response.getOutputStream()).thenReturn(responseOutput);

        trackSessionLock();
        when(session.getErrorHandler()).thenReturn(errorHandler);
        doAnswer(i -> {
            lockedInErrorHandler.add(session.hasLock());
            inErrorHandler.add(UI.getCurrent());
            return null;
        }).when(errorHandler).error(any());
    }

    @AfterEach
    void clearCurrentInstances() {
        CurrentInstance.clearAll();
    }

    private void trackSessionLock() {
        when(session.hasLock()).thenReturn(false);
        doAnswer(i -> when(session.hasLock()).thenReturn(true)).when(session)
                .lock();
        doAnswer(i -> when(session.hasLock()).thenReturn(false)).when(session)
                .unlock();
    }

    private void mockReceiverAndRegistry() {
        when(session.getResourceRegistry()).thenReturn(registry);
        when(registry.getResource(any()))
                .thenReturn(Optional.of(streamReceiver));
        when(streamReceiver.getId()).thenReturn(expectedSecurityKey);
        when(streamReceiver.getStreamVariable()).thenReturn(streamVariable);
    }

    private void mockRequest() throws IOException {
        HttpServletRequest servletRequest = mock(HttpServletRequest.class);
        when(servletRequest.getContentLength()).thenAnswer(
                invocationOnMock -> Integer.parseInt(contentLength));

        request = new VaadinServletRequest(servletRequest, mockService) {
            @Override
            public String getParameter(String name) {
                if ("restartApplication".equals(name)
                        || "ignoreRestart".equals(name)
                        || "closeApplication".equals(name)) {
                    return null;
                }
                return "1";
            }

            @Override
            public String getPathInfo() {
                return "/" + StreamRequestHandler.DYN_RES_PREFIX + uiId + "/"
                        + nodeId + "/" + variableName + "/"
                        + expectedSecurityKey;
            }

            @Override
            public String getMethod() {
                return "POST";
            }

            @Override
            public ServletInputStream getInputStream() throws IOException {
                return inputStream;
            }

            @Override
            public String getHeader(String name) {
                if ("content-length".equals(name.toLowerCase())) {
                    return contentLength;
                }
                if ("x-filename".equals(name.toLowerCase())) {
                    return xFilenameHeader;
                }
                if ("content-type".equals(name.toLowerCase())) {
                    return contentType;
                }
                return super.getHeader(name);
            }

            @Override
            public String getContentType() {
                return contentType;
            }

            @Override
            public Collection<Part> getParts()
                    throws IOException, ServletException {
                return parts;
            }

            @Override
            public long getContentLengthLong() {
                isGetContentLengthLongCalled = true;
                return 0;
            }

            @Override
            public String getCharacterEncoding() {
                return requestCharacterEncoding;
            }
        };
    }

    private ServletInputStream createInputStream(final String content) {
        return new ServletInputStream() {
            boolean finished = false;

            @Override
            public boolean isFinished() {
                return finished;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {

            }

            int counter = 0;
            byte[] msg = content.getBytes();

            @Override
            public int read() throws IOException {
                if (counter > msg.length + 1) {
                    throw new AssertionError(
                            "-1 was ignored by StreamReceiverHandler.");
                }

                if (counter >= msg.length) {
                    counter++;
                    finished = true;
                    return -1;
                }

                return msg[counter++];
            }
        };
    }

    private Part createPart(InputStream inputStream, String contentType,
            String name, long size) throws IOException {
        Part part = mock(Part.class);
        when(part.getInputStream()).thenReturn(inputStream);
        when(part.getContentType()).thenReturn(contentType);
        when(part.getSubmittedFileName()).thenReturn(name);
        when(part.getSize()).thenReturn(size);
        return part;
    }

    private void mockUi() {
        when(ui.getInternals()).thenReturn(uiInternals);
        when(uiInternals.getStateTree()).thenReturn(stateTree);
        when(stateTree.getNodeById(anyInt())).thenReturn(stateNode);
        when(session.getUIById(uiId)).thenReturn(ui);
        when(stateNode.getOwner()).thenReturn(stateTree);
        when(stateTree.getUI()).thenReturn(ui);
    }

    @Test
    void doHandleXhrFilePost_outputStreamGetterThrows_responseStatusIs500()
            throws IOException {
        doThrow(RuntimeException.class).when(streamVariable).getOutputStream();

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 1);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    @Test
    void doHandleXhrFilePost_outputStreamThrowsOnWrite_responseStatusIs500()
            throws IOException {

        doThrow(RuntimeException.class).when(outputStream).write(any(),
                anyInt(), anyInt());
        List<UI> inFailed = new ArrayList<>();
        doAnswer(i -> inFailed.add(UI.getCurrent())).when(streamVariable)
                .streamingFailed(any());

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 1);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
        assertEquals(List.of(ui), inFailed);
        verify(errorHandler).error(any());
        assertEquals(List.of(ui), inErrorHandler);
        assertEquals(List.of(true), lockedInErrorHandler);
        assertNull(UI.getCurrent());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void nodeDetached_errorHandlerCalledWithLockAndUI(boolean multipart)
            throws IOException {
        when(stateNode.isAttached()).thenReturn(false);

        if (multipart) {
            parts = List.of(createPart(createInputStream("foobar"),
                    "text/plain", "foobar.txt", 6));
            handler.doHandleMultipartFileUpload(session, request, response,
                    streamReceiver, stateNode);
        } else {
            handler.doHandleXhrFilePost(session, request, response,
                    streamReceiver, stateNode, 1);
        }

        verify(errorHandler).error(any());
        assertEquals(List.of(ui), inErrorHandler);
        assertEquals(List.of(true), lockedInErrorHandler);
        assertNull(UI.getCurrent());
    }

    @Test
    void doHandleXhrFilePost_happyPath_setContentTypeNoExplicitSetStatus()
            throws IOException {
        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 1);

        verify(response).setContentType(
                ApplicationConstants.CONTENT_TYPE_TEXT_HTML_UTF_8);
        verify(response, times(0)).setStatus(anyInt());
    }

    @Test
    void doHandleXhrFilePost_declaredSizeOverRequestSizeMax_nothingStreamed()
            throws IOException {
        handler.setRequestSizeMax(4);

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 6);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
        verify(streamVariable, never()).getOutputStream();
    }

    @Test
    void doHandleXhrFilePost_undeclaredSizeOverFileSizeMax_streamingFails()
            throws IOException {
        handler.setFileSizeMax(4);

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, -1);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
        verify(outputStream, never()).write(any(), anyInt(), anyInt());
        ArgumentCaptor<StreamVariable.StreamingErrorEvent> errorEvent = ArgumentCaptor
                .forClass(StreamVariable.StreamingErrorEvent.class);
        verify(streamVariable).streamingFailed(errorEvent.capture());
        assertInstanceOf(UploadFileSizeLimitExceededException.class,
                errorEvent.getValue().getException());
    }

    @Test
    void doHandleXhrFilePost_declaredSizeOverFileSizeMax_nothingStreamed()
            throws IOException {
        handler.setFileSizeMax(4);

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 6);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
        verify(streamVariable, never()).getOutputStream();
    }

    @Test
    void doHandleXhrFilePost_undeclaredSizeOverRequestSizeMax_streamingFails()
            throws IOException {
        handler.setRequestSizeMax(4);

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, -1);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
        verify(outputStream, never()).write(any(), anyInt(), anyInt());
        ArgumentCaptor<StreamVariable.StreamingErrorEvent> errorEvent = ArgumentCaptor
                .forClass(StreamVariable.StreamingErrorEvent.class);
        verify(streamVariable).streamingFailed(errorEvent.capture());
        assertInstanceOf(UploadSizeLimitExceededException.class,
                errorEvent.getValue().getException());
    }

    @Test
    void doHandleXhrFilePost_limitInSecondChunk_firstChunkWrittenThenStreamingFails()
            throws IOException {
        // The handler reads the body in 4 KB chunks
        int chunkSize = 4 * 1024;
        inputStream = createInputStream("x".repeat(chunkSize + 20));
        handler.setRequestSizeMax(chunkSize + 10);

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, -1);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
        verify(outputStream).write(any(), eq(0), eq(chunkSize));
        verify(outputStream, times(1)).write(any(), anyInt(), anyInt());
        ArgumentCaptor<StreamVariable.StreamingErrorEvent> errorEvent = ArgumentCaptor
                .forClass(StreamVariable.StreamingErrorEvent.class);
        verify(streamVariable).streamingFailed(errorEvent.capture());
        assertInstanceOf(UploadSizeLimitExceededException.class,
                errorEvent.getValue().getException());
        assertEquals(chunkSize, errorEvent.getValue().getBytesReceived());
    }

    @Test
    void doHandleXhrFilePost_undeclaredSizeAtRequestSizeMax_streamingFinishes()
            throws IOException {
        handler.setRequestSizeMax(6);

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, -1);

        verify(response, never()).setStatus(anyInt());
        verify(outputStream).write(any(), eq(0), eq(6));
        verify(streamVariable).streamingFinished(any());
    }

    @Test
    void doHandleMultipartFileUpload_noPart_uploadFailed_responseStatusIs500()
            throws IOException {
        handler.doHandleMultipartFileUpload(session, request, response,
                streamReceiver, stateNode);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    @Test
    void doHandleMultipartFileUpload_hasParts_uploadFailed_responseStatusIs500()
            throws IOException {
        contentType = "multipart/form-data; boundary=----WebKitFormBoundary7NsWHeCJVZNwi6ll";
        inputStream = createInputStream(
                "------WebKitFormBoundary7NsWHeCJVZNwi6ll\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"EBookJP.txt\"\n"
                        + "Content-Type: text/plain\n" + "\n" + "\n"
                        + "------WebKitFormBoundary7NsWHeCJVZNwi6ll--");
        doThrow(RuntimeException.class).when(outputStream).write(any(),
                anyInt(), anyInt());
        contentLength = "99";

        parts = new ArrayList<>();
        parts.add(createPart(createInputStream("foobar"), "text/plain",
                "EBookJP.txt", 6));

        handler.doHandleMultipartFileUpload(session, request, response,
                streamReceiver, stateNode);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    /**
     * Tests whether we get infinite loop if InputStream is already read
     * (#10096)
     */
    @Test
    void exceptionIsThrownOnUnexpectedEnd() throws IOException {
        contentType = "multipart/form-data; boundary=----WebKitFormBoundary7NsWHeCJVZNwi6ll";
        inputStream = createInputStream(
                "------WebKitFormBoundary7NsWHeCJVZNwi6ll\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"EBookJP.txt\"\n"
                        + "Content-Type: text/plain\n" + "\n" + "\n"
                        + "------WebKitFormBoundary7NsWHeCJVZNwi6ll--");
        contentLength = "99";

        handler.doHandleMultipartFileUpload(session, request, response, null,
                null);

        verify(response)
                .setStatus(HttpStatusCode.INTERNAL_SERVER_ERROR.getCode());
    }

    @Test
    void handleRequest_uiIsCurrentOnlyInStreamVariableCallbacks()
            throws IOException {
        // The UI comes from the node's owner, not from the request's UI id
        UI uiById = mock(UI.class);
        when(session.getUIById(uiId)).thenReturn(uiById);
        List<UI> inCallbacks = new ArrayList<>();
        doAnswer(i -> inCallbacks.add(UI.getCurrent())).when(streamVariable)
                .streamingStarted(any());
        doAnswer(i -> inCallbacks.add(UI.getCurrent())).when(streamVariable)
                .streamingFinished(any());
        when(streamVariable.listenProgress()).thenReturn(true);
        List<UI> inProgress = new ArrayList<>();
        doAnswer(i -> inProgress.add(UI.getCurrent())).when(streamVariable)
                .onProgress(any());
        List<UI> inWrite = new ArrayList<>();
        outputStream = new OutputStream() {
            @Override
            public void write(int b) {
                inWrite.add(UI.getCurrent());
            }

            @Override
            public void write(byte[] b, int off, int len) {
                inWrite.add(UI.getCurrent());
            }
        };

        handler.handleRequest(session, request, response, streamReceiver,
                String.valueOf(uiId), expectedSecurityKey);

        assertEquals(List.of(ui, ui), inCallbacks);
        assertFalse(inProgress.isEmpty());
        assertTrue(inProgress.stream().allMatch(ui::equals));
        assertFalse(inWrite.isEmpty());
        assertTrue(inWrite.stream().allMatch(Objects::isNull));
        assertNull(UI.getCurrent());
    }

    @Test
    void responseIsSentOnCorrectSecurityKey() throws IOException {
        handler.handleRequest(session, request, response, streamReceiver,
                String.valueOf(uiId), expectedSecurityKey);

        verify(responseOutput).close();
    }

    @Test
    void responseIsNotSentOnIncorrectSecurityKey() throws IOException {
        when(streamReceiver.getId()).thenReturn("another key expected");

        handler.handleRequest(session, request, response, streamReceiver,
                String.valueOf(uiId), expectedSecurityKey);

        verifyNoInteractions(responseOutput);
    }

    @Test
    void responseIsNotSentOnMissingSecurityKey() throws IOException {
        when(streamReceiver.getId()).thenReturn(null);

        handler.handleRequest(session, request, response, streamReceiver,
                String.valueOf(uiId), expectedSecurityKey);

        verifyNoInteractions(responseOutput);
    }

    @Test // Vaadin Spring #381
    void partsAreUsedDirectlyIfPresentWithoutParsingInput() throws IOException {
        contentType = "multipart/form-data; boundary=----WebKitFormBoundary7NsWHeCJVZNwi6ll";
        inputStream = createInputStream(
                "------WebKitFormBoundary7NsWHeCJVZNwi6ll\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"EBookJP.txt\"\n"
                        + "Content-Type: text/plain\n" + "\n" + "\n"
                        + "------WebKitFormBoundary7NsWHeCJVZNwi6ll--");
        outputStream = new ByteArrayOutputStream();
        contentLength = "99";
        final String fileName = "EBookJP.txt";
        final String contentType = "text/plain";

        parts = new ArrayList<>();
        parts.add(createPart(createInputStream("foobar"), contentType, fileName,
                6));

        handler.handleRequest(session, request, response, streamReceiver,
                String.valueOf(uiId), expectedSecurityKey);

        verify(responseOutput).close();
        ArgumentCaptor<StreamVariable.StreamingEndEvent> endEventArgumentCaptor = ArgumentCaptor
                .forClass(StreamVariable.StreamingEndEvent.class);
        verify(streamVariable)
                .streamingFinished(endEventArgumentCaptor.capture());
        assertEquals("foobar", new String(
                ((ByteArrayOutputStream) outputStream).toByteArray()));
        assertEquals(fileName, endEventArgumentCaptor.getValue().getFileName());
        assertEquals(contentType,
                endEventArgumentCaptor.getValue().getMimeType());

        verify(response).setContentType(
                ApplicationConstants.CONTENT_TYPE_TEXT_HTML_UTF_8);
        verify(response, times(0)).setStatus(anyInt());
    }

    @Test
    void handleFileUploadValidationAndData_inputStreamThrowsIOException_exceptionIsNotRethrown_exceptionIsNotHandlerByErrorHandler()
            throws UploadException {
        InputStream inputStream = new InputStream() {

            @Override
            public int read() throws IOException {
                throw new IOException();
            }
        };
        handler.handleFileUploadValidationAndData(session, inputStream,
                streamReceiver, null, null, 0, stateNode);

        verifyNoInteractions(errorHandler);
        verify(streamVariable).streamingFailed(any());
    }

    @Test
    void handleFileUploadValidationAndData_inputStreamThrowsIOExceptionOnClose_exceptionIsNotRethrown_exceptionIsNotHandlerByErrorHandler()
            throws UploadException {
        InputStream inputStream = new InputStream() {
            @Override
            public int read() {
                return -1;
            }

            @Override
            public void close() throws IOException {
                throw new IOException();
            }
        };
        handler.handleFileUploadValidationAndData(session, inputStream,
                streamReceiver, null, null, 0, stateNode);

        verifyNoInteractions(errorHandler);
    }

    @Test
    void doHandleMultipartFileUpload_IOExceptionIsThrown_exceptionIsNotRethrown_exceptionIsNotHandlerByErrorHandler()
            throws IOException, ServletException {
        VaadinServletRequest request = mock(VaadinServletRequest.class);
        doThrow(IOException.class).when(request).getParts();
        handler.doHandleMultipartFileUpload(session, request, response,
                streamReceiver, stateNode);
        verifyNoInteractions(errorHandler);
    }

    @Test
    void doHandleXhrFilePost_filenameFromHeader_extractedCorrectly()
            throws IOException {
        xFilenameHeader = "test.txt";
        outputStream = new ByteArrayOutputStream();

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 6);

        ArgumentCaptor<StreamVariable.StreamingEndEvent> endEventCaptor = ArgumentCaptor
                .forClass(StreamVariable.StreamingEndEvent.class);
        verify(streamVariable).streamingFinished(endEventCaptor.capture());
        assertEquals("test.txt", endEventCaptor.getValue().getFileName());
    }

    @Test
    void doHandleXhrFilePost_encodedFilename_decodedCorrectly()
            throws IOException {
        // encodeURIComponent("my file åäö.txt") in JavaScript
        xFilenameHeader = "my%20file%20%C3%A5%C3%A4%C3%B6.txt";
        outputStream = new ByteArrayOutputStream();

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 6);

        ArgumentCaptor<StreamVariable.StreamingEndEvent> endEventCaptor = ArgumentCaptor
                .forClass(StreamVariable.StreamingEndEvent.class);
        verify(streamVariable).streamingFinished(endEventCaptor.capture());
        assertEquals("my file åäö.txt",
                endEventCaptor.getValue().getFileName());
    }

    @Test
    void doHandleXhrFilePost_contentTypeFromHeader_extractedCorrectly()
            throws IOException {
        xFilenameHeader = "test.txt";
        contentType = "text/plain";
        outputStream = new ByteArrayOutputStream();

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 6);

        ArgumentCaptor<StreamVariable.StreamingEndEvent> endEventCaptor = ArgumentCaptor
                .forClass(StreamVariable.StreamingEndEvent.class);
        verify(streamVariable).streamingFinished(endEventCaptor.capture());
        assertEquals("text/plain", endEventCaptor.getValue().getMimeType());
    }

    @Test
    void doHandleXhrFilePost_missingContentTypeHeader_defaultsToUnknown()
            throws IOException {
        xFilenameHeader = "test.txt";
        contentType = null;
        outputStream = new ByteArrayOutputStream();

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 6);

        ArgumentCaptor<StreamVariable.StreamingEndEvent> endEventCaptor = ArgumentCaptor
                .forClass(StreamVariable.StreamingEndEvent.class);
        verify(streamVariable).streamingFinished(endEventCaptor.capture());
        assertEquals("unknown", endEventCaptor.getValue().getMimeType());
    }

    @Test
    void doHandleXhrFilePost_missingFilenameHeader_defaultsToUnknown()
            throws IOException {
        xFilenameHeader = null;
        outputStream = new ByteArrayOutputStream();

        handler.doHandleXhrFilePost(session, request, response, streamReceiver,
                stateNode, 6);

        ArgumentCaptor<StreamVariable.StreamingEndEvent> endEventCaptor = ArgumentCaptor
                .forClass(StreamVariable.StreamingEndEvent.class);
        verify(streamVariable).streamingFinished(endEventCaptor.capture());
        assertEquals("unknown", endEventCaptor.getValue().getFileName());
    }

}
