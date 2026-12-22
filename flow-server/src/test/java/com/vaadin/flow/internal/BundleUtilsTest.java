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
package com.vaadin.flow.internal;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.VaadinService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BundleUtilsTest {

    private List<AutoCloseable> closeOnTearDown = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (AutoCloseable closeable : closeOnTearDown) {
            try {
                closeable.close();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    @Test
    void frontendImportVariantsIncluded() {
        mockStatsJson("Frontend/foo.js");
        Set<String> bundleImports = BundleUtils.loadBundleImports();

        assertTrue(bundleImports.contains("Frontend/foo.js"));
        assertTrue(bundleImports.contains("foo.js"));
        assertTrue(bundleImports.contains("./foo.js"));
    }

    @Test
    void jarImportVariantsIncluded() {
        mockStatsJson("Frontend/generated/jar-resources/my/addon.js");
        Set<String> bundleImports = BundleUtils.loadBundleImports();

        assertTrue(bundleImports
                .contains("Frontend/generated/jar-resources/my/addon.js"));
        assertTrue(bundleImports.contains("./my/addon.js"));
        assertTrue(bundleImports.contains("my/addon.js"));
    }

    @Test
    void frontendInTheMiddleNotTouched() {
        mockStatsJson("my/Frontend/foo.js");
        Set<String> bundleImports = BundleUtils.loadBundleImports();

        assertEquals(Set.of("my/Frontend/foo.js"), bundleImports);
    }

    @Test
    void themeVariantsHandled() {
        mockStatsJson("@foo/bar/theme/lumo/file.js");
        Set<String> bundleImports = BundleUtils.loadBundleImports();

        assertTrue(bundleImports.contains("@foo/bar/theme/lumo/file.js"));
        assertTrue(bundleImports.contains("@foo/bar/src/file.js"));
    }

    @Test
    void themeVariantsFromJarHandled() {
        mockStatsJson("Frontend/generated/jar-resources/theme/lumo/file.js",
                "Frontend/generated/jar-resources/theme/material/file.js");
        Set<String> bundleImports = BundleUtils.loadBundleImports();

        assertTrue(bundleImports.contains(
                "Frontend/generated/jar-resources/theme/lumo/file.js"));
        assertTrue(bundleImports.contains(
                "Frontend/generated/jar-resources/theme/material/file.js"));
        assertTrue(bundleImports.contains("./src/file.js"));
    }

    private void mockStatsJson(String... imports) {
        ObjectNode statsJson = JacksonUtils.createObjectNode();
        ArrayNode importsArray = JacksonUtils.createArrayNode();
        for (String anImport : imports) {
            importsArray.add(anImport);
        }

        statsJson.set("bundleImports", importsArray);

        mockStatsJsonLoading(statsJson);
    }

    private void mockStatsJsonLoading(JsonNode statsJson) {
        MockedStatic<BundleUtils> mock = mockStatic(BundleUtils.class);
        mock.when(() -> BundleUtils.loadStatsJson()).thenReturn(statsJson);
        mock.when(() -> BundleUtils.loadBundleImports()).thenCallRealMethod();
        closeOnTearDown.add(mock);

    }

    @Test
    void loadStatsJson_cachesResult_returnsSameInstance() {
        // First call loads and caches
        ObjectNode first = BundleUtils.loadStatsJson();
        // Second call returns cached instance
        ObjectNode second = BundleUtils.loadStatsJson();
        assertSame(first, second,
                "Should return cached instance on second call");
    }

    @Test
    void loadStatsJson_cachedResultIsConsistent() {
        ObjectNode first = BundleUtils.loadStatsJson();
        ObjectNode second = BundleUtils.loadStatsJson();

        // Verify both have same content (whether same instance or not)
        assertEquals(first.toString(), second.toString(),
                "Cached result should be consistent");
    }

    @Test
    void isPreCompiledProductionBundle_usesCachedStats() {
        // Call multiple times
        boolean first = BundleUtils.isPreCompiledProductionBundle();
        boolean second = BundleUtils.isPreCompiledProductionBundle();
        boolean third = BundleUtils.isPreCompiledProductionBundle();

        // All should return same result
        assertEquals(first, second, "Should return consistent results");
        assertEquals(second, third, "Should return consistent results");
    }

    interface CarriedJs {
    }

    interface MissingJs {
    }

    interface DevelopmentJs {
    }

    interface UnlistedJs {
    }

    interface NoConfigurationJs {
    }

    interface RequiredJs {
    }

    @Test
    void checkJsFunctionsBundled_productionMode_logsErrorOnceForMissingFunction() {
        Logger logger = mock(Logger.class);

        runCheck(logger, true, true, () -> {
            BundleUtils.checkJsFunctionsBundled(CarriedJs.class,
                    () -> List.of("f00d"));
            verifyNoInteractions(logger);

            BundleUtils.checkJsFunctionsBundled(MissingJs.class,
                    () -> List.of("f00d", "dead"));
            BundleUtils.checkJsFunctionsBundled(MissingJs.class,
                    () -> List.of("f00d", "dead"));
        });

        // Says how to get the class into the bundle
        verify(logger, times(1)).error(contains("@Uses({}.class)"),
                eq(MissingJs.class.getName()), eq("MissingJs"),
                eq("MissingJs"));
    }

    @Test
    void requireJsFunctionsBundled_productionMode_throwsEveryTimeForMissingFunction() {
        Logger logger = mock(Logger.class);

        runCheck(logger, true, true, () -> {
            BundleUtils.requireJsFunctionsBundled(CarriedJs.class,
                    () -> List.of("f00d"));

            // Logging the error once does not stop the next proxy, and the
            // identifiers are collected once for both
            AtomicInteger collected = new AtomicInteger();
            Supplier<Collection<String>> ids = () -> {
                collected.incrementAndGet();
                return List.of("dead");
            };
            BundleUtils.checkJsFunctionsBundled(RequiredJs.class, ids);
            for (int i = 0; i < 2; i++) {
                IllegalStateException exception = assertThrows(
                        IllegalStateException.class,
                        () -> BundleUtils.requireJsFunctionsBundled(
                                RequiredJs.class, ids));
                assertTrue(
                        exception.getMessage()
                                .startsWith(RequiredJs.class.getName()
                                        + " declares JavaScript"),
                        exception.getMessage());
                assertTrue(
                        exception.getMessage()
                                .contains("@Uses(RequiredJs.class)"),
                        exception.getMessage());
            }
            assertEquals(1, collected.get());
        });
    }

    @ParameterizedTest
    @CsvSource({ "OFF, true, false, false", "OFF, false, true, false",
            "WARN, true, false, true", "STRICT, false, false, true" })
    void verifyJsFunctionsBundled_policyMode_throwsOrLogsAsTheModeRequires(
            ContentSecurityPolicyMode mode, boolean runsWithoutBundle,
            boolean logged, boolean thrown) {
        Logger logger = mock(Logger.class);
        // The check reads nothing from the class: it only uses its name, in
        // the message and to log once per class. That set is static, so each
        // case gets a class of its own, which no other test has reported
        Class<?> declaringType = switch (mode) {
        case OFF ->
            runsWithoutBundle ? StringCapableJs.class : StringIncapableJs.class;
        case WARN -> WarnedJs.class;
        case STRICT -> RefusedJs.class;
        };

        runCheck(logger, true, true, () -> {
            when(VaadinService.getCurrent().getDeploymentConfiguration()
                    .getContentSecurityPolicyMode()).thenReturn(mode);
            Runnable check = () -> BundleUtils.verifyJsFunctionsBundled(
                    declaringType, () -> List.of("dead"), runsWithoutBundle);
            if (thrown) {
                assertThrows(IllegalStateException.class, check::run);
            } else {
                check.run();
            }
        });

        verify(logger, times(logged ? 1 : 0)).error(contains("@Uses({}.class)"),
                eq(declaringType.getName()), any(), any());
    }

    interface StringCapableJs {
    }

    interface StringIncapableJs {
    }

    interface WarnedJs {
    }

    interface RefusedJs {
    }

    @ParameterizedTest
    @CsvSource({ "false, true", "true, false" })
    void checkAndRequireJsFunctionsBundled_developmentModeOrUnlistedFunctions_reportNothing(
            boolean productionMode, boolean statsListFunctions) {
        Logger logger = mock(Logger.class);

        Class<?> declaringType = productionMode ? UnlistedJs.class
                : DevelopmentJs.class;
        runCheck(logger, productionMode, statsListFunctions, () -> {
            BundleUtils.checkJsFunctionsBundled(declaringType,
                    () -> List.of("dead"));
            BundleUtils.requireJsFunctionsBundled(declaringType,
                    () -> List.of("dead"));
            BundleUtils.verifyJsFunctionsBundled(declaringType,
                    () -> List.of("dead"), false);
        });

        verifyNoInteractions(logger);
    }

    @Test
    void checkAndRequireJsFunctionsBundled_serviceWithoutConfiguration_reportNothing() {
        Logger logger = mock(Logger.class);

        runCheck(logger, null, true, () -> {
            BundleUtils.checkJsFunctionsBundled(NoConfigurationJs.class,
                    () -> List.of("dead"));
            BundleUtils.requireJsFunctionsBundled(NoConfigurationJs.class,
                    () -> List.of("dead"));
        });

        verifyNoInteractions(logger);
    }

    @ParameterizedTest
    @CsvSource({ "true, f00d, false", "true, dead, true",
            // Built before the stats listed the functions
            "false, dead, false" })
    void lacksJsFunction_answersFromTheListedFunctions(
            boolean statsListFunctions, String functionId, boolean expected) {
        runCheck(mock(Logger.class), true, statsListFunctions, () -> {
            assertEquals(expected, BundleUtils.lacksJsFunction(functionId));
            assertEquals(expected, BundleUtils.lacksJsFunction(functionId,
                    VaadinService.getCurrent().getDeploymentConfiguration()));
        });
    }

    @ParameterizedTest
    @CsvSource({ "DEVELOPMENT_BUNDLE, true, f00d, false",
            "DEVELOPMENT_BUNDLE, true, dead, true",
            // Nothing is known to be missing without the stats of a bundle
            "DEVELOPMENT_BUNDLE, false, dead, false",
            // The development server serves every function
            "DEVELOPMENT_FRONTEND_LIVERELOAD, true, dead, false" })
    void lacksJsFunction_developmentMode_answersFromTheDevelopmentBundle(
            Mode mode, boolean bundleBuilt, String functionId, boolean expected,
            @TempDir File projectFolder) throws IOException {
        DeploymentConfiguration configuration = developmentConfiguration(mode,
                projectFolder);
        if (bundleBuilt) {
            writeDevBundleStats(projectFolder, "f00d");
        }

        assertEquals(expected,
                BundleUtils.lacksJsFunction(functionId, configuration));
    }

    @Test
    void lacksJsFunction_developmentBundleRebuiltOnRestart_answersFromTheNewBundle(
            @TempDir File projectFolder) throws IOException {
        writeDevBundleStats(projectFolder, "f00d");
        assertTrue(BundleUtils.lacksJsFunction("beef", developmentConfiguration(
                Mode.DEVELOPMENT_BUNDLE, projectFolder)));

        // A restart, which rebuilds the bundle, starts with a new configuration
        writeDevBundleStats(projectFolder, "beef");

        assertFalse(
                BundleUtils.lacksJsFunction("beef", developmentConfiguration(
                        Mode.DEVELOPMENT_BUNDLE, projectFolder)));
    }

    @Test
    void lacksJsFunction_developmentBundle_readOncePerConfiguration(
            @TempDir File projectFolder) throws IOException {
        DeploymentConfiguration configuration = developmentConfiguration(
                Mode.DEVELOPMENT_BUNDLE, projectFolder);
        writeDevBundleStats(projectFolder, "f00d");
        assertFalse(BundleUtils.lacksJsFunction("f00d", configuration));

        // Without the stats, no function could be told missing
        FileUtils.deleteDirectory(
                DevBundleUtils.getDevBundleFolder(projectFolder, "target"));

        assertTrue(BundleUtils.lacksJsFunction("dead", configuration),
                "the bundle is not rebuilt while the application runs, so its stats should not be read again for every call");
    }

    @ParameterizedTest
    // Invalid JSON and another root than an object can not be read, and
    // stats without a function list list nothing
    @CsvSource(delimiter = '|', value = { "{|true", "[]|true", "{}|false" })
    void lacksJsFunction_unusableDevelopmentBundleStats_nothingMissingReadOnce(
            String content, boolean warned, @TempDir File projectFolder)
            throws IOException {
        DeploymentConfiguration configuration = developmentConfiguration(
                Mode.DEVELOPMENT_BUNDLE, projectFolder);
        File stats = new File(
                DevBundleUtils.getDevBundleFolder(projectFolder, "target"),
                "config/stats.json");
        stats.getParentFile().mkdirs();
        Files.writeString(stats.toPath(), content);
        Logger logger = mock(Logger.class);

        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(() -> LoggerFactory.getLogger(BundleUtils.class))
                    .thenReturn(logger);
            assertFalse(BundleUtils.lacksJsFunction("dead", configuration));

            writeDevBundleStats(projectFolder, "f00d");
            assertFalse(BundleUtils.lacksJsFunction("dead", configuration),
                    "the stats should be read once, also when they can not be used");
        }

        verify(logger, times(warned ? 1 : 0)).warn(
                contains("Could not read the stats"), any(Throwable.class));
    }

    private static DeploymentConfiguration developmentConfiguration(Mode mode,
            File projectFolder) {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(configuration.getMode()).thenReturn(mode);
        when(configuration.getProjectFolder()).thenReturn(projectFolder);
        when(configuration.getBuildFolder()).thenReturn("target");
        return configuration;
    }

    private static void writeDevBundleStats(File projectFolder,
            String functionId) throws IOException {
        File stats = new File(
                DevBundleUtils.getDevBundleFolder(projectFolder, "target"),
                "config/stats.json");
        stats.getParentFile().mkdirs();
        Files.writeString(stats.toPath(),
                "{\"jsDefinitionFunctionIds\":[\"" + functionId + "\"]}");
    }

    /**
     * Runs the given checks with a current service in the given mode, or
     * without a configuration when the mode is <code>null</code>, stats that
     * list the given functions or none, and the given logger for BundleUtils.
     */
    private static void runCheck(Logger logger, Boolean productionMode,
            boolean statsListFunctions, Runnable checks) {
        ObjectNode statsJson = JacksonUtils.createObjectNode();
        if (statsListFunctions) {
            statsJson.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY)
                    .add("f00d").add("beef");
        }
        DeploymentConfiguration configuration = null;
        if (productionMode != null) {
            configuration = mock(DeploymentConfiguration.class);
            when(configuration.isProductionMode()).thenReturn(productionMode);
        }
        VaadinService service = mock(VaadinService.class);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS);
                MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                        LoggerFactory.class)) {
            bundleUtils.when(BundleUtils::loadStatsJson).thenReturn(statsJson);
            loggerFactory.when(() -> LoggerFactory.getLogger(BundleUtils.class))
                    .thenReturn(logger);
            VaadinService.setCurrent(service);
            checks.run();
        } finally {
            CurrentInstance.clearAll();
        }
    }
}
