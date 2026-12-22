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
package com.vaadin.flow.testutil;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.remote.DesiredCapabilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChromeBrowserTestTest {

    @Test
    void getHubBrowsersToTest_updatedChromeOptionsApplied() {
        ChromeBrowserTest test = new ChromeBrowserTest() {
            @Override
            protected void updateHeadlessChromeOptions(
                    ChromeOptions chromeOptions) {
                PushConnectionTracker.enable(chromeOptions);
            }
        };

        List<DesiredCapabilities> capabilities = test.getHubBrowsersToTest();

        assertEquals(1, capabilities.size());
        DesiredCapabilities chrome = capabilities.get(0);
        assertNotNull(chrome.getCapability("goog:loggingPrefs"));
        Map<?, ?> chromeOptions = (Map<?, ?>) chrome
                .getCapability(ChromeOptions.CAPABILITY);
        assertTrue(((List<?>) chromeOptions.get("args"))
                .contains("--headless=new"));
        assertNotNull(chromeOptions.get("perfLoggingPrefs"));
    }
}
