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
package com.vaadin.flow.test.cspstrict;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Assertions;
import org.openqa.selenium.JavascriptExecutor;

import com.vaadin.flow.testutil.junit6.AbstractBrowserIT;

/**
 * Base class for the integration tests of the strict Content Security Policy
 * module, on the shared {@link AbstractBrowserIT} of the test modules on JUnit
 * 6 (Jupiter).
 * <p>
 * Every test opens a view in the browser, which enforces the policy Vaadin
 * sends, and ends with {@link #assertNoCspViolations()}: the scenario of the
 * view is done when the browser reports nothing. The violations are collected
 * by the inline script that {@link CspViolationCollector} adds to every page.
 */
public abstract class AbstractCspStrictIT extends AbstractBrowserIT {

    /**
     * Port the application is served on. Failsafe passes the
     * {@code server.port} property of the pom as the {@code serverPort} system
     * property, and the same property is filtered into the
     * {@code application.properties} of the Spring Boot app, so overriding
     * {@code server.port} on the Maven command line moves both. The fallback is
     * for running a test from the IDE against an app started by Maven; it is
     * not the one of the shared base class because this module has a port of
     * its own.
     */
    private static final int PORT = Integer
            .parseInt(System.getProperty("serverPort", "8890"));

    /**
     * Gets the path of the view under test, starting with a "/".
     *
     * @return the path appended to {@link #getRootURL()}
     */
    protected abstract String getTestPath();

    /**
     * Opens the view under test.
     */
    protected void open() {
        getDriver().get(getRootURL() + getTestPath());
    }

    @Override
    protected String getRootURL() {
        return "http://" + getDeploymentHostname() + ":" + PORT;
    }

    /**
     * Fetches the bootstrap page of the view under test without a browser, to
     * check the response headers and the HTML as sent.
     *
     * @return the response
     */
    protected HttpResponse<String> fetchBootstrapPage()
            throws IOException, InterruptedException {
        return fetch(getTestPath());
    }

    /**
     * Fetches a page of the application without a browser, to check the
     * response headers and the HTML as sent.
     *
     * @param path
     *            the path of the page, starting with a "/"
     * @return the response
     */
    protected HttpResponse<String> fetch(String path)
            throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest
                    .newBuilder(URI.create(getRootURL() + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    /**
     * Asserts that the browser has not reported a Content Security Policy
     * violation since the page was opened. The failure message lists the
     * violations, each with the directive, the blocked URI, the source location
     * and a sample of the blocked content.
     */
    protected void assertNoCspViolations() {
        Object violations = ((JavascriptExecutor) getDriver())
                .executeScript("return JSON.stringify("
                        + CspViolationCollector.VIOLATIONS + ", null, 1)");
        // Qualified: TestBench's inherited assertEquals(WebElement, WebElement)
        // shadows the static import
        Assertions.assertEquals("[]", violations,
                "The browser reported Content Security Policy violations");
    }
}
