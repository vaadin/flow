/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.signals.SignalTestBase;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-time nullability tests for {@link SharedListSignal}.
 * <p>
 * Each test method exercises a nullability pattern that NullAway checks at
 * compile time. The file compiling without errors IS the test. If nullability
 * annotations regress, compilation will fail.
 * <p>
 * The tests also pass at runtime as basic smoke tests.
 */
class SharedListSignalNullabilityTest extends SignalTestBase {

    @Test
    void get_returnsNonNullList() {
        var signal = new SharedListSignal<>(String.class);
        // NullAway verifies get() returns non-null List, so .size()
        // is safe without a null check
        List<SharedValueSignal<String>> list = signal.peek();
        assertTrue(list.isEmpty());
    }

    @Test
    void insertLast_nullable_acceptsNull() {
        SharedListSignal<@Nullable String> signal = new SharedListSignal<>(
                String.class);
        // NullAway verifies that insertLast(null) is valid for a nullable
        // list signal
        signal.insertLast(null);
    }
}
