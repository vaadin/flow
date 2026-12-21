/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.io.IOException;

/**
 * Thrown when a client-to-server UIDL/RPC or push request body exceeds the
 * configured maximum size while it is being read.
 * <p>
 * Extends {@link IOException} so that it propagates through the existing
 * request-handling signatures. Request handlers translate this into an HTTP 413
 * (Request Entity Too Large) response, or, for push messages, into a refresh
 * and disconnect.
 *
 * @see com.vaadin.flow.function.DeploymentConfiguration#getMaxRequestBodySize()
 * @see SynchronizedRequestHandler#getRequestBody(java.io.Reader, long)
 * @since 25.2.2
 */
public class RequestBodyTooLargeException extends IOException {

    private final long maxBodySize;

    /**
     * Creates a new exception for a request body that exceeded the given
     * maximum size.
     *
     * @param maxBodySize
     *            the configured maximum request body size, in characters
     */
    public RequestBodyTooLargeException(long maxBodySize) {
        super("Request body exceeds the maximum allowed size of " + maxBodySize
                + " characters. The limit can be changed with the '"
                + InitParameters.SERVLET_PARAMETER_MAX_REQUEST_BODY_SIZE
                + "' configuration property (-1 disables it).");
        this.maxBodySize = maxBodySize;
    }

    /**
     * Gets the configured maximum request body size, in characters, that was
     * exceeded.
     *
     * @return the maximum request body size in characters
     */
    public long getMaxBodySize() {
        return maxBodySize;
    }
}
