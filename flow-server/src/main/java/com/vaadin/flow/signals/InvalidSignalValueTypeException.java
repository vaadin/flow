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
 * Thrown when a value is written to a signal that cannot hold a value of that
 * type. This can happen when the value type has been erased from the generic
 * signature of the code that writes the value, which means that the value type
 * cannot be enforced by the compiler.
 * 
 * @since 25.2.11
 */
public class InvalidSignalValueTypeException extends IllegalArgumentException {
    /**
     * Creates a new exception with the given message.
     *
     * @param message
     *            a message describing the invalid value, not <code>null</code>
     */
    public InvalidSignalValueTypeException(String message) {
        super(message);
    }
}
