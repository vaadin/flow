/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@TestPropertySource(properties = { "server.port = 1234" })
class DevModeBrowserLauncherNoPropertiesTest
        extends AbstractDevModeBrowserLauncherTest {

    @Test
    void getUrl_noProperties_givesUrlWithNoContextPathAndUrlMapping() {
        String url = DevModeBrowserLauncher.getUrl(app);
        assertEquals("http://localhost:1234/", url);
    }

}
