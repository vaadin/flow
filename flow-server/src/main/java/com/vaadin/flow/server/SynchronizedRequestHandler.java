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
package com.vaadin.flow.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Serializable;
import java.util.Optional;

import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.internal.SessionLockScope;

/**
 * RequestHandler which takes care of locking and unlocking of the VaadinSession
 * automatically. The session is locked before
 * {@link #synchronizedHandleRequest(VaadinSession, VaadinRequest, VaadinResponse)}
 * is called and unlocked after it has completed.
 * <p>
 * The current instances, such as the current {@link UI}, are restored to what
 * they were before locking right after the session is unlocked, so the handler
 * can set the current UI for the work it does with the lock held, and nothing
 * that runs after the unlock sees that UI as current. If the handler or its
 * {@link ResponseWriter} throws, the UI the handler left current is made
 * current again while the session {@link ErrorHandler} and the
 * {@link VaadinRequestInterceptor#handleException request interceptors} handle
 * the exception, with the session locked. For this, an exception thrown while a
 * UI is current leaves
 * {@link #handleRequest(VaadinSession, VaadinRequest, VaadinResponse)} wrapped
 * in a {@link FailedUIRequestException} that {@link VaadinService} unwraps.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public abstract class SynchronizedRequestHandler implements RequestHandler {

    public static final int MAX_BUFFER_SIZE = 64 * 1024;

    /**
     * ResponseWriter is optionally returned by request handlers which implement
     * {@link SynchronizedRequestHandler#synchronizedHandleRequest(VaadinSession, VaadinRequest, VaadinResponse, String)}
     *
     * The ResponseWriter will be executed by
     * {@link #handleRequest(VaadinSession, VaadinRequest, VaadinResponse)}
     * without holding Vaadin session lock, and with the current instances
     * restored to what they were before the session was locked.
     * 
     * @since 24.5.6
     */
    @FunctionalInterface
    public interface ResponseWriter extends Serializable {
        void writeResponse() throws IOException;
    }

    /**
     * {@inheritDoc}
     * <p>
     * If handling fails while a UI is current, the exception is thrown wrapped
     * in a {@link FailedUIRequestException}, so that {@link VaadinService} can
     * show the error for that UI. A caller that handles the exception itself
     * can get the original exception with
     * {@link FailedUIRequestException#getCause()}.
     */
    @Override
    public boolean handleRequest(VaadinSession session, VaadinRequest request,
            VaadinResponse response) throws IOException {
        if (!canHandleRequest(request)) {
            return false;
        }

        if (session.isUILockingEnabled() && canHandleWithUILock()) {
            UI ui = session.getService().findUI(session, request);
            if (ui != null) {
                return handleRequestWithUILock(session, ui, request, response);
            }
            // UI not found: let the handler respond as before
        }

        if (isReadAndWriteOutsideSessionLock()) {
            BufferedReader reader = request.getReader();
            String requestBody;
            try {
                requestBody = reader == null ? null
                        : getRequestBody(reader,
                                getMaxRequestBodySize(request));
            } catch (RequestBodyTooLargeException e) {
                return rejectOversizedRequest(response, e);
            }
            Optional<ResponseWriter> responseWriter;
            UI handledUI = null;
            try (SessionLockScope lock = SessionLockScope.lock(session)) {
                try {
                    responseWriter = synchronizedHandleRequest(session, request,
                            response, requestBody);
                } finally {
                    handledUI = UI.getCurrent();
                    releaseUILocks(session);
                }
            } catch (IOException | RuntimeException e) {
                throw withFailedUI(e, handledUI);
            }
            if (responseWriter.isPresent()) {
                try {
                    responseWriter.get().writeResponse();
                } catch (IOException | RuntimeException e) {
                    throw withFailedUI(e, handledUI);
                }
            }
            return responseWriter.isPresent();
        } else {
            UI handledUI = null;
            try (SessionLockScope lock = SessionLockScope.lock(session)) {
                try {
                    return synchronizedHandleRequest(session, request,
                            response);
                } finally {
                    handledUI = UI.getCurrent();
                    releaseUILocks(session);
                }
            } catch (IOException | RuntimeException e) {
                throw withFailedUI(e, handledUI);
            }
        }
    }

    /*
     * The UI is the one that was current when the handler returned or threw, so
     * a failure from unlocking the session is wrapped with it too. The current
     * instances are restored before the exception reaches the error handling in
     * VaadinService, which unwraps it and makes the UI current again while it
     * holds the lock, so that the error handler still sees it.
     */
    private static RuntimeException withFailedUI(Exception failure, UI ui)
            throws IOException {
        if (ui != null && !(failure instanceof FailedUIRequestException)) {
            return new FailedUIRequestException(failure, ui);
        }
        if (failure instanceof IOException ioException) {
            throw ioException;
        }
        return (RuntimeException) failure;
    }

    /**
     * Handles the request for the given UI while holding only the UI lock, used
     * with {@link VaadinSession#isUILockingEnabled() UI locking}.
     */
    private boolean handleRequestWithUILock(VaadinSession session, UI ui,
            VaadinRequest request, VaadinResponse response) throws IOException {
        if (isReadAndWriteOutsideSessionLock()) {
            BufferedReader reader = request.getReader();
            String requestBody;
            try {
                requestBody = reader == null ? null
                        : getRequestBody(reader,
                                getMaxRequestBodySize(request));
            } catch (RequestBodyTooLargeException e) {
                return rejectOversizedRequest(response, e);
            }
            Optional<ResponseWriter> responseWriter;
            try (SessionLockScope lock = SessionLockScope.lockForUI(session,
                    ui)) {
                responseWriter = synchronizedHandleRequest(session, request,
                        response, requestBody);
            } catch (IOException | RuntimeException e) {
                throw withFailedUI(e, ui);
            }
            if (responseWriter.isPresent()) {
                try {
                    responseWriter.get().writeResponse();
                } catch (IOException | RuntimeException e) {
                    throw withFailedUI(e, ui);
                }
            }
            return responseWriter.isPresent();
        }
        try (SessionLockScope lock = SessionLockScope.lockForUI(session, ui)) {
            return synchronizedHandleRequest(session, request, response);
        } catch (IOException | RuntimeException e) {
            throw withFailedUI(e, ui);
        }
    }

    /**
     * Releases UI locks the current thread acquired while handling the request
     * with the session lock, e.g. for a UI created during bootstrap. Must be
     * called before the session lock is released.
     */
    private static void releaseUILocks(VaadinSession session) {
        if (!session.isUILockingEnabled()) {
            return;
        }
        for (UI ui : session.getUIs()) {
            UIInternals internals = ui.getInternals();
            while (internals.hasUILock()) {
                internals.unlockUI();
            }
        }
    }

    /**
     * Checks whether the request targets a single UI and can therefore be
     * handled while holding only the lock of that UI instead of the session
     * lock, when the session uses {@link VaadinSession#isUILockingEnabled() UI
     * locking}. The UI is resolved with
     * {@link VaadinService#findUI(VaadinSession, VaadinRequest)}. If no UI is
     * found, the request is handled with the session lock.
     * <p>
     * Handlers returning {@code true} must only access the state of that UI and
     * thread-safe session state.
     *
     * @return {@code true} if the UI lock is sufficient, {@code false} by
     *         default
     */
    protected boolean canHandleWithUILock() {
        return false;
    }

    /**
     * Identical to
     * {@link #handleRequest(VaadinSession, VaadinRequest, VaadinResponse)}
     * except the {@link VaadinSession} is locked before this is called and
     * unlocked after this has completed.
     *
     * @see #handleRequest(VaadinSession, VaadinRequest, VaadinResponse)
     * @param session
     *            The session for the request
     * @param request
     *            The request to handle
     * @param response
     *            The response object to which a response can be written.
     * @return true if a response has been written and no further request
     *         handlers should be called, otherwise false
     *
     * @throws IOException
     *             If an IO error occurred
     */
    public abstract boolean synchronizedHandleRequest(VaadinSession session,
            VaadinRequest request, VaadinResponse response) throws IOException;

    /**
     * Gets if request body should be read and the response written without
     * holding {@link VaadinSession} lock
     *
     * @return {@literal true} if
     *         {@link #synchronizedHandleRequest(VaadinSession, VaadinRequest, VaadinResponse, String)}
     *         should be called. Returns {@literal false} if
     *         {@link #synchronizedHandleRequest(VaadinSession, VaadinRequest, VaadinResponse)}
     *         should be called.
     * @since 24.5.6
     */
    public boolean isReadAndWriteOutsideSessionLock() {
        return false;
    }

    /**
     * Identical to
     * {@link #synchronizedHandleRequest(VaadinSession, VaadinRequest, VaadinResponse)}
     * except the {@link VaadinSession} is locked before this is called and the
     * response requestBody has been read before locking the session and is
     * provided as a separate parameter.
     *
     * @param session
     *            The session for the request
     * @param request
     *            The request to handle
     * @param response
     *            The response object to which a response can be written.
     * @param requestBody
     *            Request body pre-read from the request object
     * @return a ResponseWriter wrapped into an Optional, if this handler will
     *         write the response and no further request handlers should be
     *         called, otherwise an empty Optional. The ResponseWriter will be
     *         executed after the VaadinSession is unlocked.
     *
     * @throws IOException
     *             If an IO error occurred
     * @see #handleRequest(VaadinSession, VaadinRequest, VaadinResponse)
     * @since 24.5.6
     */
    public Optional<ResponseWriter> synchronizedHandleRequest(
            VaadinSession session, VaadinRequest request,
            VaadinResponse response, String requestBody)
            throws IOException, UnsupportedOperationException {
        throw new UnsupportedOperationException();
    }

    /**
     * Check whether a request may be handled by this handler. This can be used
     * as an optimization to avoid locking the session just to investigate some
     * method property. The default implementation just returns
     * <code>true</code> which means that all requests will be handled by
     * calling
     * {@link #synchronizedHandleRequest(VaadinSession, VaadinRequest, VaadinResponse)}
     * with the session locked.
     *
     * @param request
     *            the request to handle
     * @return <code>true</code> if the request handling should continue once
     *         the session has been locked; <code>false</code> if there's no
     *         need to lock the session since the request would still not be
     *         handled.
     */
    protected boolean canHandleRequest(VaadinRequest request) {
        return true;
    }

    /**
     * Reads the entire request body from the given reader without any size
     * limit.
     * <p>
     * Prefer {@link #getRequestBody(Reader, long)} on request-handling code
     * paths so that the configured maximum request body size is enforced.
     *
     * @param reader
     *            the reader to read the request body from
     * @return the request body as a string
     * @throws IOException
     *             if reading fails
     * @since 24.5.6
     */
    public static String getRequestBody(Reader reader) throws IOException {
        return getRequestBody(reader, -1L);
    }

    /**
     * Reads the request body from the given reader, rejecting it once it
     * exceeds {@code maxBodySize} characters.
     * <p>
     * The limit is enforced on the number of characters read from the reader.
     * For typical ASCII/UTF-8 JSON payloads this equals the number of bytes;
     * multi-byte content makes the effective byte limit larger.
     *
     * @param reader
     *            the reader to read the request body from
     * @param maxBodySize
     *            the maximum number of characters to read, or a negative number
     *            to read without any limit
     * @return the request body as a string
     * @throws IOException
     *             if reading fails
     * @throws RequestBodyTooLargeException
     *             if the body exceeds {@code maxBodySize} characters
     * @since 25.2.2
     */
    public static String getRequestBody(Reader reader, long maxBodySize)
            throws IOException {
        StringBuilder sb = new StringBuilder(MAX_BUFFER_SIZE);
        char[] buffer = new char[MAX_BUFFER_SIZE];
        long total = 0;

        while (true) {
            int read = reader.read(buffer);
            if (read == -1) {
                break;
            }
            total += read;
            if (maxBodySize >= 0 && total > maxBodySize) {
                throw new RequestBodyTooLargeException(maxBodySize);
            }
            sb.append(buffer, 0, read);
        }

        return sb.toString();
    }

    /**
     * Gets the configured maximum request body size for the given request, in
     * characters.
     *
     * @param request
     *            the request being handled
     * @return the maximum request body size in characters, or a negative number
     *         if the limit is disabled
     * @since 25.2.2
     */
    public static long getMaxRequestBodySize(VaadinRequest request) {
        return request.getService().getDeploymentConfiguration()
                .getMaxRequestBodySize();
    }

    private static boolean rejectOversizedRequest(VaadinResponse response,
            RequestBodyTooLargeException e) throws IOException {
        LoggerFactory.getLogger(SynchronizedRequestHandler.class)
                .warn("Rejected a request with a body larger than the "
                        + "configured maximum of {} characters",
                        e.getMaxBodySize());
        response.sendError(HttpStatusCode.REQUEST_ENTITY_TOO_LARGE.getCode(),
                e.getMessage());
        return true;
    }
}
