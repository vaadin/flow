/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.function;

import java.io.Serializable;
import java.util.function.IntFunction;

/**
 * An {@link IntFunction} that is also {@link Serializable}.
 *
 * @author Vaadin Ltd
 * @param <R>
 *            the type of the result of the function
 * @since 25.1
 */
@FunctionalInterface
public interface SerializableIntFunction<R>
        extends IntFunction<R>, Serializable {
}
