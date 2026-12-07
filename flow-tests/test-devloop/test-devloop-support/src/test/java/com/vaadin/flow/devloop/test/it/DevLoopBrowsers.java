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
package com.vaadin.flow.devloop.test.it;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.remote.RemoteWebDriver;

import com.vaadin.testbench.IPAddress;
import com.vaadin.testbench.Parameters;

/**
 * The browser the dev loop browser ITs run in.
 * <p>
 * A local headless Chrome by default. With {@code -Dtest.use.hub=true}, as on
 * bender.vaadin.com, the browser runs on the Selenium hub named by
 * {@code -Dcom.vaadin.testbench.Parameters.hubHostname} instead, the same as
 * the JUnit 4 tests, and the application is opened through this machine's site
 * local address.
 */
final class DevLoopBrowsers {

    /**
     * Whether the browser runs on the Selenium hub, from the
     * {@code test.use.hub} system property that the JUnit 4 tests read too.
     */
    static final boolean USE_HUB = Boolean.getBoolean("test.use.hub");

    private DevLoopBrowsers() {
    }

    /**
     * Creates the Chrome driver: a remote one on the hub when {@link #USE_HUB}
     * is set, a local one otherwise. Both get the same headless options as the
     * JUnit 4 {@code ChromeBrowserTest}.
     *
     * @return a configured Chrome {@link WebDriver}
     */
    static WebDriver createDriver() {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new", "--disable-gpu",
                "--disable-backgrounding-occluded-windows");
        // Required in CI and containers, which disable the Chrome sandbox and
        // have a small /dev/shm.
        options.addArguments("--no-sandbox", "--disable-dev-shm-usage");
        if (USE_HUB) {
            return new RemoteWebDriver(getHubURL(), options);
        }
        return new ChromeDriver(options);
    }

    /**
     * Returns the host name the browser opens the application on: this
     * machine's site local address when the browser runs on the hub, as
     * {@code localhost} there is the hub itself, and {@code localhost}
     * otherwise.
     *
     * @return the host name of the application for the browser
     */
    static String deploymentHostname() {
        return USE_HUB ? IPAddress.findSiteLocalAddress() : "localhost";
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
}
