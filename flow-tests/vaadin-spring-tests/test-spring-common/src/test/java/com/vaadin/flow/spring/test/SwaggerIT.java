/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.test;

import org.junit.Test;

public class SwaggerIT extends AbstractSpringTest {

    @Override
    protected String getTestPath() {
        return "/swagger-ui.html";
    }

    @Test
    public void swaggerUIShown() {
        open();
        // Swagger UI must render the application's own OpenAPI definition. The
        // page must not fall back to the bundled petstore demo, which would
        // mean the spec was not reachable (e.g. wrong URL behind a proxy) and
        // would make the test depend on external network availability.
        waitUntil(driver -> driver.getPageSource()
                .contains("OpenAPI definition"));
    }
}
