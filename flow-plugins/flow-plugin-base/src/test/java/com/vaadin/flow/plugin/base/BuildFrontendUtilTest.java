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
package com.vaadin.flow.plugin.base;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Answers;
import org.mockito.InOrder;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.experimental.FeatureFlags;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.server.BuildTimeProperties;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.PwaConfiguration;
import com.vaadin.flow.server.frontend.EndpointGeneratorTaskFactory;
import com.vaadin.flow.server.frontend.ExecutionFailedException;
import com.vaadin.flow.server.frontend.FrontendBuildUtils;
import com.vaadin.flow.server.frontend.FrontendTools;
import com.vaadin.flow.server.frontend.NodeTasks;
import com.vaadin.flow.server.frontend.Options;
import com.vaadin.flow.server.frontend.TaskGenerateEndpoint;
import com.vaadin.flow.server.frontend.TaskGenerateOpenAPI;
import com.vaadin.flow.server.frontend.TaskRunNpmInstall;
import com.vaadin.flow.server.frontend.installer.NodeInstaller;
import com.vaadin.flow.server.frontend.scanner.ChunkInfo;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;
import com.vaadin.flow.utils.LookupImpl;
import com.vaadin.pro.licensechecker.BuildType;
import com.vaadin.pro.licensechecker.LicenseChecker;
import com.vaadin.pro.licensechecker.LicenseException;
import com.vaadin.pro.licensechecker.MissingLicenseKeyException;
import com.vaadin.pro.licensechecker.Product;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BuildFrontendUtilTest {

    @TempDir
    Path tmpDir;
    private File baseDir;

    private PluginAdapterBuild adapter;

    private Lookup lookup;

    private File statsJson;
    private File resourceOutput;

    @BeforeEach
    void setup() throws Exception {
        baseDir = Files.createDirectories(tmpDir.resolve("baseDir")).toFile();
        File frontendOutput = Files
                .createDirectories(tmpDir.resolve("frontend-output")).toFile();

        adapter = mock(PluginAdapterBuild.class);
        when(adapter.frontendOutputDirectory()).thenReturn(frontendOutput);
        when(adapter.npmFolder()).thenReturn(baseDir);
        when(adapter.generatedTsFolder())
                .thenReturn(new File(baseDir, "src/main/frontend/generated"));
        when(adapter.projectBaseDirectory()).thenReturn(tmpDir);
        when(adapter.applicationIdentifier()).thenReturn("TEST_APP_ID");
        when(adapter.contentSecurityPolicy())
                .thenReturn(ContentSecurityPolicyMode.OFF);
        when(adapter.optimizeBundle()).thenReturn(true);
        ClassFinder classFinder = new ClassFinder.DefaultClassFinder(
                getClass().getClassLoader());
        lookup = spy(new LookupImpl(classFinder));
        when(adapter.createLookup(any())).thenReturn(lookup);
        doReturn(classFinder).when(lookup).lookup(ClassFinder.class);

        // setup: mock a vite executable
        File viteBin = new File(baseDir, "node_modules/vite/bin");
        assertTrue(viteBin.mkdirs());
        File viteExecutableMock = new File(viteBin, "vite.js");
        assertTrue(viteExecutableMock.createNewFile());

        resourceOutput = new File(baseDir, "resOut");
        when(adapter.servletResourceOutputDirectory())
                .thenReturn(resourceOutput);
        statsJson = new File(new File(resourceOutput, "config"), "stats.json");
        statsJson.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(statsJson)) {
            IOUtils.write("{\"npmModules\":{}}", out, StandardCharsets.UTF_8);
        }
    }

    @Test
    void should_notUseHilla_inPrepareFrontend()
            throws ExecutionFailedException, IOException, URISyntaxException {
        setupPluginAdapterDefaults();

        File openApiJsonFile = new File(new File(baseDir, Constants.TARGET),
                "classes/com/vaadin/hilla/openapi.json");
        when(adapter.openApiJsonFile()).thenReturn(openApiJsonFile);

        BuildFrontendUtil.prepareFrontend(adapter);

        // no hilla no lookup call
        verify(lookup, never()).lookup(EndpointGeneratorTaskFactory.class);
        verify(lookup, never()).lookup(TaskGenerateOpenAPI.class);
        verify(lookup, never()).lookup(TaskGenerateEndpoint.class);
        verify(adapter, never()).openApiJsonFile();
    }

    @Test
    void should_useHillaEngine_withNodeUpdater()
            throws URISyntaxException, ExecutionFailedException {
        setupPluginAdapterDefaults();

        MockedConstruction<TaskRunNpmInstall> construction = mockConstruction(
                TaskRunNpmInstall.class);

        final EndpointGeneratorTaskFactory endpointGeneratorTaskFactory = mock(
                EndpointGeneratorTaskFactory.class);
        doReturn(endpointGeneratorTaskFactory).when(lookup)
                .lookup(EndpointGeneratorTaskFactory.class);

        final TaskGenerateOpenAPI taskGenerateOpenAPI = mock(
                TaskGenerateOpenAPI.class);
        doReturn(taskGenerateOpenAPI).when(endpointGeneratorTaskFactory)
                .createTaskGenerateOpenAPI(any());

        final TaskGenerateEndpoint taskGenerateEndpoint = mock(
                TaskGenerateEndpoint.class);
        doReturn(taskGenerateEndpoint).when(endpointGeneratorTaskFactory)
                .createTaskGenerateEndpoint(any());

        FrontendDependenciesScanner frontendDependencies = mock(
                FrontendDependenciesScanner.class);
        when(frontendDependencies.getPwaConfiguration())
                .thenReturn(new PwaConfiguration());
        try (MockedStatic<FrontendBuildUtils> util = mockStatic(
                FrontendBuildUtils.class, Mockito.CALLS_REAL_METHODS)) {
            util.when(() -> FrontendBuildUtils.isHillaUsed(any(), any()))
                    .thenReturn(true);
            BuildFrontendUtil.runNodeUpdater(adapter, frontendDependencies);
        }

        verify(lookup).lookup(EndpointGeneratorTaskFactory.class);
        verify(lookup, never()).lookup(TaskGenerateOpenAPI.class);
        verify(lookup, never()).lookup(TaskGenerateEndpoint.class);

        // Hilla Engine requires npm install, the order of execution is critical
        final TaskRunNpmInstall taskRunNpmInstall = construction.constructed()
                .get(0);
        InOrder inOrder = inOrder(taskRunNpmInstall, taskGenerateOpenAPI,
                taskGenerateEndpoint);
        inOrder.verify(taskRunNpmInstall).execute();
        inOrder.verify(taskGenerateOpenAPI).execute();
        inOrder.verify(taskGenerateEndpoint).execute();
    }

    @Test
    void detectsUsedCommercialComponents() {

        final FrontendDependenciesScanner scanner = mock(
                FrontendDependenciesScanner.class);
        Map<String, String> packages = new HashMap<>();
        packages.put("comm-component", "4.6.5");
        packages.put("comm-component2", "4.6.5");
        packages.put("@vaadin/button", "1.2.1");
        String statsJsonContents = statsJsonWithCommercialComponents();
        when(scanner.getPackages()).thenReturn(packages);

        List<String> modules = new ArrayList<>();
        modules.add("comm-component/foo.js");
        Map<ChunkInfo, List<String>> modulesMap = Collections
                .singletonMap(ChunkInfo.GLOBAL, modules);
        when(scanner.getModules()).thenReturn(modulesMap);

        List<Product> components = BuildFrontendUtil
                .findCommercialFrontendComponents(scanner, statsJsonContents);
        // Two components are included, only one is used
        assertEquals(1, components.size());
        assertEquals("comm-comp", components.get(0).getName());
        assertEquals("4.6.5", components.get(0).getVersion());
    }

    @Test
    void propagateBuildInfo_tokenFileNotExisting_createTokenFile()
            throws Exception {
        prepareAndAssertTokenFile();
    }

    @Test
    void propagateBuildInfo_existingTokenFileWithDifferentContent_overwritesTokenFile()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();
        long lastModified = tokenFile.lastModified();

        Thread.sleep(100);
        when(adapter.nodeVersion()).thenReturn("v1.0.0");
        BuildFrontendUtil.propagateBuildInfo(adapter);

        assertNotEquals(lastModified, tokenFile.lastModified(),
                "Expected token file to be updated, but was not");
    }

    @Test
    void propagateBuildInfo_existingTokenFileWithSameContent_doesNotWriteTokenFile()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();
        long lastModified = tokenFile.lastModified();

        Thread.sleep(100);

        BuildFrontendUtil.propagateBuildInfo(adapter);
        assertEquals(lastModified, tokenFile.lastModified(),
                "Expected token file not to be updated, but it has been written");
    }

    @Test
    void propagateBuildInfo_contentSecurityPolicyNotWritten() throws Exception {
        when(adapter.contentSecurityPolicy())
                .thenReturn(ContentSecurityPolicyMode.STRICT);
        File tokenFile = prepareAndAssertTokenFile();

        assertFalse(JacksonUtils.readTree(Files.readString(tokenFile.toPath()))
                .has(BuildTimeProperties.CONTENT_SECURITY_POLICY));
    }

    @Test
    void propagateBuildInfo_npmAllowExoticVersions_writtenOnlyWhenEnabled()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();
        assertFalse(JacksonUtils.readTree(Files.readString(tokenFile.toPath()))
                .has(InitParameters.NPM_ALLOW_EXOTIC_VERSIONS));

        when(adapter.isNpmAllowExoticVersions()).thenReturn(true);
        BuildFrontendUtil.propagateBuildInfo(adapter);

        JsonNode buildInfo = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));
        assertTrue(buildInfo.get(InitParameters.NPM_ALLOW_EXOTIC_VERSIONS)
                .booleanValue());
    }

    @Test
    void prepareFrontend_shouldCleanUnusedGeneratedFiles() throws Exception {
        fillAdapter();
        File frontendGeneratedFolder = new File(
                new File(tmpDir.toFile(), "frontend"), "generated");
        when(adapter.generatedTsFolder()).thenReturn(frontendGeneratedFolder);

        // First run to create generated files
        BuildFrontendUtil.prepareFrontend(adapter);

        Set<Path> expectedGeneratedFiles = Files
                .walk(frontendGeneratedFolder.toPath())
                .filter(Files::isRegularFile).collect(Collectors.toSet());

        // Adding additional files that should be removed
        Set<Path> additionalFiles = new HashSet<>();
        additionalFiles
                .add(frontendGeneratedFolder.toPath().resolve("test.js"));
        additionalFiles.add(frontendGeneratedFolder.toPath()
                .resolve(Paths.get("sub", "other.js")));
        for (Path additional : additionalFiles) {
            Files.createDirectories(additional.getParent());
            Files.writeString(additional, "");
        }

        // Run again to verify useless files have been removed
        BuildFrontendUtil.prepareFrontend(adapter);
        Set<Path> generatedFiles = Files.walk(frontendGeneratedFolder.toPath())
                .filter(Files::isRegularFile).collect(Collectors.toSet());

        assertTrue(generatedFiles.stream().noneMatch(additionalFiles::contains),
                "Files not generated by prepare frontend should not be present");
        assertEquals(expectedGeneratedFiles, generatedFiles,
                "Expecting same generated files to be present");

    }

    @Test
    void updateBuildFile_tokenFileNotExisting_doNothing() throws Exception {
        fillAdapter();

        BuildFrontendUtil.updateBuildFile(adapter, false, false);
        File tokenFile = new File(resourceOutput, FrontendUtils.TOKEN_FILE);
        assertFalse(tokenFile.exists(),
                "Token file should not have been created");
    }

    @Test
    void updateBuildFile_tokenExisting_developmentEntriesRemoved()
            throws Exception {
        // make prepare-frontend write every optional development entry as well
        when(adapter.nodeFolder()).thenReturn("/home/somebody/node");
        when(adapter.isPrepareFrontendCacheDisabled()).thenReturn(true);
        when(adapter.isFrontendHotdeploy()).thenReturn(true);
        when(adapter.isNpmExcludeWebComponents()).thenReturn(true);
        when(adapter.isNpmAllowExoticVersions()).thenReturn(true);
        when(adapter.frontendExtraFileExtensions()).thenReturn(List.of("svg"));

        File tokenFile = prepareAndAssertTokenFile();

        BuildFrontendUtil.updateBuildFile(adapter, false, false);
        assertTrue(tokenFile.exists(), "Token file should still exist");
        JsonNode buildInfoJsonProd = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));

        // The production token file is packaged into the application artifact,
        // so it must contain only entries the runtime uses in production mode,
        // and in particular no path from the machine that ran the build.
        assertEquals(
                Set.of(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE,
                        InitParameters.SERVLET_PARAMETER_INITIAL_UIDL,
                        InitParameters.REACT_ENABLE,
                        InitParameters.APPLICATION_IDENTIFIER,
                        BuildTimeProperties.CONTENT_SECURITY_POLICY),
                new HashSet<>(JacksonUtils.getKeys(buildInfoJsonProd)),
                "Unexpected entries in the production token file");
    }

    @Test
    void updateBuildFile_tokenExisting_applicationIdentifierAdded()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();

        BuildFrontendUtil.updateBuildFile(adapter, false, false);
        assertTrue(tokenFile.exists(), "Token file should still exist");
        JsonNode buildInfoJsonProd = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));
        assertEquals("TEST_APP_ID",
                buildInfoJsonProd.get(InitParameters.APPLICATION_IDENTIFIER)
                        .asString(),
                "Wrong application identifier in token file");
    }

    @ParameterizedTest
    @EnumSource(ContentSecurityPolicyMode.class)
    void updateBuildFile_tokenExisting_contentSecurityPolicyAdded(
            ContentSecurityPolicyMode mode) throws Exception {
        when(adapter.contentSecurityPolicy()).thenReturn(mode);
        File tokenFile = prepareAndAssertTokenFile();

        BuildFrontendUtil.updateBuildFile(adapter, false, false);
        JsonNode buildInfoJsonProd = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));
        assertEquals(mode.name().toLowerCase(Locale.ENGLISH), buildInfoJsonProd
                .get(BuildTimeProperties.CONTENT_SECURITY_POLICY).asString());
    }

    @ParameterizedTest
    @CsvSource({ "OFF, true", "WARN, false", "STRICT, false" })
    void runNodeUpdater_contentSecurityPolicy_unbundledJsDefinitionsAllowedOnlyWhenOff(
            ContentSecurityPolicyMode mode, boolean allowed) throws Exception {
        setupPluginAdapterDefaults();
        when(adapter.contentSecurityPolicy()).thenReturn(mode);
        FrontendDependenciesScanner frontendDependencies = mock(
                FrontendDependenciesScanner.class);
        List<Options> captured = new ArrayList<>();
        try (MockedConstruction<NodeTasks> ignored = mockConstruction(
                NodeTasks.class, (nodeTasks, context) -> captured
                        .add((Options) context.arguments().get(0)))) {
            BuildFrontendUtil.runNodeUpdater(adapter, frontendDependencies);
        }

        assertEquals(allowed,
                captured.get(0).isUnbundledJsDefinitionsAllowed());
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = { "null, OFF", "' ', OFF",
            "Strict, STRICT", "warn, WARN" })
    void parseContentSecurityPolicy_caseInsensitiveWithDefault(String value,
            ContentSecurityPolicyMode expected) {
        assertEquals(expected,
                BuildFrontendUtil.parseContentSecurityPolicy(value));
    }

    @Test
    void parseContentSecurityPolicy_unknownValue_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> BuildFrontendUtil.parseContentSecurityPolicy("stirct"));
        assertTrue(exception.getMessage().contains("'stirct'"),
                exception.getMessage());
        assertTrue(
                exception.getMessage().contains(
                        "The permitted values are 'off', 'warn', 'strict'."),
                exception.getMessage());
    }

    @Test
    void updateBuildFile_tokenExisting_licenseRequiredAndSubscriptionKey_dauFlagAdded()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();
        withMockedLicenseChecker(false, () -> {
            String subscriptionKey = System
                    .getProperty("vaadin.subscriptionKey");
            System.setProperty("vaadin.subscriptionKey", "sub-123");
            try {
                BuildFrontendUtil.updateBuildFile(adapter, true, false);
            } finally {
                if (subscriptionKey != null) {
                    System.setProperty("vaadin.subscriptionKey",
                            subscriptionKey);
                } else {
                    System.clearProperty("vaadin.subscriptionKey");
                }
            }
            assertTrue(tokenFile.exists(), "Token file should still exist");
            JsonNode buildInfoJsonProd = JacksonUtils
                    .readTree(Files.readString(tokenFile.toPath()));
            assertTrue(
                    buildInfoJsonProd.get(Constants.DAU_TOKEN).booleanValue(),
                    "DAU flag should be active in token file");
        });
    }

    @Test
    void updateBuildFile_tokenExisting_licenseNotRequiredAndSubscriptionKey_dauFlagNotAdded()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();

        addPremiumFeatureAndDAUFlagTrue(tokenFile);

        String subscriptionKey = System.getProperty("vaadin.subscriptionKey");
        System.setProperty("vaadin.subscriptionKey", "sub-123");
        try {
            BuildFrontendUtil.updateBuildFile(adapter, false, false);
        } finally {
            if (subscriptionKey != null) {
                System.setProperty("vaadin.subscriptionKey", subscriptionKey);
            } else {
                System.clearProperty("vaadin.subscriptionKey");
            }
        }
        assertTrue(tokenFile.exists(), "Token file should still exist");
        JsonNode buildInfoJsonProd = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));
        assertFalse(buildInfoJsonProd.has(Constants.DAU_TOKEN),
                "DAU flag should not be present in token file");
    }

    @Test
    void updateBuildFile_tokenExisting_licenseRequiredNoSubscriptionKey_dauFlagNotAdded()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();
        withMockedLicenseChecker(false, () -> {
            String subscriptionKey = System
                    .getProperty("vaadin.subscriptionKey");
            System.clearProperty("vaadin.subscriptionKey");
            try {
                BuildFrontendUtil.updateBuildFile(adapter, true, false);
            } finally {
                if (subscriptionKey != null) {
                    System.setProperty("vaadin.subscriptionKey",
                            subscriptionKey);
                } else {
                    System.clearProperty("vaadin.subscriptionKey");
                }
            }
            assertTrue(tokenFile.exists(), "Token file should still exist");
            JsonNode buildInfoJsonProd = JacksonUtils
                    .readTree(Files.readString(tokenFile.toPath()));
            assertFalse(buildInfoJsonProd.has(Constants.DAU_TOKEN),
                    "DAU flag should not be present in token file");
        });
    }

    @Test
    void updateBuildFile_tokenExisting_licenseRequiredAndIsPremiumLike_premiumFeaturesFlagAdded()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();

        addPremiumFeatureAndDAUFlagTrue(tokenFile);

        ClassLoader classLoader = new URLClassLoader(
                new URL[] { new File(baseDir, "target/test-classes/").toURI()
                        .toURL() },
                BuildFrontendUtilTest.class.getClassLoader());
        ClassFinder classFinder = new ClassFinder.DefaultClassFinder(
                classLoader);
        when(adapter.getClassFinder()).thenReturn(classFinder);

        withMockedLicenseChecker(true, () -> {
            BuildFrontendUtil.updateBuildFile(adapter, true, false);
            assertTrue(tokenFile.exists(), "Token file should still exist");
            JsonNode buildInfoJsonProd = JacksonUtils
                    .readTree(Files.readString(tokenFile.toPath()));
            assertTrue(
                    buildInfoJsonProd.get(Constants.PREMIUM_FEATURES)
                            .booleanValue(),
                    Constants.PREMIUM_FEATURES
                            + " flag should be active in token file");
        });
    }

    @Test
    void updateBuildFile_tokenExisting_licenseRequiredAndIsNotPremiumLike_premiumFeaturesFlagNotAdded()
            throws Exception {
        File tokenFile = prepareAndAssertTokenFile();

        addPremiumFeatureAndDAUFlagTrue(tokenFile);

        withMockedLicenseChecker(false, () -> {
            BuildFrontendUtil.updateBuildFile(adapter, true, false);
            assertTrue(tokenFile.exists(), "Token file should still exist");
            JsonNode buildInfoJsonProd = JacksonUtils
                    .readTree(Files.readString(tokenFile.toPath()));
            assertFalse(buildInfoJsonProd.has(Constants.PREMIUM_FEATURES),
                    Constants.PREMIUM_FEATURES
                            + " flag should not be active in token file");
        });
    }

    @Test
    void updateBuildFile_tokenExisting_commercialBannerBuildRequiredAndIsPremiumLike_premiumFeaturesFlagAdded()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(true);
        File tokenFile = prepareAndAssertTokenFile();

        addPremiumFeatureAndDAUFlagTrue(tokenFile);

        ClassLoader classLoader = new URLClassLoader(
                new URL[] { new File(baseDir, "target/test-classes/").toURI()
                        .toURL() },
                BuildFrontendUtilTest.class.getClassLoader());
        ClassFinder classFinder = new ClassFinder.DefaultClassFinder(
                classLoader);
        when(adapter.getClassFinder()).thenReturn(classFinder);

        withMockedLicenseChecker(false, () -> {
            BuildFrontendUtil.updateBuildFile(adapter, true, true);
            assertTrue(tokenFile.exists(), "Token file should still exist");
            JsonNode buildInfoJsonProd = JacksonUtils
                    .readTree(Files.readString(tokenFile.toPath()));
            assertTrue(
                    buildInfoJsonProd.get(Constants.PREMIUM_FEATURES)
                            .booleanValue(),
                    Constants.PREMIUM_FEATURES
                            + " flag should be active in token file");
        });
    }

    @Test
    void updateBuildFile_tokenExisting_commercialBannerBuildRequired_commercialBannerBuildEnabled_commercialBannerFlagAdded()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(true);
        File tokenFile = prepareAndAssertTokenFile();

        BuildFrontendUtil.updateBuildFile(adapter, true, true);
        assertTrue(tokenFile.exists(), "Token file should still exist");
        JsonNode buildInfoJsonProd = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));
        assertTrue(buildInfoJsonProd.has(Constants.COMMERCIAL_BANNER_TOKEN),
                Constants.COMMERCIAL_BANNER_TOKEN
                        + " flag should be active in token file");
    }

    @Test
    void updateBuildFile_tokenExisting_commercialBannerBuildRequired_commercialBannerBuildNotEnabled_throws()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(false);
        prepareAndAssertTokenFile();

        // If commercial banner is required but not enabled, it means there's an
        // issue
        // in the plugin license checking mechanism
        assertThrows(IllegalStateException.class,
                () -> BuildFrontendUtil.updateBuildFile(adapter, true, true));
    }

    @Test
    void updateBuildFile_tokenExisting_commercialBannerBuildNotRequired_commercialBannerBuildEnabled_commercialBannerFlagNotAdded()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(true);
        File tokenFile = prepareAndAssertTokenFile();

        BuildFrontendUtil.updateBuildFile(adapter, true, false);
        assertTrue(tokenFile.exists(), "Token file should still exist");
        JsonNode buildInfoJsonProd = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));
        assertFalse(buildInfoJsonProd.has(Constants.COMMERCIAL_BANNER_TOKEN),
                Constants.COMMERCIAL_BANNER_TOKEN
                        + " flag should not be active in token file");
    }

    @Test
    void updateBuildFile_tokenExisting_licenseNotRequired_commercialBannerBuildRequired_commercialBannerFlagNotAdded()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(true);
        File tokenFile = prepareAndAssertTokenFile();

        BuildFrontendUtil.updateBuildFile(adapter, false, true);
        assertTrue(tokenFile.exists(), "Token file should still exist");
        JsonNode buildInfoJsonProd = JacksonUtils
                .readTree(Files.readString(tokenFile.toPath()));
        assertFalse(buildInfoJsonProd.has(Constants.COMMERCIAL_BANNER_TOKEN),
                Constants.COMMERCIAL_BANNER_TOKEN
                        + " flag should not be active in token file");
    }

    @Test
    void validateLicense_commercialProducts_noLocalKeys_buildWithCommercialBannerDisabled_failsWithCommercialBannerSuggestion()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(false);

        Files.createDirectories(statsJson.toPath().getParent());
        Map<String, String> packages = new HashMap<>();
        packages.put("comm-component", "4.6.5");
        packages.put("comm-component2", "4.6.5");
        packages.put("@vaadin/button", "1.2.1");

        Set<String> commercialProducts = new HashSet<>();
        commercialProducts.add("comm-comp");
        commercialProducts.add("comm-comp2");

        Files.writeString(statsJson.toPath(),
                statsJsonWithCommercialComponents());
        List<String> modules = List.of("comm-component/foo.js",
                "comm-component2/bar.js");
        Map<ChunkInfo, List<String>> modulesMap = Collections
                .singletonMap(ChunkInfo.GLOBAL, modules);

        FrontendDependenciesScanner frontendDependencies = mock(
                FrontendDependenciesScanner.class);
        when(frontendDependencies.getPackages()).thenReturn(packages);
        when(frontendDependencies.getModules()).thenReturn(modulesMap);

        withMockedLicenseChecker(false, () -> {
            LicenseException exception = assertThrows(LicenseException.class,
                    () -> BuildFrontendUtil.validateLicenses(adapter,
                            frontendDependencies));
            commercialProducts.forEach(product -> assertTrue(
                    exception.getMessage().contains(product),
                    "Exception should list all commercial products but "
                            + product + " is missing"));
            assertTrue(
                    exception.getMessage().contains(
                            BuildTimeProperties.COMMERCIAL_WITH_BANNER),
                    "Expected exception message to suggest usage of commercial banner build");
            assertFalse(adapter.frontendOutputDirectory().exists(),
                    "Expected output directory to be deleted but was not");
        });
    }

    @Test
    void validateLicense_commercialFrontendProducts_noLocalKeys_buildWithCommercialBannerEnabled_propagateMissingKeyException()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(true);
        Files.createDirectories(statsJson.toPath().getParent());
        Map<String, String> packages = new HashMap<>();
        packages.put("comm-component", "4.6.5");
        packages.put("comm-component2", "4.6.5");
        packages.put("@vaadin/button", "1.2.1");

        Files.writeString(statsJson.toPath(),
                statsJsonWithCommercialComponents());
        List<String> modules = List.of("comm-component/foo.js",
                "comm-component2/bar.js");
        Map<ChunkInfo, List<String>> modulesMap = Collections
                .singletonMap(ChunkInfo.GLOBAL, modules);

        FrontendDependenciesScanner frontendDependencies = mock(
                FrontendDependenciesScanner.class);
        when(frontendDependencies.getPackages()).thenReturn(packages);
        when(frontendDependencies.getModules()).thenReturn(modulesMap);

        withMockedLicenseChecker(false, () -> {
            assertThrows(MissingLicenseKeyException.class,
                    () -> BuildFrontendUtil.validateLicenses(adapter,
                            frontendDependencies));
            assertTrue(adapter.frontendOutputDirectory().exists(),
                    "Expected output directory to be preserved but was not");
        });
    }

    @Test
    void validateLicense_commercialProducts_optimizeBundleDisabled_commercialBannerDisabled_failsWithOptimizeBundleAwareMessage()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(false);
        when(adapter.optimizeBundle()).thenReturn(false);

        Files.createDirectories(statsJson.toPath().getParent());
        Map<String, String> packages = new HashMap<>();
        packages.put("comm-component", "4.6.5");
        packages.put("comm-component2", "4.6.5");
        packages.put("@vaadin/button", "1.2.1");

        Set<String> commercialProducts = new HashSet<>();
        commercialProducts.add("comm-comp");
        commercialProducts.add("comm-comp2");

        Files.writeString(statsJson.toPath(),
                statsJsonWithCommercialComponents());
        List<String> modules = List.of("comm-component/foo.js",
                "comm-component2/bar.js");
        Map<ChunkInfo, List<String>> modulesMap = Collections
                .singletonMap(ChunkInfo.GLOBAL, modules);

        FrontendDependenciesScanner frontendDependencies = mock(
                FrontendDependenciesScanner.class);
        when(frontendDependencies.getPackages()).thenReturn(packages);
        when(frontendDependencies.getModules()).thenReturn(modulesMap);

        withMockedLicenseChecker(false, () -> {
            LicenseException exception = assertThrows(LicenseException.class,
                    () -> BuildFrontendUtil.validateLicenses(adapter,
                            frontendDependencies));
            commercialProducts.forEach(product -> assertTrue(
                    exception.getMessage().contains(product),
                    "Exception should list all commercial products but "
                            + product + " is missing"));
            String message = exception.getMessage();
            assertTrue(message.contains("optimizeBundle"),
                    "Expected message to mention the optimizeBundle property but was: "
                            + message);
            assertTrue(message.contains("vaadin-core"),
                    "Expected message to suggest switching to vaadin-core but was: "
                            + message);
            assertTrue(message.contains("provided"),
                    "Expected message to mention provided scope for add-on authors but was: "
                            + message);
            assertTrue(
                    message.contains(
                            BuildTimeProperties.COMMERCIAL_WITH_BANNER),
                    "Expected message to still suggest the commercial banner build but was: "
                            + message);
            assertFalse(adapter.frontendOutputDirectory().exists(),
                    "Expected output directory to be deleted but was not");
        });
    }

    @Test
    void validateLicense_commercialProducts_optimizeBundleDisabled_commercialBannerEnabled_propagateMissingKeyExceptionUnchanged()
            throws Exception {
        when(adapter.isCommercialBannerEnabled()).thenReturn(true);
        when(adapter.optimizeBundle()).thenReturn(false);

        Files.createDirectories(statsJson.toPath().getParent());
        Map<String, String> packages = new HashMap<>();
        packages.put("comm-component", "4.6.5");
        packages.put("comm-component2", "4.6.5");
        packages.put("@vaadin/button", "1.2.1");

        Files.writeString(statsJson.toPath(),
                statsJsonWithCommercialComponents());
        List<String> modules = List.of("comm-component/foo.js",
                "comm-component2/bar.js");
        Map<ChunkInfo, List<String>> modulesMap = Collections
                .singletonMap(ChunkInfo.GLOBAL, modules);

        FrontendDependenciesScanner frontendDependencies = mock(
                FrontendDependenciesScanner.class);
        when(frontendDependencies.getPackages()).thenReturn(packages);
        when(frontendDependencies.getModules()).thenReturn(modulesMap);

        withMockedLicenseChecker(false, () -> {
            assertThrows(MissingLicenseKeyException.class,
                    () -> BuildFrontendUtil.validateLicenses(adapter,
                            frontendDependencies));
            assertTrue(adapter.frontendOutputDirectory().exists(),
                    "Expected output directory to be preserved but was not");
        });
    }

    private void withMockedLicenseChecker(boolean isValidLicense,
            ThrowingRunnable test) throws IOException {
        try (MockedStatic<LicenseChecker> licenseChecker = mockStatic(
                LicenseChecker.class, Answers.RETURNS_MOCKS)) {
            licenseChecker.when(
                    () -> LicenseChecker.isValidLicense(any(), any(), any()))
                    .thenReturn(isValidLicense);
            licenseChecker
                    .when(() -> LicenseChecker.checkLicense(anyString(),
                            anyString(), any(BuildType.class), isNull()))
                    .then(i -> {
                        if (!isValidLicense) {
                            throw new MissingLicenseKeyException(
                                    new Product(i.getArgument(0),
                                            i.getArgument(1)),
                                    "Simulate missing license keys");
                        }
                        return null;
                    });
            test.run();
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws IOException;
    }

    private File prepareAndAssertTokenFile() throws URISyntaxException {
        fillAdapter();

        BuildFrontendUtil.propagateBuildInfo(adapter);

        File tokenFile = new File(resourceOutput, FrontendUtils.TOKEN_FILE);
        assertTrue(tokenFile.exists(), "Token file should have been created");
        return tokenFile;
    }

    @Test
    void runNodeUpdater_generateFeatureFlagsJsFile() throws Exception {
        setupPluginAdapterDefaults();

        File targetDir = baseDir.toPath().resolve(adapter.buildFolder())
                .toFile();
        targetDir.mkdirs();
        targetDir.deleteOnExit();
        File testClassesDir = targetDir.toPath().resolve("test-classes")
                .toFile();
        testClassesDir.mkdirs();
        testClassesDir.deleteOnExit();
        File featureFlagsResourceFile = new File(testClassesDir,
                FeatureFlags.PROPERTIES_FILENAME);
        FileUtils.write(featureFlagsResourceFile,
                "com.vaadin.experimental.exampleFeatureFlag = true\n");
        featureFlagsResourceFile.deleteOnExit();

        ClassLoader classLoader = new URLClassLoader(
                new URL[] { new File(baseDir, "target/test-classes/").toURI()
                        .toURL() },
                BuildFrontendUtilTest.class.getClassLoader());
        ClassFinder classFinder = new ClassFinder.DefaultClassFinder(
                classLoader);
        when(adapter.getClassFinder()).thenReturn(classFinder);
        lookup = spy(new LookupImpl(classFinder));
        when(adapter.createLookup(any())).thenReturn(lookup);
        doReturn(classFinder).when(lookup).lookup(ClassFinder.class);

        FrontendDependenciesScanner frontendDependencies = mock(
                FrontendDependenciesScanner.class);
        when(frontendDependencies.getPwaConfiguration())
                .thenReturn(new PwaConfiguration());
        BuildFrontendUtil.runNodeUpdater(adapter, frontendDependencies);

        File generatedFeatureFlagsFile = new File(adapter.generatedTsFolder(),
                FrontendUtils.FEATURE_FLAGS_FILE_NAME);
        String featureFlagsJs = Files
                .readString(generatedFeatureFlagsFile.toPath())
                .replace("\r\n", "\n");

        assertFalse(
                featureFlagsJs.contains(
                        "window.Vaadin.featureFlags.exampleFeatureFlag"),
                "Example feature should not be set at build time");
    }

    private void fillAdapter() throws URISyntaxException {
        when(adapter.nodeDownloadRoot())
                .thenReturn(URI.create("http://something/node/"));
        when(adapter.nodeVersion()).thenReturn("v0.0.0");
        when(adapter.frontendDirectory())
                .thenReturn(tmpDir.resolve("frontend").toFile());
        when(adapter.javaSourceFolder())
                .thenReturn(tmpDir.resolve("src/main/java").toFile());
        when(adapter.javaResourceFolder())
                .thenReturn(tmpDir.resolve("src/main/resources").toFile());
        when(adapter.applicationProperties()).thenReturn(tmpDir
                .resolve("src/main/resources/application.properties").toFile());
        when(adapter.openApiJsonFile()).thenReturn(tmpDir
                .resolve("target/generated-resources/openapi.json").toFile());
        when(adapter.buildFolder()).thenReturn("target");
    }

    private void writePackageJson(File nodeModulesFolder, String name,
            String version, String cvdlName) throws IOException {
        File componentFolder = new File(nodeModulesFolder, name);
        componentFolder.mkdirs();
        ObjectNode json = JacksonUtils.createObjectNode();
        json.put("name", name);
        json.put("version", version);
        if (cvdlName == null) {
            json.put("license", "MIT");
        } else {
            json.put("license", "CVDL");
            json.put("cvdlName", cvdlName);
        }
        FileUtils.write(new File(componentFolder, "package.json"),
                json.toString(), StandardCharsets.UTF_8);

    }

    private void setupPluginAdapterDefaults() throws URISyntaxException {
        when(adapter.nodeVersion())
                .thenReturn(FrontendTools.DEFAULT_NODE_VERSION);
        when(adapter.nodeDownloadRoot()).thenReturn(
                URI.create(NodeInstaller.DEFAULT_NODEJS_DOWNLOAD_ROOT));
        when(adapter.frontendDirectory()).thenReturn(
                new File(baseDir, FrontendUtils.DEFAULT_FRONTEND_DIR));
        when(adapter.buildFolder()).thenReturn(Constants.TARGET);
        when(adapter.npmFolder()).thenReturn(baseDir);
        File javaSourceFolder = new File(baseDir, "src/main/java");
        assertTrue(javaSourceFolder.mkdirs());
        when(adapter.javaSourceFolder()).thenReturn(javaSourceFolder);
        File javaResourceFolder = new File(baseDir, "src/main/resources");
        assertTrue(javaResourceFolder.mkdirs());
        when(adapter.javaResourceFolder()).thenReturn(javaResourceFolder);
        when(adapter.openApiJsonFile())
                .thenReturn(new File(new File(baseDir, Constants.TARGET),
                        "classes/com/vaadin/hilla/openapi.json"));
        when(adapter.getClassFinder())
                .thenReturn(new ClassFinder.DefaultClassFinder(
                        this.getClass().getClassLoader()));
        when(adapter.runNpmInstall()).thenReturn(true);
    }

    private void addPremiumFeatureAndDAUFlagTrue(File tokenFile)
            throws IOException {
        // simulates true value placed into pre-compiled bundle
        // when bundle is compiled on Vaadin CI server
        String tokenJson = FileUtils.readFileToString(tokenFile,
                StandardCharsets.UTF_8);
        ObjectNode buildInfo = JacksonUtils.readTree(tokenJson);
        buildInfo.put(Constants.PREMIUM_FEATURES, true);
        buildInfo.put(Constants.DAU_TOKEN, true);

        FileIOUtils.writeIfChanged(tokenFile,
                buildInfo.toPrettyString() + "\n");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void runVite_nonZeroExit_doesNotLeakEnvironment() throws Exception {
        FrontendTools frontendTools = mockFrontendToolsWithFakeNode("""
                #!/bin/sh
                echo TEST_OUTPUT_LINE
                exit 7
                """);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> BuildFrontendUtil.runVite(adapter, frontendTools));

        String message = ex.getMessage();
        assertTrue(message.contains("exited with non-zero exit code 7"),
                () -> "missing exit code in: " + message);
        assertTrue(message.contains("TEST_OUTPUT_LINE"),
                () -> "missing process output in: " + message);
        // zt-exec exception messages started with "with environment {…}" —
        // proving its absence proves we are off the leak path.
        assertFalse(message.contains("with environment"),
                () -> "leaked env marker in: " + message);
        // No zt-exec exception should be chained as cause.
        assertEquals(null, ex.getCause());
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void runVite_removesBundleFilesOfPreviousBuild() throws Exception {
        Path webapp = adapter.frontendOutputDirectory().toPath();
        Path newChunk = webapp.resolve("VAADIN/build/indexhtml-NEW.js");
        // The fake Vite build writes a chunk, which must survive the cleanup
        FrontendTools frontendTools = mockFrontendToolsWithFakeNode("""
                #!/bin/sh
                mkdir -p "%1$s"
                echo new > "%2$s"
                """.formatted(newChunk.getParent(), newChunk));

        Path staleChunk = webapp.resolve("VAADIN/build/indexhtml-OLD.js");
        Path themeResource = webapp
                .resolve("VAADIN/static/themes/my-theme/styles.css");
        Files.createDirectories(staleChunk.getParent());
        Files.writeString(staleChunk, "old");
        Files.createDirectories(themeResource.getParent());
        Files.writeString(themeResource, "theme");

        BuildFrontendUtil.runVite(adapter, frontendTools);

        assertFalse(Files.exists(staleChunk),
                "Chunk of the previous build should be removed");
        assertTrue(Files.exists(newChunk),
                "Chunk written by the build should be kept");
        assertTrue(Files.exists(themeResource),
                "Resources outside VAADIN/build should be kept");
    }

    private FrontendTools mockFrontendToolsWithFakeNode(String script)
            throws Exception {
        File fakeNode = new File(baseDir, "fake-node.sh");
        Files.writeString(fakeNode.toPath(), script);
        assertTrue(fakeNode.setExecutable(true));

        FrontendTools frontendTools = mock(FrontendTools.class);
        when(frontendTools.getNodeExecutable())
                .thenReturn(fakeNode.getAbsolutePath());
        when(frontendTools.getNpmPackageExecutable("vite", "vite", baseDir))
                .thenReturn(new File(baseDir, "node_modules/vite/bin/vite.js")
                        .toPath());
        return frontendTools;
    }

    private static String statsJsonWithCommercialComponents() {
        return """
                    {
                        "cvdlModules": {
                           "component": {
                                "name": "component",
                                "version":"1.2.3"
                           },
                           "comm-component": {
                                "name":"comm-comp",
                                "version":"4.6.5"
                           },
                           "comm-component2": {
                                "name":"comm-comp2",
                                "version":"4.6.5"
                           }
                        }
                    }
                """;
    }
}
