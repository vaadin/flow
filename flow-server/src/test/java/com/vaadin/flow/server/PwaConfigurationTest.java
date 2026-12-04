/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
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

    @PWA(name = "name", shortName = "shortName", iconPath = "/icons/custom.png")
    static class AppWithLeadingSlashIcon {
    }

    @Test
    void pwaIconPathWithLeadingSlash_slashIsIgnored() {
        PwaConfiguration pwaConfiguration = new PwaConfiguration(
                AppWithLeadingSlashIcon.class.getAnnotation(PWA.class));
        assertEquals("icons/custom.png", pwaConfiguration.getIconPath());
        assertEquals("/icons/custom.png", pwaConfiguration.relIconPath());
    }
}
