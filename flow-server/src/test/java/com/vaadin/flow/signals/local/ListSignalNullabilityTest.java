/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.local;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.signals.SignalTestBase;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-time nullability tests for {@link ListSignal}.
 * <p>
 * Each test method exercises a nullability pattern that NullAway checks at
 * compile time. The file compiling without errors IS the test. If nullability
 * annotations regress, compilation will fail.
 * <p>
 * The tests also pass at runtime as basic smoke tests.
 */
class ListSignalNullabilityTest extends SignalTestBase {

    @Test
    void get_returnsNonNullList() {
        var signal = new ListSignal<String>();
        // NullAway verifies get() returns non-null List, so .size()
        // is safe without a null check
        List<ValueSignal<String>> list = signal.peek();
        assertTrue(list.isEmpty());
    }

    @Test
    void insertFirst_nullable_acceptsNull() {
        ListSignal<@Nullable String> signal = new ListSignal<>();
        // NullAway verifies that insertFirst(null) is valid for a nullable
        // list signal
        signal.insertFirst(null);
    }

    @Test
    void insertedEntry_nullable_returnsNullable() {
        ListSignal<@Nullable String> signal = new ListSignal<>();
        ValueSignal<@Nullable String> entry = signal.insertFirst(null);
        @Nullable
        String value = entry.peek();
        // Must null-check — NullAway enforces this
        assertNull(value);
    }
}
