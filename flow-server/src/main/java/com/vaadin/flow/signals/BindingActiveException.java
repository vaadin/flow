/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals;

/**
 * Exception indicating that an operation could not be performed because a
 * binding is active.
 * 
 * @since 25.1
 */
public class BindingActiveException extends IllegalStateException {

    /**
     * Creates a new exception with a default message.
     */
    public BindingActiveException() {
        super("Operation could not be performed because a binding is active.");
    }

    /**
     * Creates a new exception with a custom message.
     *
     * @param message
     *            the custom message
     */
    public BindingActiveException(String message) {
        super(message);
    }
}
