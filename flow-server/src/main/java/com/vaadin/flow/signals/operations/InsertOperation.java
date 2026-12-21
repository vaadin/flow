/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.operations;

import java.util.Objects;

import com.vaadin.flow.signals.Signal;

/**
 * An operation that inserts a new child signal into a list or map. In addition
 * to the regular signal operation, there's also direct access to the newly
 * inserted child signal.
 *
 * @param <T>
 *            the type of the newly inserted signal
 * @since 25.1
 */
public class InsertOperation<T extends Signal<?>>
        extends SignalOperation<Void> {

    private final T newSignal;

    /**
     * Creates a new insert operation based on the new signal instance.
     *
     * @param newSignal
     *            the new signal instance, not <code>null</code>
     */
    public InsertOperation(T newSignal) {
        this.newSignal = Objects.requireNonNull(newSignal);
    }

    /**
     * Gets the newly inserted signal instance. The instance can be used
     * immediately even in cases where the result of the operation is not
     * immediately confirmed.
     *
     * @return the newly inserted signal instance, not <code>null</code>
     */
    public T signal() {
        return newSignal;
    }
}
