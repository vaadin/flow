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
import java.util.concurrent.Executor;

/**
 * An {@link Executor} that is also {@link Serializable}.
 *
 * @author Vaadin Ltd
 * @since 25.1
 */
@FunctionalInterface
public interface SerializableExecutor extends Executor, Serializable {
}
