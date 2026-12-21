/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.operations;

import java.io.Serializable;

import com.vaadin.flow.signals.Signal;

/**
 * The result of a put-if-absent operation. Contains information about whether a
 * new entry was created and a reference to the signal for the entry.
 *
 * @param <S>
 *            the signal type
 * @param created
 *            <code>true</code> if a new entry was inserted, <code>false</code>
 *            if the key already existed
 * @param entry
 *            the signal for the map entry, not <code>null</code>
 * @since 25.1
 */
public record PutIfAbsentResult<S extends Signal<?>>(boolean created,
        S entry) implements Serializable {
}
