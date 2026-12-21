/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

/**
 * Helper main class for testing the value of
 * {@link Constants#DEFAULT_DEVMODE_STATS} in an isolated JVM where we can
 * control the environment variables.
 */
public class PrintDefaultDevModeStatsMain {

    public static void main(String[] args) {
        System.out.println(Constants.DEFAULT_DEVMODE_STATS);
    }
}
