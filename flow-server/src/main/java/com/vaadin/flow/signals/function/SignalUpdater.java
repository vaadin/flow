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

/**
 * 
 * Computes a new signal value based on the current value, enabling atomic
 * compare-and-swap updates with automatic retry on conflicts.
 * <p>
 * The updater function may be called multiple times if concurrent modifications
 * occur. It should be side-effect free to ensure correctness during retries.
 *
 * @param <T>
 *            the signal value type
 * @since 25.1
 */
@FunctionalInterface
public interface SignalUpdater<T extends @Nullable Object>
        extends Serializable {
    /**
     * Computes a new value based on the current value.
     *
     * @param currentValue
     *            the current signal value
     * @return the new value to set
     */
    T update(T currentValue);
}
