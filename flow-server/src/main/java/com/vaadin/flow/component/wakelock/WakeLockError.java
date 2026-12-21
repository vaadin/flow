/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.wakelock;

import java.io.Serializable;
import java.util.Objects;

/**
 * Failure outcome reported to the consumer passed to
 * {@link WakeLock#request(com.vaadin.flow.function.SerializableConsumer)}.
 *
 * @param code
 *            machine-readable reason; never {@code null}
 * @param message
 *            human-readable detail suitable for diagnostics; never {@code null}
 *            but may be empty
 * @since 25.2
 */
public record WakeLockError(WakeLockErrorCode code,
        String message) implements Serializable {

    public WakeLockError {
        Objects.requireNonNull(code, "code must not be null");
        Objects.requireNonNull(message, "message must not be null");
    }
}
