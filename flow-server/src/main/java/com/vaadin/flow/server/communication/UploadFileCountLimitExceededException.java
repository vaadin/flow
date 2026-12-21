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
 * Exception thrown when the number of files in a multipart upload exceeds the
 * configured limit.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 25.0
 */
class UploadFileCountLimitExceededException extends IOException {

    private final long actualCount;
    private final long permittedCount;

    /**
     * Constructs a new exception with the specified actual and permitted file
     * counts.
     *
     * @param actualCount
     *            the actual number of files
     * @param permittedCount
     *            the maximum permitted number of files
     */
    public UploadFileCountLimitExceededException(long actualCount,
            long permittedCount) {
        super(String.format(
                "Upload file count (%d) exceeds the permitted maximum (%d)",
                actualCount, permittedCount));
        this.actualCount = actualCount;
        this.permittedCount = permittedCount;
    }

    /**
     * Gets the actual number of files in the upload.
     *
     * @return the actual file count
     */
    public long getActualCount() {
        return actualCount;
    }

    /**
     * Gets the maximum permitted number of files.
     *
     * @return the permitted file count
     */
    public long getPermittedCount() {
        return permittedCount;
    }
}
