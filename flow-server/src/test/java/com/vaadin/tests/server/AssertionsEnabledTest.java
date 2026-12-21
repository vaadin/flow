/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.tests.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AssertionsEnabledTest {
    @Test
    void testAssertionsEnabled() {
        boolean assertFailed = false;
        try {
            assert false;
        } catch (AssertionError e) {
            assertFailed = true;
        } finally {
            assertTrue(assertFailed,
                    "Unit tests should be run with assertions enabled");
        }
    }
}
