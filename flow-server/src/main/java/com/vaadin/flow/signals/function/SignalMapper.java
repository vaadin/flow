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
 * Transforms a signal value into another value, creating a derived signal. The
 * transformation is applied every time the signal value is read.
 * <p>
 * The mapper can access other signal values during transformation, making the
 * resulting signal depend on those signals as well.
 *
 * @param <T>
 *            the input signal type
 * @param <R>
 *            the output signal type
 * @see Signal#map(SignalMapper)
 * @since 25.1
 */
@FunctionalInterface
public interface SignalMapper<T extends @Nullable Object, R extends @Nullable Object>
        extends Serializable {
    /**
     * Applies this mapper to transform a signal value.
     *
     * @param value
     *            the input value
     * @return the transformed value
     */
    R map(T value);
}
