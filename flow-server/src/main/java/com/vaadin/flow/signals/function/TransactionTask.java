/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.function;

import java.io.Serializable;

import com.vaadin.flow.signals.Signal;

/**
 * Represents a task to be executed within a signal transaction context. All
 * signal operations performed within the task will be staged and atomically
 * committed at the end of the transaction.
 * <p>
 * The transaction will fail and not apply any of the commands if any of the
 * commands fail. Reading a signal value within a transaction makes the
 * transaction depend on that value, causing the transaction to fail if the
 * signal value is changed concurrently.
 *
 * @see Signal#runInTransaction(TransactionTask)
 * @see Signal#runInTransaction(ValueSupplier)
 * @since 25.1
 */
@FunctionalInterface
public interface TransactionTask extends Serializable {
    /**
     * Executes the task within a transaction context.
     */
    void execute();
}
