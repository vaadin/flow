/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.impl;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.SignalTestBase;
import com.vaadin.flow.signals.local.ValueSignal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Compile-time nullability tests for {@link Signal} interface methods
 * ({@code map}, {@code computed}, {@code not}).
 * <p>
 * Each test method exercises a nullability pattern that NullAway checks at
 * compile time. The file compiling without errors IS the test. If nullability
 * annotations regress, compilation will fail.
 * <p>
 * The tests also pass at runtime as basic smoke tests.
 */
class ComputedSignalNullabilityTest extends SignalTestBase {

    @Test
    void map_returnsNullable() {
        var signal = new ValueSignal<>("hello");
        Signal<Integer> mapped = signal.map(String::length);
        @Nullable
        Integer length = mapped.peek();
        // get() returns @Nullable T — NullAway enforces a null-check
        if (length != null) {
            assertEquals(5, (int) length);
        }
    }

    @Test
    void map_nonNullToNullable_resultIsNullable() {
        var signal = new ValueSignal<>("hello");
        Signal<@Nullable String> mapped = signal
                .map(s -> s.isEmpty() ? null : s);
        @Nullable
        String value = mapped.peek();
        // Must null-check — NullAway enforces this
        if (value != null) {
            assertEquals("hello", value);
        }
    }

    @Test
    void computed_returnsNullable() {
        var signal = new ValueSignal<>("hello");
        Signal<Integer> computed = Signal.computed(() -> {
            @Nullable
            String value = signal.get();
            return value != null ? value.length() : 0;
        });
        @Nullable
        Integer length = computed.peek();
        // get() returns @Nullable T — NullAway enforces a null-check
        if (length != null) {
            assertEquals(5, (int) length);
        }
    }

    @Test
    void not_returnsNullable() {
        var signal = new ValueSignal<>(true);
        Signal<Boolean> negated = Signal.not(signal);
        @Nullable
        Boolean value = negated.peek();
        // get() returns @Nullable T — NullAway enforces a null-check
        if (value != null) {
            assertFalse(value);
        }
    }
}
