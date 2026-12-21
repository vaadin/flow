/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.test;

import org.junit.Assert;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.openqa.selenium.By;

@Category(SpringBootOnly.class)
public class CoExistingSpringEndpointsIT extends AbstractSpringTest {

    @Override
    protected String getTestPath() {
        return "/";
    }

    @Test
    public void assertRoutesAndSpringEndpoint() {
        open();

        String nonExistingRoutePath = "non-existing-route";
        Assert.assertTrue(isElementPresent(By.id("main")));

        getDriver().get(getContextRootURL() + '/' + nonExistingRoutePath);

        Assert.assertTrue(getDriver().getPageSource().contains(String
                .format("Could not navigate to '%s'", nonExistingRoutePath)));

        getDriver().get(getContextRootURL() + "/oauth2/authorize");
        // This only asserts that Flow routes do not overwrite other spring
        // paths
        String pageSource = getDriver().getPageSource();
        Assert.assertTrue(
                whiteLabelPageError(pageSource) || jettyPageError(pageSource));
    }

    private static boolean whiteLabelPageError(String pageSource) {
        return pageSource.contains("Whitelabel Error Page")
                && pageSource.contains("type=Bad Request");
    }

    // ErrorMvcAutoConfiguration is not imported anymore if
    // spring-boot-web-sever is not present. This usually happens when packaging
    // the application as a WAR
    private static boolean jettyPageError(String pageSource) {
        return pageSource.contains("Jetty")
                && pageSource.contains("HTTP ERROR 400 [invalid_request]");
    }
}
