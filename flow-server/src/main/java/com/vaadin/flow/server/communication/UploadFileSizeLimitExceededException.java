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
 * Exception thrown when a single file in a multipart upload exceeds the
 * configured file size limit.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 25.0
 */
class UploadFileSizeLimitExceededException extends IOException {

    private final String fileName;
    private final long actualSize;
    private final long permittedSize;

    /**
     * Constructs a new exception with the specified file name, actual and
     * permitted sizes.
     *
     * @param fileName
     *            the name of the file that exceeded the limit
     * @param actualSize
     *            the actual size of the file
     * @param permittedSize
     *            the maximum permitted file size
     */
    public UploadFileSizeLimitExceededException(String fileName,
            long actualSize, long permittedSize) {
        super(String.format(
                "File '%s' size (%d bytes) exceeds the permitted maximum (%d bytes)",
                fileName, actualSize, permittedSize));
        this.fileName = fileName;
        this.actualSize = actualSize;
        this.permittedSize = permittedSize;
    }

    /**
     * Gets the name of the file that exceeded the limit.
     *
     * @return the file name
     */
    public String getFileName() {
        return fileName;
    }

    /**
     * Gets the actual size of the file.
     *
     * @return the actual size in bytes
     */
    public long getActualSize() {
        return actualSize;
    }

    /**
     * Gets the maximum permitted file size.
     *
     * @return the permitted size in bytes
     */
    public long getPermittedSize() {
        return permittedSize;
    }
}
