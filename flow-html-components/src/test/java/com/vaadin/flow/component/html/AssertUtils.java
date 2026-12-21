/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.html;

import java.util.Optional;

import org.junit.jupiter.api.Assertions;

/**
 * Assert utility class.
 */
class AssertUtils {

    /**
     * Asserts that two objects are equal. If they are not, an
     * {@link AssertionError} is thrown with the given message. If
     * <code>expected</code> and <code>actual</code> are <code>null</code>, they
     * are considered equal.
     *
     * If both <code>expected</code> and <code>actual</code> are arrays or are
     * <code>Optional</code>s wrapping arrays,
     * <code>Assertions#assertArrayEquals</code> is used to assert that the
     * arrays content is equal.
     *
     * @param expected
     *            expected value
     * @param actual
     *            actual value
     * @param message
     *            the identifying message for the {@link AssertionError}
     *            (<code>null</code> okay)
     */
    static void assertEquals(Object expected, Object actual, String message) {

        if (expected instanceof Optional && actual instanceof Optional) {
            expected = ((Optional) expected).orElseGet(() -> null);
            actual = ((Optional) actual).orElseGet(() -> null);
        }

        if (expected == actual) {
            // Null check.
            return;

        } else if (expected == null || actual == null) {
            Assertions.assertEquals(expected, actual, message);
        }

        if (expected.getClass().isArray() && actual.getClass().isArray()) {
            Assertions.assertArrayEquals((Object[]) expected, (Object[]) actual,
                    message);

        } else {
            Assertions.assertEquals(expected, actual, message);
        }
    }

}
