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
 * Thrown when a computed signal or effect action does not read any signal
 * values. Computed signals and effects must read at least one signal to
 * establish reactive dependencies, otherwise they will never recompute or
 * re-run.
 * 
 * @since 25.1
 */
public class MissingSignalUsageException extends IllegalStateException {
    /**
     * Creates a new exception with the given message.
     *
     * @param message
     *            a message describing the context, not <code>null</code>
     */
    public MissingSignalUsageException(String message) {
        super(message);
    }
}
