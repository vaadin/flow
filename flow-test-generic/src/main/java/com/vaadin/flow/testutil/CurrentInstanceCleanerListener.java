/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.testutil;

import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;

/**
 * JUnit Platform equivalent of {@link CurrentInstanceCleaner}. Removes any
 * CurrentInstance thread locals before running a test, preventing state leakage
 * between tests.
 * <p>
 * Registered automatically via ServiceLoader in
 * {@code META-INF/services/org.junit.platform.launcher.TestExecutionListener}.
 */
public class CurrentInstanceCleanerListener implements TestExecutionListener {
    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        if (testIdentifier.isTest()) {
            // Clear current instances before each test so a previous test does
            // not affect the test
            try {
                Class<?> cls = Class
                        .forName("com.vaadin.flow.internal.CurrentInstance");
                cls.getMethod("clearAll").invoke(null);
            } catch (Exception e) { // NOSONAR
                // Not a Flow module
            }
        }
    }
}
