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

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.signals.Signal;

/**
 * Supplies a value within a specific context such as a transaction or
 * lock-protected block.
 * <p>
 * This is used when the result of an operation needs to be returned, such as in
 * transactional operations where you want to both modify signals and return a
 * value.
 *
 * @param <T>
 *            the supplied value type
 * @see Signal#runInTransaction(ValueSupplier)
 * @see Signal#runWithoutTransaction(ValueSupplier)
 * @see Signal#untracked(ValueSupplier)
 * @since 25.1
 */
@FunctionalInterface
public interface ValueSupplier<T extends @Nullable Object>
        extends Serializable {
    /**
     * Supplies a value.
     *
     * @return the supplied value
     */
    T supply();
}
