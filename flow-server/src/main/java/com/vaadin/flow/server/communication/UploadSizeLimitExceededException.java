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

/**
 * Exception thrown when the total size of a multipart upload request exceeds
 * the configured limit.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 25.0
 */
class UploadSizeLimitExceededException extends IOException {

    private final long actualSize;
    private final long permittedSize;

    /**
     * Constructs a new exception with the specified actual and permitted sizes.
     *
     * @param actualSize
     *            the actual size of the upload request
     * @param permittedSize
     *            the maximum permitted size
     */
    public UploadSizeLimitExceededException(long actualSize,
            long permittedSize) {
        super(String.format(
                "Upload request size (%d bytes) exceeds the permitted maximum (%d bytes)",
                actualSize, permittedSize));
        this.actualSize = actualSize;
        this.permittedSize = permittedSize;
    }

    /**
     * Gets the actual size of the upload request.
     *
     * @return the actual size in bytes
     */
    public long getActualSize() {
        return actualSize;
    }

    /**
     * Gets the maximum permitted size.
     *
     * @return the permitted size in bytes
     */
    public long getPermittedSize() {
        return permittedSize;
    }
}
