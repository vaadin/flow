/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.signals.SignalTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Compile-time nullability tests for {@link SharedValueSignal}.
 * <p>
 * Each test method exercises a nullability pattern that NullAway checks at
 * compile time. The file compiling without errors IS the test. If nullability
 * annotations regress, compilation will fail.
 * <p>
 * The tests also pass at runtime as basic smoke tests.
 */
class SharedValueSignalNullabilityTest extends SignalTestBase {

    @Test
    void get_returnsNullable() {
        var signal = new SharedValueSignal<>("hello");
        @Nullable
        String value = signal.peek();
        // get() returns @Nullable T, so a null-check is required even for
        // non-null type parameters — NullAway enforces this
        if (value != null) {
            assertEquals(5, value.length());
        }
    }

    @Test
    void set_nonNull_requiresNonNull() {
        var signal = new SharedValueSignal<>("hello");
        // NullAway verifies that set() accepts a non-null String
        signal.set("world");
    }

    @Test
    void set_nullable_acceptsNull() {
        SharedValueSignal<@Nullable String> signal = new SharedValueSignal<>(
                String.class);
        // NullAway verifies that set(null) is valid for a nullable signal
        signal.set(null);
        assertNull(signal.peek());
    }

    @Test
    void replace_nullable_acceptsNull() {
        SharedValueSignal<@Nullable String> signal = new SharedValueSignal<>(
                String.class);
        signal.set("hello");
        // NullAway verifies that replace(null, ...) is valid for a nullable
        // signal
        signal.replace(null, "world");
        signal.replace("world", null);
    }
}
