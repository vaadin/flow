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
 * Thrown when a signal value is read in a context where signal usage is not
 * allowed. For example, bean-level validators in a {@code Binder} cannot use
 * signals since they are not run inside a reactive effect.
 * 
 * @since 25.1
 */
public class DeniedSignalUsageException extends IllegalStateException {
    /**
     * Creates a new exception with the given message.
     *
     * @param message
     *            a message describing the context, not <code>null</code>
     */
    public DeniedSignalUsageException(String message) {
        super(message);
    }
}
