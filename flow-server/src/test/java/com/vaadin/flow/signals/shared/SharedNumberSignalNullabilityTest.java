/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.signals.SignalTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Compile-time nullability tests for {@link SharedNumberSignal}.
 * <p>
 * Each test method exercises a nullability pattern that NullAway checks at
 * compile time. The file compiling without errors IS the test. If nullability
 * annotations regress, compilation will fail.
 * <p>
 * The tests also pass at runtime as basic smoke tests.
 */
class SharedNumberSignalNullabilityTest extends SignalTestBase {

    @Test
    void get_returnsNonNull() {
        var signal = new SharedNumberSignal(42);
        // NullAway verifies get() returns non-null Double, so unboxing
        // is safe without a null check
        double value = signal.peek();
        assertEquals(42.0, value);
    }
}
