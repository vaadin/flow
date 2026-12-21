/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication;

/**
 * Exception thrown when multipart upload is attempted but the servlet is not
 * configured to handle multipart requests.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 25.0
 */
public class MultipartConfigurationException extends RuntimeException {

    /**
     * The standard error message explaining multipart configuration
     * requirements.
     */
    public static final String MULTIPART_CONFIG_MISSING_MESSAGE = "Multipart upload requires the servlet to be configured with @MultipartConfig annotation. "
            + "Note that Vaadin components use XHR (XMLHttpRequest) uploads by default since version 25.0, "
            + "which do not require multipart configuration. "
            + "If you need to support traditional multipart form uploads, "
            + "add @MultipartConfig to your servlet or configure multipart handling in web.xml.";

    /**
     * Constructs a new exception with a detailed message explaining the
     * configuration requirement.
     */
    public MultipartConfigurationException() {
        super(MULTIPART_CONFIG_MISSING_MESSAGE);
    }

    /**
     * Constructs a new exception with the standard message and a cause.
     *
     * @param cause
     *            the cause of this exception
     */
    public MultipartConfigurationException(Throwable cause) {
        super(MULTIPART_CONFIG_MISSING_MESSAGE, cause);
    }
}
