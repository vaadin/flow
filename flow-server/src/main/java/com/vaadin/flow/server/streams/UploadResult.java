/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.streams;

import java.io.Serializable;

import com.vaadin.flow.server.VaadinResponse;

/**
 * Represents the result of an upload operation.
 * <p>
 * This record encapsulates the outcome of processing an upload request,
 * including whether it was successful, the response object, and any exception
 * that may have occurred.
 *
 * @param success
 *            {@code true} if the upload was successful, {@code false} otherwise
 * @param response
 *            the response object for the upload request
 * @param exception
 *            the exception that caused the failure, or {@code null} if
 *            successful or no exception available
 */
public record UploadResult(boolean success, VaadinResponse response,
        Exception exception) implements Serializable {

    /**
     * Creates an upload result without an exception.
     *
     * @param success
     *            {@code true} if the upload was successful, {@code false}
     *            otherwise
     * @param response
     *            the response object for the upload request
     */
    public UploadResult(boolean success, VaadinResponse response) {
        this(success, response, null);
    }
}
