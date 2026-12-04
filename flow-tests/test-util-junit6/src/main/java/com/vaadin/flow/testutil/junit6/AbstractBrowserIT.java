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

import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URI;
import java.net.URL;
import java.util.Collections;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.remote.RemoteWebDriver;

import com.vaadin.testbench.BrowserTestBase;
import com.vaadin.testbench.DriverSupplier;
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
 * The tests run on a local headless Chrome by default. With
 * {@code -Dtest.use.hub=true} they run on the Selenium hub named by
 * {@code -Dcom.vaadin.testbench.Parameters.hubHostname} (default
 * {@code localhost}) and {@code -Dcom.vaadin.testbench.Parameters.hubPort}
 * (default {@code 4444}), as the JUnit 4 tests do. The browser on the hub runs
 * on another machine, so it opens the application at this machine's site-local
 * address instead of at {@code localhost}, and the application must listen on
 * that address.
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
     * System property that, set to {@code true}, runs the tests on the Selenium
     * hub instead of on a local Chrome. It is the same property as the JUnit 4
     * {@code AbstractTestBenchTest.USE_HUB_PROPERTY}.
     */
    public static final String USE_HUB_PROPERTY = "test.use.hub";

    /**
     * Whether the tests run on the Selenium hub, read from
     * {@value #USE_HUB_PROPERTY}.
     */
    public static final boolean USE_HUB = Boolean.getBoolean(USE_HUB_PROPERTY);

    /**
     * Supplies the Chrome driver used by TestBench: a local one, or a remote
     * one on the hub when {@link #USE_HUB} is set. The same headless options as
     * the JUnit 4 {@code ChromeBrowserTest} are applied in both cases so the
     * tests run reliably in CI and other headless/container environments.
     *
     * @return a configured Chrome {@link WebDriver}
     */
    @Override
    public WebDriver createDriver() {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new", "--disable-gpu",
                "--disable-backgrounding-occluded-windows");
        // Required when running in CI/containers that disable the Chrome
        // sandbox (no unprivileged user namespaces) and have a small /dev/shm.
        options.addArguments("--no-sandbox", "--disable-dev-shm-usage");
        if (USE_HUB) {
            return new RemoteWebDriver(getHubURL(), options);
        }
        return new ChromeDriver(options);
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
     * Returns the host name that the browser uses to reach the application:
     * {@code localhost} for a local browser, and this machine's site-local
     * address for a browser on the hub.
     *
     * @return the host name to use in the URLs that the browser opens
     */
    protected String getDeploymentHostname() {
        return USE_HUB ? getCurrentHostAddress() : "localhost";
    }

    /**
     * Returns the first site-local address (10.0.0.0/8, 172.16.0.0/12 or
     * 192.168.0.0/16) of an active network interface of this machine that is
     * not a loopback or virtual interface.
     *
     * @return the address, as a string
     * @throws IllegalStateException
     *             if there is no such address
     */
    public static String getCurrentHostAddress() {
        try {
            for (NetworkInterface nwInterface : Collections
                    .list(NetworkInterface.getNetworkInterfaces())) {
                if (!nwInterface.isUp() || nwInterface.isLoopback()
                        || nwInterface.isVirtual()) {
                    continue;
                }
                for (InetAddress address : Collections
                        .list(nwInterface.getInetAddresses())) {
                    if (!address.isLoopbackAddress()
                            && address.isSiteLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            throw new IllegalStateException("Could not find the host address",
                    e);
        }
        throw new IllegalStateException("No compatible (10.0.0.0/8, "
                + "172.16.0.0/12, 192.168.0.0/16) IP address found.");
    }

    private static URL getHubURL() {
        String hostname = Parameters.getHubHostname();
        if (hostname == null || hostname.isBlank()) {
            hostname = "localhost";
        }
        String url = "http://" + hostname + ":" + Parameters.getHubPort()
                + "/wd/hub";
        try {
            return URI.create(url).toURL();
        } catch (MalformedURLException e) {
            throw new IllegalStateException("Invalid hub URL " + url, e);
        }
    }
}
