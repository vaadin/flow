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

@TestPropertySource(properties = { "server.port = 1235",
        "vaadin.urlMapping=/ui/*" })
class DevModeBrowserLauncherVaadinMappingTest
        extends AbstractDevModeBrowserLauncherTest {

    @Test
    void getUrl_withUrlMapping_givesUrlWithUrlMappingAndNoContextPath() {
        String url = DevModeBrowserLauncher.getUrl(app);
        assertEquals("http://localhost:1235/ui/", url);
    }

}
