/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared;

import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.signals.SignalTestBase;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-time nullability tests for {@link SharedMapSignal}.
 * <p>
 * Each test method exercises a nullability pattern that NullAway checks at
 * compile time. The file compiling without errors IS the test. If nullability
 * annotations regress, compilation will fail.
 * <p>
 * The tests also pass at runtime as basic smoke tests.
 */
class SharedMapSignalNullabilityTest extends SignalTestBase {

    @Test
    void get_returnsNonNullMap() {
        var signal = new SharedMapSignal<>(String.class);
        // NullAway verifies get() returns non-null Map, so .size()
        // is safe without a null check
        Map<String, SharedValueSignal<String>> map = signal.peek();
        assertTrue(map.isEmpty());
    }

    @Test
    void put_nullable_acceptsNull() {
        SharedMapSignal<@Nullable String> signal = new SharedMapSignal<>(
                String.class);
        // NullAway verifies that put(key, null) is valid for a nullable
        // map signal
        signal.put("key", null);
    }
}
