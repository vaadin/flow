/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.operations;

import org.jspecify.annotations.Nullable;

/**
 * A signal operation representing a transaction and the return value from the
 * transaction callback. The {@link #result()} for a transaction doesn't carry
 * any value. Note that in the case of write-through transactions, the result
 * will always be successful even if operations applied within the transaction
 * were not successful.
 *
 * @param <T>
 *            the transaction return value type
 * @since 25.1
 */
public class TransactionOperation<T extends @Nullable Object>
        extends SignalOperation<Void> {
    private final @Nullable T returnValue;

    /**
     * Creates a new transaction operation with the provided return value.
     *
     * @param returnValue
     *            the transaction callback return value
     */
    public TransactionOperation(@Nullable T returnValue) {
        this.returnValue = returnValue;
    }

    /**
     * Gets the return value from the transaction callback. <code>null</code> is
     * used as the return value when the the transaction callback is a
     * {@link Runnable}.
     *
     * @return the operation callback return value
     */
    public @Nullable T returnValue() {
        return returnValue;
    }
}
