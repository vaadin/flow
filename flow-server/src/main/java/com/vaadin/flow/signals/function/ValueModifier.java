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
 * Receives the current value of a signal for in-place modification. Used with
 * reference signals to apply changes to mutable values while ensuring
 * dependents are properly notified of the change.
 * <p>
 * This is typically used when you have a mutable object stored in a signal and
 * want to modify it in place rather than replacing it with a new instance.
 *
 * @param <T>
 *            the value type
 * @since 25.1
 */
@FunctionalInterface
public interface ValueModifier<T extends @Nullable Object>
        extends Serializable {
    /**
     * Modifies the provided value in place.
     *
     * @param value
     *            the value to modify
     */
    void modify(T value);
}
