/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

/**
 * Exception indicating that the application configuration is incorrect.
 * <p>
 * Usually thrown if {@link com.vaadin.flow.component.page.AppShellConfigurator}
 * extending class has incorrent annotations.
 *
 * @since 1.0
 */
public class InvalidApplicationConfigurationException extends RuntimeException {

    /**
     * Constructs a new invalid application configuration runtime exception with
     * the specified detail message.
     *
     * @param message
     *            the detail message. The detail message is saved for later
     *            retrieval by the {@link #getMessage()} method.
     */
    public InvalidApplicationConfigurationException(String message) {
        super(message);
    }
}
