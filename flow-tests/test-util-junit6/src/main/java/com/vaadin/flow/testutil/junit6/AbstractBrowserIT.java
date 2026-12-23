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
package com.vaadin.flow.testutil.junit6;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.remote.RemoteWebDriver;

import com.vaadin.testbench.BrowserTestBase;
import com.vaadin.testbench.DriverSupplier;
import com.vaadin.testbench.IPAddress;
import com.vaadin.testbench.Parameters;

/**
 * Base class for the integration tests that run on the JUnit Platform.
 * <p>
 * This is the JUnit 6 (Jupiter) counterpart of the JUnit 4
 * {@code ChromeBrowserTest} in {@code flow-test-util}: it builds on TestBench's
 * {@link BrowserTestBase}, supplies a headless Chrome driver and adds the
 * navigation helpers {@link #open(String)} and {@link #getRootURL()}. Tests
 * annotate methods with {@link com.vaadin.testbench.BrowserTest @BrowserTest}.
 * <p>
 * With {@code -Dtest.use.hub=true}, as on bender.vaadin.com, the browser runs
 * on the Selenium hub named by
 * {@code -Dcom.vaadin.testbench.Parameters.hubHostname} instead, the same as
 * the JUnit 4 tests, and the application is opened through this machine's site
 * local address.
 */
public abstract class AbstractBrowserIT extends BrowserTestBase
        implements DriverSupplier {

    /**
     * Port the application is served on, read from the {@code serverPort}
     * system property that the root POM's failsafe configuration sets from
     * {@code server.port}, so that modules running in parallel do not share a
     * port.
     */
    public static final int SERVER_PORT = Integer
            .parseInt(System.getProperty("serverPort", "8888"));

    /**
     * Whether the browser runs on the Selenium hub, from the
     * {@code test.use.hub} system property that the JUnit 4 tests read too.
     */
    public static final boolean USE_HUB = Boolean.getBoolean("test.use.hub");

    /**
     * Supplies the Chrome driver used by TestBench: a remote one on the hub
     * when {@link #USE_HUB} is set, a local one otherwise. Both get the same
     * headless options as the JUnit 4 {@code ChromeBrowserTest}, so the tests
     * run reliably in CI and other headless/container environments.
     *
     * @return a configured Chrome {@link WebDriver}
     */
    @Override
    public WebDriver createDriver() {
        ChromeOptions options = createHeadlessChromeOptions();
        if (USE_HUB) {
            return new RemoteWebDriver(getHubURL(), options);
        }
        return new ChromeDriver(options);
    }

    private static ChromeOptions createHeadlessChromeOptions() {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new", "--disable-gpu",
                "--disable-backgrounding-occluded-windows");
        // Required when running in CI/containers that disable the Chrome
        // sandbox (no unprivileged user namespaces) and have a small /dev/shm.
        options.addArguments("--no-sandbox", "--disable-dev-shm-usage");
        return options;
    }

    private static URL getHubURL() {
        // Fall back to localhost, the @RunOnHub default, when no hub host
        // name is given, instead of "http://null:4444/wd/hub".
        String hostname = Parameters.getHubHostname();
        if (hostname == null || hostname.isBlank()) {
            hostname = "localhost";
        }
        String hub = "http://" + hostname + ":" + Parameters.getHubPort()
                + "/wd/hub";
        try {
            return URI.create(hub).toURL();
        } catch (MalformedURLException e) {
            throw new IllegalStateException("invalid hub URL " + hub, e);
        }
    }

    /**
     * Opens the given path on the test server and waits for the dev server to
     * be ready.
     * <p>
     * Waiting is required because in dev mode requests made while the frontend
     * bundle is still being built are answered with a placeholder page. That
     * page carries neither the view contents nor a Flow client, so navigating
     * without waiting makes element lookups and server side navigation, such as
     * forwarding, fail.
     *
     * @param path
     *            the path to open, starting with a "/"
     */
    protected void open(String path) {
        getDriver().get(getRootURL() + path);
        waitForDevServer();
    }

    /**
     * Returns the URL to the root of the server, with no trailing slash, e.g.
     * "http://localhost:8888".
     *
     * @return the URL to the root
     */
    protected String getRootURL() {
        return "http://" + getDeploymentHostname() + ":" + SERVER_PORT;
    }

    /**
     * Returns the host name the browser opens the application on: this
     * machine's site local address when the browser runs on the hub, as
     * {@code localhost} there is the hub itself, and {@code localhost}
     * otherwise.
     *
     * @return the host name of the application for the browser
     */
    protected String getDeploymentHostname() {
        return USE_HUB ? IPAddress.findSiteLocalAddress() : "localhost";
    }
}
