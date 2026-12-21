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
 * Computes a signal value based on other signals. The computation is
 * automatically re-run when any dependent signal changes.
 * <p>
 * Dependencies are automatically tracked - any signal whose value is accessed
 * during the computation becomes a dependency. The computation is lazy and only
 * runs when the signal value is accessed.
 *
 * @param <T>
 *            the computed value type
 * @see Signal#computed(SignalComputation)
 * @since 25.1
 */
@FunctionalInterface
public interface SignalComputation<T extends @Nullable Object>
        extends Serializable {
    /**
     * Computes the signal value, automatically tracking dependencies on other
     * signals.
     *
     * @return the computed value
     */
    T compute();
}
