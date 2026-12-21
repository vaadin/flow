/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Unit tests for VAADIN_USAGE_STATS_ENABLED environment variable affecting
 * Constants.DEFAULT_DEVMODE_STATS.
 */
class ConstantsUsageStatsEnvTest {

    private String runIsolated(Boolean setEnv, String value)
            throws IOException, InterruptedException {
        String javaHome = System.getProperty("java.home");
        String javaBin = javaHome + java.io.File.separator + "bin"
                + java.io.File.separator + "java";
        String classpath = System.getProperty("java.class.path");
        ProcessBuilder builder = new ProcessBuilder(javaBin, "-cp", classpath,
                "com.vaadin.flow.server.PrintDefaultDevModeStatsMain");

        Map<String, String> env = builder.environment();
        if (setEnv == null || !setEnv) {
            // Ensure the environment variable is not present
            env.remove(Constants.VAADIN_USAGE_STATS_ENABLED);
        } else {
            env.put(Constants.VAADIN_USAGE_STATS_ENABLED, value);
        }

        builder.redirectErrorStream(true);
        Process process = builder.start();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream()))) {
            String line = reader.readLine();
            int exit = process.waitFor();
            if (exit != 0) {
                throw new AssertionError("Child JVM exited with code " + exit
                        + "; output: " + line);
            }
            return line == null ? "" : line.trim();
        }
    }

    @Test
    void whenEnvNotSet_statsEnabledByDefault() throws Exception {
        String out = runIsolated(false, null);
        assertEquals("true", out);
    }

    @Test
    void whenEnvFalse_statsDisabled() throws Exception {
        String out = runIsolated(true, "false");
        assertEquals("false", out);
    }

    @Test
    void whenEnvFALSE_statsDisabled() throws Exception {
        String out = runIsolated(true, "FALSE");
        assertEquals("false", out);
    }

    @Test
    void whenEnvTrue_statsEnabled() throws Exception {
        String out = runIsolated(true, "true");
        assertEquals("true", out);
    }

    @Test
    void whenEnvRandom_statsEnabled() throws Exception {
        String out = runIsolated(true, "random-value");
        assertEquals("true", out);
    }
}
