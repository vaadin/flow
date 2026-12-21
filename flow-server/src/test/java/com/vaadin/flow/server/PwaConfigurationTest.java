/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class PwaConfigurationTest {
    @Test
    // For https://github.com/vaadin/flow/issues/10148
    void pwaDefaultStartUrl_should_BeDotInsteadOfEmptyString() {
        PwaConfiguration pwaConfiguration = new PwaConfiguration();
        assertEquals(PwaConfiguration.DEFAULT_START_URL,
                pwaConfiguration.getStartUrl());
    }

    @PWA(name = "name", shortName = "shortName")
    static class App {
    }

    @Test
    void pwaOfflinePathEmpty_should_beDisabled() {
        PwaConfiguration pwaConfiguration = new PwaConfiguration(
                App.class.getAnnotation(PWA.class));
        assertFalse(pwaConfiguration.isOfflinePathEnabled());
        assertEquals("", pwaConfiguration.getOfflinePath());
    }
}
