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
package com.vaadin.flow.server.frontend;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.DomEvent;
import com.vaadin.flow.component.EventData;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.DevBundleUtils;
import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.Template;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.internal.JsWithExecutionContext;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.LoadDependenciesOnStartup;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.PwaConfiguration;
import com.vaadin.flow.server.frontend.scanner.ChunkInfo;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.CssData;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;
import com.vaadin.flow.testutil.TestUtils;
import com.vaadin.flow.theme.ThemeDefinition;
import com.vaadin.tests.util.MockOptions;

import static com.vaadin.flow.internal.FrontendUtils.DEFAULT_FRONTEND_DIR;
import static com.vaadin.flow.internal.FrontendUtils.INDEX_HTML;
import static com.vaadin.flow.server.Constants.DEV_BUNDLE_JAR_PATH;
import static com.vaadin.flow.server.Constants.PROD_BUNDLE_JAR_PATH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.contains;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BundleValidationTest {

    public static final String BLANK_PACKAGE_JSON_WITH_HASH = "{\n \"dependencies\": {}, \"vaadin\": { \"hash\": \"a5\"} \n}";

    public static final String PACKAGE_JSON_DEPENDENCIES = "packageJsonDependencies";
    public static final String ENTRY_SCRIPTS = "entryScripts";
    public static final String BUNDLE_IMPORTS = "bundleImports";
    public static final String FRONTEND_HASHES = "frontendHashes";
    public static final String THEME_JSON_CONTENTS = "themeJsonContents";
    public static final String PACKAGE_JSON_HASH = "packageJsonHash";
    public static final String PWA_OFFLINE_PATH = "pwaOfflinePath";
    public static final String PWA_OFFLINE_ENABLED = "pwaOfflineEnabled";

    private static final String NPM_PACKAGE_TEMPLATE = "@vaadin-component-factory/vcf-breadcrumb/dist/src/vcf-breadcrumbs.js";
    private static final String PROJECT_TEMPLATE = "./my-lit-element-view.js";
    private static final String JAR_PACKAGED_TEMPLATE = "my-addon/my-lit-view.js";

    private static final String THEME_UTIL_JS;
    static {
        try {
            THEME_UTIL_JS = IOUtils.toString(
                    BundleValidationTest.class.getClassLoader()
                            .getResourceAsStream(
                                    "META-INF/frontend/theme-util.js"),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }

    }

    static Stream<Mode> modes() {
        return Stream.of(Mode.PRODUCTION_PRECOMPILED_BUNDLE,
                Mode.DEVELOPMENT_BUNDLE);
    }

    private Mode mode;

    @TempDir
    File temporaryFolder;

    private Options options;

    ClassFinder finder;

    private Map<String, String> jarResources = new HashMap<>();

    private MockedStatic<FrontendBuildUtils> frontendBuildUtils;

    private MockedStatic<DevBundleUtils> devBundleUtils;

    private MockedStatic<ProdBundleUtils> prodBundleUtils;

    private MockedStatic<BundleValidationUtil> bundleUtils;

    private MockedStatic<FileIOUtils> ioUtils;

    private String bundleLocation;

    private FrontendDependenciesScanner depScanner;

    @BeforeEach
    void init() {
        finder = spy(new ClassFinder.DefaultClassFinder(
                this.getClass().getClassLoader()));
        depScanner = mock(FrontendDependenciesScanner.class);
        options = new MockOptions(finder, temporaryFolder)
                .withBuildDirectory("target")
                .withFrontendDependenciesScanner(depScanner);
        options.copyResources(Collections.emptySet());
        frontendBuildUtils = mockStatic(FrontendBuildUtils.class,
                Mockito.CALLS_REAL_METHODS);
        devBundleUtils = mockStatic(DevBundleUtils.class,
                Mockito.CALLS_REAL_METHODS);
        prodBundleUtils = mockStatic(ProdBundleUtils.class,
                Mockito.CALLS_REAL_METHODS);
        bundleUtils = mockStatic(BundleValidationUtil.class,
                Mockito.CALLS_REAL_METHODS);
        ioUtils = mockStatic(FileIOUtils.class, Mockito.CALLS_REAL_METHODS);
    }

    private void setupMode(Mode mode) {
        this.mode = mode;
        options.withProductionMode(mode.isProduction());
        bundleLocation = mode.isProduction() ? Constants.PROD_BUNDLE_NAME
                : Constants.DEV_BUNDLE_NAME;
    }

    @AfterEach
    void teardown() {
        frontendBuildUtils.close();
        devBundleUtils.close();
        prodBundleUtils.close();
        bundleUtils.close();
        ioUtils.close();
        File needsBuildFile = new File(options.getResourceOutputDirectory(),
                Constants.NEEDS_BUNDLE_BUILD_FILE);
        if (needsBuildFile.exists()) {
            needsBuildFile.delete();
        }
    }

    private ObjectNode getBasicStats() {
        ObjectNode stats = JacksonUtils.createObjectNode();

        ObjectNode packageJsonDependencies = JacksonUtils.createObjectNode();
        ObjectNode frontendHashes = JacksonUtils.createObjectNode();
        ObjectNode themeJsonContents = JacksonUtils.createObjectNode();

        ArrayNode entryScripts = JacksonUtils.createArrayNode();
        ArrayNode bundleImports = JacksonUtils.createArrayNode();

        stats.set(PACKAGE_JSON_DEPENDENCIES, packageJsonDependencies);
        stats.set(ENTRY_SCRIPTS, entryScripts);
        stats.set(BUNDLE_IMPORTS, bundleImports);
        stats.set(FRONTEND_HASHES, frontendHashes);
        stats.set(THEME_JSON_CONTENTS, themeJsonContents);
        stats.put(PACKAGE_JSON_HASH, "aHash");

        NodeUpdater nodeUpdater = new NodeUpdater(options) {
            @Override
            public void execute() {
                // NO-OP
            }
        };

        // Add default packageJson dependencies
        for (Map.Entry<String, String> dependency : nodeUpdater
                .getDefaultDependencies().entrySet()) {
            packageJsonDependencies.put(dependency.getKey(),
                    dependency.getValue());
        }

        frontendHashes.put("theme-util.js",
                BundleValidationUtil.calculateHash(THEME_UTIL_JS));
        jarResources.put("theme-util.js", THEME_UTIL_JS);
        // A bundle carries the JavaScript declared by the JavaScript
        // definitions
        frontendHashes.put(
                FrontendUtils.GENERATED
                        + FrontendUtils.JS_DEFINITIONS_FILE_NAME,
                BundleValidationUtil
                        .calculateHash(new TaskGenerateJsDefinitions(options)
                                .getFileContent()));
        return stats;
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noDevBundle_bundleCompilationRequires(Mode mode) {
        setupMode(mode);
        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                options.getFrontendDependenciesScanner(), mode);
        assertTrue(needsBuild,
                "Bundle should require creation if not available");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void devBundleStatsJsonMissing_bundleCompilationRequires(Mode mode) {
        setupMode(mode);
        devBundleUtils
                .when(() -> DevBundleUtils.getDevBundleFolder(any(), any()))
                .thenReturn(temporaryFolder);
        devBundleUtils.when(() -> DevBundleUtils
                .findBundleStatsJson(temporaryFolder, "target"))
                .thenReturn(null);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                options.getFrontendDependenciesScanner(), mode);
        assertTrue(needsBuild, "Missing stats.json should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void hashesMatch_noNpmPackages_noCompilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        setupMatchingBundle();

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Matching hashes should not require compilation");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void templateFromNpmPackageMissingInBundle_compilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        setupMatchingBundle();

        doReturn(Collections.singleton(NpmPackageTemplate.class)).when(finder)
                .getSubTypesOf(Template.class);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "A template source that is only available in node_modules "
                        + "requires bundling when the bundle does not have it");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void templateFromNpmPackageInBundle_noCompilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        setupMatchingBundle();

        doReturn(Collections.singleton(NpmPackageTemplate.class)).when(finder)
                .getSubTypesOf(Template.class);
        givenTemplateInBundle(NPM_PACKAGE_TEMPLATE);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "A template source that the bundle has should not require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void templateFromProjectMissingInBundle_noCompilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        setupMatchingBundle();

        File templateFile = new File(temporaryFolder,
                DEFAULT_FRONTEND_DIR + "my-lit-element-view.js");
        FileUtils.forceMkdir(templateFile.getParentFile());
        templateFile.createNewFile();

        doReturn(Collections.singleton(ProjectTemplate.class)).when(finder)
                .getSubTypesOf(Template.class);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "A template source from the project is copied on every build "
                        + "and should not require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void templateFromAddonJarMissingInBundle_noCompilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        setupMatchingBundle();

        jarResources.put(JAR_PACKAGED_TEMPLATE, "export {}");
        doReturn(Collections.singleton(JarPackagedTemplate.class)).when(finder)
                .getSubTypesOf(Template.class);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "A template source packaged in an add-on jar is copied on "
                        + "every build and should not require bundling");
    }

    private void setupMatchingBundle() throws IOException {
        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, "{\"dependencies\": {"
                + "\"@vaadin/router\": \"1.7.5\"}, \"vaadin\": { \"hash\": \"aHash\"} }",
                StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");

        setupFrontendUtilsMock(stats);
    }

    private void givenTemplateInBundle(String jsModule) throws IOException {
        String bundleFile = Constants.TEMPLATE_DIRECTORY + jsModule;
        if (mode.isProduction()) {
            prodBundleUtils
                    .when(() -> ProdBundleUtils.hasBundleFile(any(File.class),
                            any(ClassFinder.class), eq(bundleFile)))
                    .thenReturn(true);
        } else {
            // The dev bundle folder is mocked to the temporary folder
            File templateFile = new File(temporaryFolder, bundleFile);
            FileUtils.forceMkdir(templateFile.getParentFile());
            templateFile.createNewFile();
        }
    }

    @ParameterizedTest
    @MethodSource("modes")
    void loadDependenciesOnStartup_annotatedClassInProject_compilationRequiredForProduction(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, "{\"dependencies\": {"
                + "\"@vaadin/router\": \"1.7.5\"}, \"vaadin\": { \"hash\": \"aHash\"} }",
                StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");

        setupFrontendUtilsMock(stats);

        when(finder.getAnnotatedClasses(LoadDependenciesOnStartup.class))
                .thenReturn(Collections.singleton(AllEagerAppConf.class));

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "'LoadDependenciesOnStartup' annotation requires build");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void hashesMatch_statsMissingNpmPackages_compilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, "{\"dependencies\": {"
                + "\"@vaadin/router\": \"1.7.5\"}, \"vaadin\": { \"hash\": \"aHash\"} }",
                StandardCharsets.UTF_8);

        Map<String, String> packages = new HashMap<>();
        packages.put("@vaadin/router", "1.7.5");
        packages.put("@vaadin/text", "1.0.0");
        when(depScanner.getPackages()).thenReturn(packages);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild, "Missing npmPackage should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void hashesMatch_statsMissingPackageJsonPackage_compilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "1.7.5",
                    "@vaadin/text":"1.0.0"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Bundle missing module dependency should rebuild");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void hashesMatch_packageJsonMissingNpmPackages_statsHasJsonPackages_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, "{\"dependencies\": {"
                + "\"@vaadin/router\": \"1.7.5\"}, \"vaadin\": { \"hash\": \"aHash\"} }",
                StandardCharsets.UTF_8);

        when(depScanner.getPackages())
                .thenReturn(Collections.singletonMap("@vaadin/text", "1.0.0"));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("@vaadin/text",
                "1.0.0");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Not missing npmPackage in stats.json should not require compilation");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void packageJsonContainsOldVersion_versionsJsonUpdates_noCompilation(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        File versionsFolder = new File(temporaryFolder, "versions");
        versionsFolder.mkdirs();
        File versions = new File(versionsFolder, "versions.json");
        versions.createNewFile();
        FileUtils.write(versions, """
                {
                  "core": {
                    "vaadin-router": {
                      "jsVersion": "2.0.3",
                      "npmName": "@vaadin/router",
                      "releasenotes": true
                    }
                  },
                  "platform": "123-SNAPSHOT"
                }
                """, StandardCharsets.UTF_8);

        when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of(versionsFolder.toURI().toURL()));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "2.0.3");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "versions.json should have updated version to expected.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void packageJsonContainsOldVersionsAfterVersionUpdate_updatedStatsMatches_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "1.7.5",
                    "@vaadin/text": "1.0.0"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        Map<String, String> packages = new HashMap<>();
        packages.put("@vaadin/router", "1.9.2");
        packages.put("@vaadin/text", "2.1.0");
        when(depScanner.getPackages()).thenReturn(packages);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.9.2");
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("@vaadin/text",
                "2.1.0");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Not missing npmPackage in stats.json should not require compilation");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noPackageJsonHashAfterCleanFrontend_statsHasDefaultJsonPackages_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "name": "no-name",
                  "license": "UNLICENSED",
                  "dependencies": {
                    "@vaadin/router": "1.7.5"
                  },
                  "devDependencies": {}
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages())
                .thenReturn(Collections.singletonMap("@vaadin/text", "1.0.0"));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("@vaadin/text",
                "1.0.0");
        stats.put(PACKAGE_JSON_HASH,
                "af45419b27dcb44b875197df4347b97316cc8fa6055458223a73aedddcfe7cc6");
        ((ArrayNode) stats.get(ENTRY_SCRIPTS))
                .add("VAADIN/build/indexhtml-aa31f040.js");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Not missing npmPackage in stats.json should not require compilation");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noPackageJsonHashAfterCleanFrontend_statsMissingDefaultJsonPackages_compilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "name": "no-name",
                  "license": "UNLICENSED",
                  "dependencies": {
                    "@vaadin/router": "1.7.5"
                  },
                  "devDependencies": {}
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages())
                .thenReturn(Collections.singletonMap("@vaadin/text", "1.0.0"));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Missing npmPackage in stats.json should require compilation");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void hashesMatch_packageJsonHasRange_statsHasFixed_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Not missing npmPackage in stats.json should not require compilation");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void hashesMatch_packageJsonHasTildeRange_statsHasNewerFixed_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "~1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.6");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "No compilation if tilde range only patch update");

        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.1");
        setupFrontendUtilsMock(stats);

        needsBuild = BundleValidationUtil.needsBuild(options, depScanner, mode);
        assertTrue(needsBuild,
                "Compilation required if minor version change for tilde range");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void hashesMatch_packageJsonHasCaretRange_statsHasNewerFixed_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "No compilation if caret range only minor version update");

        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "2.0.0");
        setupFrontendUtilsMock(stats);

        needsBuild = BundleValidationUtil.needsBuild(options, depScanner, mode);
        assertTrue(needsBuild,
                "Compilation required if major version change for caret range");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void packageJsonHasOldPlatformDependencies_statsDoesNotHaveThem_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@polymer/iron-list": "3.1.0",
                    "@vaadin/vaadin-accordion": "23.3.7"
                  },
                  "vaadin": {
                    "dependencies": {
                      "@polymer/iron-list": "3.1.0",
                      "@vaadin/vaadin-accordion": "23.3.7"
                    },
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/accordion", "24.0.0.beta2");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "No compilation expected if package.json has "
                        + "only dependencies from older Vaadin version not "
                        + "presenting in a newer version");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noPackageJson_defaultPackagesAndModulesInStats_noBuildNeeded(
            Mode mode) {
        setupMode(mode);
        when(depScanner.getPackages())
                .thenReturn(Collections.singletonMap("@vaadin/text", "1.0.0"));

        String defaultHash = BundleValidationUtil
                .getDefaultPackageJson(options, depScanner, null)
                .get(NodeUpdater.VAADIN_DEP_KEY).get(NodeUpdater.HASH_KEY)
                .textValue();

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("@vaadin/text",
                "1.0.0");
        stats.put(PACKAGE_JSON_HASH, defaultHash);

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Default package.json should be built and validated");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noPackageJson_defaultPackagesInStats_missingNpmModules_buildNeeded(
            Mode mode) {
        setupMode(mode);
        when(depScanner.getPackages())
                .thenReturn(Collections.singletonMap("@vaadin/text", "1.0.0"));

        String defaultHash = BundleValidationUtil
                .getDefaultPackageJson(options, depScanner, null)
                .get(NodeUpdater.VAADIN_DEP_KEY).get(NodeUpdater.HASH_KEY)
                .textValue();

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");
        stats.put(PACKAGE_JSON_HASH, defaultHash);

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Missing NpmPackage with default bundle should require rebuild");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noPackageJson_defaultPackagesInStats_noBuildNeeded(Mode mode) {
        setupMode(mode);
        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        String defaultHash = BundleValidationUtil
                .getDefaultPackageJson(options, depScanner, null)
                .get(NodeUpdater.VAADIN_DEP_KEY).get(NodeUpdater.HASH_KEY)
                .textValue();

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");
        stats.put(PACKAGE_JSON_HASH, defaultHash);

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Default package.json should be built and validated");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void generatedFlowImports_bundleMissingImports_buildRequired(Mode mode)
            throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());
        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "@polymer/paper-checkbox/paper-checkbox.js")));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports
                .add("@Frontend/generated/jar-resources/dndConnector-es6.js");
        bundleImports.add("@polymer/paper-input/paper-input.js");
        bundleImports.add(
                "@Frontend/generated/jar-resources/ConnectionIndicator.js");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Compilation required as stats.json missing import");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void generatedFlowImports_bundleHasAllImports_noBuildRequired(Mode mode)
            throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());
        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "@polymer/paper-checkbox/paper-checkbox.js")));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("@polymer/paper-checkbox/paper-checkbox.js");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "All imports in stats, no compilation required");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "import 'Frontend/a.js';|Frontend/a.js",
            "import { injectGlobalCss } from 'Frontend/b.js';|Frontend/b.js",
            // How the modules of JavaScript definitions are imported
            "import * as $m from \"Frontend/c.js\";|Frontend/c.js",
            "import * as $m from \"Frontend/it's.js\";|Frontend/it's.js",
            "import * as $m from \"Frontend/a\\\"b\\\\c.js\";|Frontend/a\"b\\c.js",
            // Written as it is, so a backslash stays
            "import 'Frontend/a\\b.js';|Frontend/a\\b.js" })
    void findImportedPath_eitherQuote_pathWithoutEscapes(String line,
            String path) {
        assertEquals(path, BundleValidationUtil.findImportedPath(line));
    }

    @Test
    void findImportedPath_escapedLineBreak_lineBreakInPath() {
        assertEquals("Frontend/a\nb.js", BundleValidationUtil.findImportedPath(
                "import * as $m from \"Frontend/a\\nb.js\";"));
    }

    @ParameterizedTest
    @MethodSource("modes")
    void moduleOfModuleDefinitionInBundle_noBuildRequired(Mode mode)
            throws IOException, NoSuchMethodException {
        assertFalse(
                needsBuildForModuleDefinition(mode,
                        "export const helper = () => {};"),
                "a bundle that has the module of the definition should not be rebuilt");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void moduleImportedWithoutExtensionChanged_buildRequired(Mode mode)
            throws IOException, NoSuchMethodException {
        assertTrue(
                needsBuildForModuleDefinition(mode,
                        "export const helper = () => 1;"),
                "a changed module imported without its extension should make the bundle be rebuilt");
    }

    // The bundle has hashed bundled-helper.ts, which the definition imports
    // without its extension, with the given content of the file
    private boolean needsBuildForModuleDefinition(Mode mode,
            String helperContent) throws IOException, NoSuchMethodException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        File frontend = options.getFrontendDirectory();
        FileUtils.forceMkdir(frontend);
        Files.writeString(new File(frontend, "bundled-connector.js").toPath(),
                "export const initLazy = () => {};");
        Files.writeString(new File(frontend, "bundled-helper.ts").toPath(),
                helperContent);
        doReturn(Set.of(BundledConnectorJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);
        // Registered by the imports the application loads when it starts
        when(depScanner.groupByChunk(any())).thenReturn(Map.of(ChunkInfo.GLOBAL,
                Set.of(BundledConnectorJs.class.getName())));

        ObjectNode stats = getBasicStats();
        ((ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/bundled-connector.js")
                .add("Frontend/bundled-helper");
        // Hashed under the name of the file, as the bundle hashes its modules
        ((ObjectNode) stats.get(FRONTEND_HASHES))
                .put("bundled-connector.js",
                        BundleValidationUtil.calculateHash(
                                "export const initLazy = () => {};"))
                .put("bundled-helper.ts", BundleValidationUtil
                        .calculateHash("export const helper = () => {};"));
        String initLazy = JsCall.functionId(
                BundledConnectorJs.class.getMethod("initLazy", Element.class));
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY)
                .add(initLazy);
        stats.putObject(BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY).put(
                initLazy, BundledConnectorJs.class.getName() + ".initLazy/1");
        setupFrontendUtilsMock(stats);

        return BundleValidationUtil.needsBuild(options, depScanner, mode);
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themedGeneratedFlowImports_bundleUsesTheme_noBuildRequired(Mode mode)
            throws IOException {
        setupMode(mode);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());
        when(depScanner.getModules()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL,
                Collections.singletonList("@vaadin/grid/src/vaadin-grid.js")));
        when(depScanner.getTheme())
                .thenReturn(new NodeTestComponents.LumoTest());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("@vaadin/grid/src/vaadin-grid.js");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "All themed imports in stats, no compilation required");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void frontendFileHashMatches_noBundleRebuild(Mode mode) throws IOException {
        setupMode(mode);
        String fileContent = "TodoContent";

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "Frontend/generated/jar-resources/TodoTemplate.js")));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("./generated/jar-resources/TodoTemplate.js");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("TodoTemplate.js",
                BundleValidationUtil.calculateHash(fileContent));
        jarResources.put("TodoTemplate.js", fileContent);

        setupFrontendUtilsMock(stats);
        devBundleUtils
                .when(() -> DevBundleUtils.getDevBundleFolder(any(), any()))
                .thenReturn(temporaryFolder);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild, "Jar fronted file content hash should match.");
    }

    static Stream<Arguments> modesAndBundleHashes() {
        // What the stats say the bundle was built with: a hash the declarations
        // do not produce, so it was built with another version of them, and no
        // hash at all, as in a bundle built before any definition existed
        return modes().flatMap(mode -> Stream.of(
                Arguments.of(mode,
                        "not the hash of what the interfaces declare"),
                Arguments.of(mode, null)));
    }

    @ParameterizedTest
    @MethodSource("modesAndBundleHashes")
    void jsDefinitionJavaScriptNotInTheBundle_bundleRebuild(Mode mode,
            String bundleHash) {
        setupMode(mode);

        ObjectNode stats = getBasicStats();
        ObjectNode hashes = (ObjectNode) stats.get(FRONTEND_HASHES);
        String generatedFile = FrontendUtils.GENERATED
                + FrontendUtils.JS_DEFINITIONS_FILE_NAME;
        if (bundleHash == null) {
            hashes.remove(generatedFile);
        } else {
            hashes.put(generatedFile, bundleHash);
        }
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);

        assertTrue(needsBuild,
                "JavaScript declared by a JavaScript definition that the bundle was not built with should trigger a rebuild, whether the bundle carries another version of it or none at all");
    }

    static Stream<Arguments> modesAndBundledFunctions() {
        // What the stats say the bundle registers: the functions the
        // application needs among others, and only one of them among others
        String alsoBundled = JsCall.functionId("this.blur()", 0, false);
        return modes()
                .flatMap(mode -> Stream.of(
                        Arguments.of(mode,
                                List.of("another function", alsoBundled,
                                        JsCall.functionId("this.focus()", 0,
                                                false)),
                                false),
                        Arguments.of(mode,
                                List.of("another function", alsoBundled),
                                true)));
    }

    @ParameterizedTest
    @MethodSource("modesAndBundledFunctions")
    void bundleListsFunctions_rebuildOnlyWhenOneIsMissing(Mode mode,
            List<String> bundledFunctionIds, boolean expectedNeedsBuild) {
        setupMode(mode);
        doReturn(Set.of(BundledJs.class, AlsoBundledJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);

        ObjectNode stats = getBasicStats();
        // The whole file differs, as the bundle was built with more
        // definitions than the application has
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.GENERATED
                        + FrontendUtils.JS_DEFINITIONS_FILE_NAME,
                "not the hash of what the interfaces declare");
        ArrayNode functionIds = stats
                .putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY);
        bundledFunctionIds.forEach(functionIds::add);
        if (mode == Mode.DEVELOPMENT_BUNDLE) {
            // A development bundle names its functions as the application
            // does, a production bundle names none
            ObjectNode names = stats.putObject(
                    BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY);
            names.put(JsCall.functionId("this.focus()", 0, false),
                    BundledJs.class.getName() + ".focus/0");
            names.put(JsCall.functionId("this.blur()", 0, false),
                    AlsoBundledJs.class.getName() + ".blur/0");
        }
        setupFrontendUtilsMock(stats);

        Logger logger = Mockito.spy(Logger.class);
        boolean needsBuild;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BundleValidationUtil.class))
                    .thenReturn(logger);
            needsBuild = BundleValidationUtil.needsBuild(options, depScanner,
                    mode);
        }

        assertEquals(expectedNeedsBuild, needsBuild);
        // A developer has to know which class to look at, and only that one
        Mockito.verify(logger, Mockito.times(expectedNeedsBuild ? 1 : 0)).info(
                Mockito.contains("the bundle does not carry"),
                Mockito.eq(BundledJs.class.getName()));
    }

    static Stream<Arguments> modesAndImportedFileContents() {
        // What the frontend file of the project, imported with a query, and
        // the one of a jar that a definition imports hold, when the bundle was
        // built with the first. No file at all is a deleted one.
        return modes().flatMap(mode -> Stream.of(
                Arguments.of(mode, "export const project = 1;",
                        "export const addon = 1;", false),
                Arguments.of(mode, "export const project = 2;",
                        "export const addon = 1;", true),
                Arguments.of(mode, "export const project = 1;",
                        "export const addon = 2;", true),
                Arguments.of(mode, null, "export const addon = 1;", true),
                Arguments.of(mode, "export const project = 1;", null, true)));
    }

    @ParameterizedTest
    @MethodSource("modesAndImportedFileContents")
    void fileImportedByADefinitionChanged_bundleRebuild(Mode mode,
            String projectContent, String addonContent,
            boolean expectedNeedsBuild)
            throws IOException, NoSuchMethodException {
        setupMode(mode);
        doReturn(Set.of(ImportingBundledJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);
        // Found in a jar, so imported from where the build copies it. A jar
        // that is gone takes the file off the class path too.
        if (addonContent != null) {
            doReturn(new File(temporaryFolder, "definition-addon.js").toURI()
                    .toURL()).when(finder)
                    .getResource(Constants.RESOURCES_FRONTEND_DEFAULT
                            + "/definition-addon.js");
        }
        File projectFile = new File(options.getFrontendDirectory(),
                "definition-project.js");
        FileUtils.forceMkdir(projectFile.getParentFile());
        if (projectContent != null) {
            Files.writeString(projectFile.toPath(), projectContent);
        }
        if (addonContent != null) {
            jarResources.put("definition-addon.js", addonContent);
        }

        ObjectNode stats = getBasicStats();
        ObjectNode hashes = (ObjectNode) stats.get(FRONTEND_HASHES);
        hashes.put("definition-project.js", BundleValidationUtil
                .calculateHash("export const project = 1;"));
        hashes.put("definition-addon.js",
                BundleValidationUtil.calculateHash("export const addon = 1;"));
        String focus = JsCall
                .functionId(ImportingBundledJs.class.getMethod("focus"));
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY)
                .add(focus);
        stats.putObject(BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY)
                .put(focus, ImportingBundledJs.class.getName() + ".focus/0");
        setupFrontendUtilsMock(stats);

        assertEquals(expectedNeedsBuild,
                BundleValidationUtil.needsBuild(options, depScanner, mode),
                "a changed file that a definition imports should make the bundle be rebuilt");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void importsTheBundleHashesNoFileFor_noBundleRebuild(Mode mode)
            throws IOException, NoSuchMethodException {
        // Vite builds both, but the stats hash neither under the path it is
        // imported by: one has a query, the other no extension
        setupMode(mode);
        doReturn(Set.of(UnhashedImportsJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);
        File frontend = options.getFrontendDirectory();
        FileUtils.forceMkdir(frontend);
        Files.writeString(new File(frontend, "definition-styles.css").toPath(),
                "p {}");
        Files.writeString(new File(frontend, "definition-probe.js").toPath(),
                "export const apply = () => {};");

        ObjectNode stats = getBasicStats();
        String apply = JsCall
                .functionId(UnhashedImportsJs.class.getMethod("apply"));
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY)
                .add(apply);
        stats.putObject(BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY)
                .put(apply, UnhashedImportsJs.class.getName() + ".apply/0");
        setupFrontendUtilsMock(stats);

        assertFalse(BundleValidationUtil.needsBuild(options, depScanner, mode),
                "a bundle that carries the function should not be rebuilt for an import it hashes no file for");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void fileImportedByADefinitionAndTheApplication_noBundleRebuild(Mode mode)
            throws IOException, NoSuchMethodException {
        // The definition check runs first and the check of the imports of the
        // application still needs the hash of the file afterwards
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectFrontendFileStub();
        when(depScanner.getModules()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL,
                Collections.singletonList("Frontend/views/lit-view.ts")));
        doReturn(Set.of(ImportingAppModuleJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);

        ObjectNode stats = getBasicStats();
        ((ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/views/lit-view.ts");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("views/lit-view.ts",
                BundleValidationUtil.calculateHash("Some codes"));
        String render = JsCall
                .functionId(ImportingAppModuleJs.class.getMethod("render"));
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY)
                .add(render);
        stats.putObject(BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY).put(
                render, ImportingAppModuleJs.class.getName() + ".render/0");
        setupFrontendUtilsMock(stats);

        assertFalse(BundleValidationUtil.needsBuild(options, depScanner, mode),
                "an unchanged file imported both ways should not make the bundle be rebuilt");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void definitionImportingAMissingModule_bundleRebuild(Mode mode)
            throws IOException, NoSuchMethodException {
        setupMode(mode);
        doReturn(Set.of(MissingModuleJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);
        ObjectNode stats = getBasicStats();
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY);
        stats.putObject(BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY);
        setupFrontendUtilsMock(stats);

        Logger logger = Mockito.spy(Logger.class);
        boolean needsBuild;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BundleValidationUtil.class))
                    .thenReturn(logger);
            needsBuild = BundleValidationUtil.needsBuild(options, depScanner,
                    mode);
        }

        // So that the build runs and stops on the module, rather than an
        // existing bundle running without the function
        assertTrue(needsBuild);
        Mockito.verify(logger).info(
                Mockito.contains("the bundle does not carry"),
                Mockito.eq(MissingModuleJs.class.getName()));
    }

    static Stream<Arguments> unbundledDefinitions() {
        // The mode, the missing definition, whether the Content Security
        // Policy mode is off, and whether the bundle is rebuilt for it
        Mode dev = Mode.DEVELOPMENT_BUNDLE;
        return Stream.of(
                // Development mode sends its JavaScript as a string instead
                Arguments.of(dev, BundledJs.class, true, false),
                Arguments.of(dev, SnippetJs.class, true, false),
                // Unless the policy mode keeps strings from being sent
                Arguments.of(dev, BundledJs.class, false, true),
                Arguments.of(dev, SnippetJs.class, false, true),
                // A production build too, by the mode of the build
                Arguments.of(Mode.PRODUCTION_PRECOMPILED_BUNDLE,
                        BundledJs.class, true, false),
                Arguments.of(Mode.PRODUCTION_PRECOMPILED_BUNDLE,
                        BundledJs.class, false, true),
                Arguments.of(Mode.PRODUCTION_PRECOMPILED_BUNDLE,
                        ImportingAppModuleJs.class, true, true),
                // Imports a module that only the build resolves
                Arguments.of(dev, ImportingAppModuleJs.class, true, true),
                Arguments.of(dev, ModuleInvokersJs.class, true, true),
                Arguments.of(dev, DynamicImportJs.class, true, true),
                // The client passes the execution context to bundled code only
                Arguments.of(dev, ExecutionContextJs.class, true, true),
                // The browser loads a URL on its own
                Arguments.of(dev, UrlImportJs.class, true, false),
                // Marked as needing the bundle
                Arguments.of(dev, BuildConstantJs.class, true, true));
    }

    @ParameterizedTest
    @MethodSource("unbundledDefinitions")
    void definitionMissingFromBundle_rebuiltUnlessItCanRunAsString(Mode mode,
            Class<?> definition, boolean policyOff, boolean expectedNeedsBuild)
            throws IOException {
        setupMode(mode);
        options.withUnbundledJsDefinitionsAllowed(policyOff);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectFrontendFileStub();
        doReturn(Set.of(definition)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);
        ObjectNode stats = getBasicStats();
        ((ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/views/lit-view.ts");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("views/lit-view.ts",
                BundleValidationUtil.calculateHash("Some codes"));
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY);
        stats.putObject(BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY);
        setupFrontendUtilsMock(stats);

        assertEquals(expectedNeedsBuild,
                BundleValidationUtil.needsBuild(options, depScanner, mode));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void eventDataAndFilterMissingFromDevelopmentBundle_sentAsStringsOnlyWhenPolicyOff(
            boolean policyOff) throws IOException {
        Mode mode = Mode.DEVELOPMENT_BUNDLE;
        setupMode(mode);
        options.withUnbundledJsDefinitionsAllowed(policyOff);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectFrontendFileStub();
        doReturn(Set.of()).when(finder).getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of(DetailEvent.class)).when(finder)
                .getSubTypesOf(ComponentEvent.class);
        ObjectNode stats = getBasicStats();
        ((ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/views/lit-view.ts");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("views/lit-view.ts",
                BundleValidationUtil.calculateHash("Some codes"));
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY);
        stats.putObject(BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY);
        setupFrontendUtilsMock(stats);

        Logger logger = spy(Logger.class);
        boolean needsBuild;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BundleValidationUtil.class))
                    .thenReturn(logger);
            needsBuild = BundleValidationUtil.needsBuild(options, depScanner,
                    mode);
        }

        // With the policy mode off, the server sends them as strings instead
        assertEquals(!policyOff, needsBuild);
        verify(logger, times(policyOff ? 1 : 0)).info(contains("as a string"),
                eq(DetailEvent.class.getName()));
    }

    @DomEvent(value = "detail-change", filter = "event.detail.count > 1")
    public static class DetailEvent extends ComponentEvent<Component> {
        public DetailEvent(Component source, boolean fromClient,
                @EventData("event.detail.value + 1") String value) {
            super(source, fromClient);
        }
    }

    static Stream<Arguments> reachedDefinitions() {
        // The bundle carries the function of AlsoBundledJs only, so it is
        // rebuilt only when BundledJs is reached
        return Stream.of(
                Arguments.of(Set.of(AlsoBundledJs.class.getName()), false),
                Arguments.of(Set.of(BundledJs.class.getName(),
                        AlsoBundledJs.class.getName()), true));
    }

    @ParameterizedTest
    @MethodSource("reachedDefinitions")
    void optimizedProductionBundle_rebuildOnlyWhenAReachedDefinitionIsMissing(
            Set<String> reached, boolean expectedNeedsBuild) {
        setupMode(Mode.PRODUCTION_PRECOMPILED_BUNDLE);
        options.useByteCodeScanner(true);
        when(depScanner.getClasses()).thenReturn(reached);
        doReturn(Set.of(BundledJs.class, AlsoBundledJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.GENERATED
                        + FrontendUtils.JS_DEFINITIONS_FILE_NAME,
                "not the hash of what the interfaces declare");
        stats.putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY)
                .add(JsCall.functionId("this.blur()", 0, false));
        setupFrontendUtilsMock(stats);

        assertEquals(expectedNeedsBuild,
                BundleValidationUtil.needsBuild(options, depScanner, mode),
                "only a reached definition whose function the bundle lacks should make it be rebuilt");
    }

    static Stream<Arguments> namesOfTheFocusFunction() {
        // What the stats of a development bundle name the function of
        // BundledJs by: what it was named before a rename, nothing, or no
        // names at all for any function
        return Stream.of(
                Arguments.of(BundledJs.class.getName() + ".oldFocus/0", true),
                Arguments.of(null, true), Arguments.of(null, false));
    }

    @ParameterizedTest
    @MethodSource("namesOfTheFocusFunction")
    void developmentBundleNamesAFunctionDifferently_rebuild(
            String bundledFocusName, boolean statsHaveNames) {
        setupMode(Mode.DEVELOPMENT_BUNDLE);
        doReturn(Set.of(BundledJs.class, AlsoBundledJs.class)).when(finder)
                .getAnnotatedClasses(JsDefinition.class);
        doReturn(Set.of()).when(finder).getSubTypesOf(ComponentEvent.class);

        ObjectNode stats = getBasicStats();
        ArrayNode functionIds = stats
                .putArray(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY);
        String focus = JsCall.functionId("this.focus()", 0, false);
        String blur = JsCall.functionId("this.blur()", 0, false);
        functionIds.add(focus);
        functionIds.add(blur);
        // The same JavaScript, so the identifier is the same and only the
        // name a message gives differs
        if (statsHaveNames) {
            ObjectNode names = stats.putObject(
                    BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY);
            if (bundledFocusName != null) {
                names.put(focus, bundledFocusName);
            }
            names.put(blur, AlsoBundledJs.class.getName() + ".blur/0");
        }
        setupFrontendUtilsMock(stats);

        Logger logger = Mockito.spy(Logger.class);
        boolean needsBuild;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BundleValidationUtil.class))
                    .thenReturn(logger);
            needsBuild = BundleValidationUtil.needsBuild(options, depScanner,
                    mode);
        }

        assertTrue(needsBuild,
                "a bundle that names a function by what was renamed should be rebuilt");
        Mockito.verify(logger).info(Mockito.contains("names differently"),
                Mockito.eq(statsHaveNames ? BundledJs.class.getName()
                        : AlsoBundledJs.class.getName() + ", "
                                + BundledJs.class.getName()));
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noFrontendFileHash_bundleRebuild(Mode mode) throws IOException {
        setupMode(mode);
        String fileContent = "TodoContent";

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "Frontend/generated/jar-resources/TodoTemplate.js")));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ((ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/generated/jar-resources/TodoTemplate.js");

        devBundleUtils
                .when(() -> DevBundleUtils.getDevBundleFolder(any(), any()))
                .thenReturn(temporaryFolder);
        frontendBuildUtils
                .when(() -> FrontendBuildUtils.getJarResourceString(
                        eq("TodoTemplate.js"), any(ClassFinder.class)))
                .thenReturn(fileContent);
        devBundleUtils.when(() -> DevBundleUtils
                .findBundleStatsJson(temporaryFolder, "target"))
                .thenReturn(stats.toString());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild, "Content should not have been validated.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void frontendFileHashMissmatch_bundleRebuild(Mode mode) throws IOException {
        setupMode(mode);
        String fileContent = "TodoContent2";

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "Frontend/generated/jar-resources/TodoTemplate.js")));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ((ArrayNode) (ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/generated/jar-resources/TodoTemplate.js");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("TodoTemplate.js",
                "wrongHash");

        devBundleUtils
                .when(() -> DevBundleUtils.getDevBundleFolder(any(), any()))
                .thenReturn(temporaryFolder);
        frontendBuildUtils
                .when(() -> FrontendBuildUtils.getJarResourceString(
                        eq("TodoTemplate.js"), any(ClassFinder.class)))
                .thenReturn(fileContent);
        devBundleUtils.when(() -> DevBundleUtils
                .findBundleStatsJson(temporaryFolder, "target"))
                .thenReturn(stats.toString());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Jar fronted file content hash should not be a match.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void cssImportWithInline_statsAndImportsMatchAndNoBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File stylesheetFile = new File(temporaryFolder,
                DEFAULT_FRONTEND_DIR + "my-styles.css");
        FileUtils.forceMkdir(stylesheetFile.getParentFile());
        boolean created = stylesheetFile.createNewFile();
        assertTrue(created);
        FileUtils.write(stylesheetFile, "body{color:yellow}",
                StandardCharsets.UTF_8);

        when(depScanner.getModules()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL,
                Collections.singletonList("Frontend/my-styles.css?inline")));

        ObjectNode stats = getBasicStats();
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("Frontend/my-styles.css");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("my-styles.css",
                "0d94fe659d24e1e56872b47fc98d9f09227e19816c62a3db709bad347fbd0cdd");

        setupFrontendUtilsMock(stats);
        jarResources.put("my-styles.css", "body{color:yellow}");

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "CSS 'inline' suffix should be ignored for imports checking");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectFrontendFileChange_bundleRebuild(Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectFrontendFileStub();

        when(depScanner.getModules()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL,
                Collections.singletonList("Frontend/views/lit-view.ts")));

        ObjectNode stats = getBasicStats();
        ((ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/views/lit-view.ts");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("views/lit-view.ts",
                "old_hash");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Project frontend file change should trigger rebuild");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectFrontendFileNotChanged_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectFrontendFileStub();

        when(depScanner.getModules()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL,
                Collections.singletonList("Frontend/views/lit-view.ts")));

        ObjectNode stats = getBasicStats();
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("Frontend/views/lit-view.ts");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("views/lit-view.ts",
                "eaf04adbc43cb363f6b58c45c6e0e8151084941247abac9493beed8d29f08add");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "No bundle rebuild expected when no changes in frontend file");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectFrontendFileDeleted_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        when(depScanner.getModules()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL,
                Collections.singletonList("Frontend/views/lit-view.ts")));

        ObjectNode stats = getBasicStats();
        ((ArrayNode) stats.get(BUNDLE_IMPORTS))
                .add("Frontend/views/lit-view.ts");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("views/lit-view.ts",
                "eaf04adbc43cb363f6b58c45c6e0e8151084941247abac9493beed8d29f08add");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Project frontend file delete should trigger rebuild");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void reusedTheme_noReusedThemes_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        ObjectNode stats = getBasicStats();
        stats.remove(THEME_JSON_CONTENTS);

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Shouldn't rebuild the bundle if no reused themes");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void reusedTheme_newlyAddedTheme_noThemeJson_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        File jarWithTheme = TestUtils.getTestJar("jar-with-no-theme-json.jar");
        options.copyResources(Collections.singleton(jarWithTheme));

        // create custom-theme folder with no theme.json
        File jarResourcesFolder = new File(temporaryFolder, DEFAULT_FRONTEND_DIR
                + "generated/jar-resources/themes/custom-theme");
        boolean created = jarResourcesFolder.mkdirs();
        assertTrue(created);

        setupFrontendUtilsMock(getBasicStats());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Should not trigger a bundle rebuild when the new theme has no theme.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void reusedTheme_noPreviouslyAddedThemes_justAddedNewTheme_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File jarWithTheme = TestUtils
                .getTestJar("jar-with-theme-json-and-assets.jar");
        options.copyResources(Collections.singleton(jarWithTheme));

        setupFrontendUtilsMock(getBasicStats());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should trigger a bundle rebuild when a new reusable theme is added");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void reusedTheme_previouslyAddedThemes_justAddedNewTheme_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File jarWithTheme = TestUtils
                .getTestJar("jar-with-theme-json-and-assets.jar");
        options.copyResources(Collections.singleton(jarWithTheme));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put("other-theme",
                "other-theme-hash");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should trigger a bundle rebuild when a new reusable theme is added");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void reusedTheme_previouslyAddedThemes_assetsUpdate_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        // Jar with 'line-awesome' assets
        File jarWithTheme = TestUtils
                .getTestJar("jar-with-theme-json-and-assets.jar");
        options.copyResources(Collections.singleton(jarWithTheme));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put("reusable-theme",
                """
                        {
                          "importCss": ["@fortawesome/fontawesome-free/css/all.min.css"],
                          "assets": {
                            "@fortawesome/fontawesome-free": {
                              "svgs/brands/**": "fontawesome/svgs/brands",
                              "webfonts/**": "webfonts"
                            }
                          }
                        }
                        """);

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should trigger a bundle rebuild when the assets updated");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void reusedTheme_previouslyAddedThemes_noUpdates_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File jarWithTheme = TestUtils
                .getTestJar("jar-with-theme-json-and-assets.jar");
        options.copyResources(Collections.singleton(jarWithTheme));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put("reusable-theme",
                """
                        {
                          "importCss": ["@fortawesome/fontawesome-free/css/all.min.css"],
                          "assets": {
                            "@fortawesome/fontawesome-free": {
                              "svgs/brands/**": "fontawesome/svgs/brands",
                              "webfonts/**": "webfonts"
                            },
                            "line-awesome": {
                              "dist/line-awesome/css/**": "line-awesome/dist/line-awesome/css",
                              "dist/line-awesome/fonts/**": "line-awesome/dist/line-awesome/fonts"
                            }
                          }
                        }
                        """);

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Should not trigger a bundle rebuild when the themes not changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themeJsonUpdates_statsHasNoThemeJson_projectHasThemeJson_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectThemeJsonStub("{\"lumoImports\": [\"typography\"]}",
                "my-theme");

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        stats.remove(THEME_JSON_CONTENTS);

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should trigger a bundle rebuild when no themeJsonContents, but project has theme.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themeJsonUpdates_containsParentTheme_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectThemeJsonStub("{\"parent\": \"my-parent-theme\"}",
                "my-theme");
        new File(temporaryFolder,
                DEFAULT_FRONTEND_DIR + "themes/my-parent-theme").mkdirs();

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put(bundleLocation,
                "{\"lumoImports\": [\"typography\"]}");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Should not trigger a bundle rebuild when parent theme is used");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themeJsonUpdates_statsHasThemeJson_projectHasNoThemeJson_noBundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);
        new File(temporaryFolder, DEFAULT_FRONTEND_DIR + "themes/my-theme")
                .mkdirs();

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put(bundleLocation,
                "{\"lumoImports\": [\"typography\"]}");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Should not trigger a bundle rebuild when project has no theme.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themeJsonUpdates_statsAndProjectThemeJsonEquals_noBundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectThemeJsonStub("""
                {
                  "boolean-property": true,
                  "numeric-property": 42.42,
                  "string-property": "foo",
                  "array-property": ["one", "two"],
                  "object-property": {
                    "foo": "bar"
                  }
                }
                """, "my-theme");

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put("my-theme", """
                {





                  "boolean-property": true,
                  "numeric-property": 42.42,
                  "string-property": "foo",
                  "array-property": ["one", "two"],
                  "object-property": {
                    "foo": "bar"
                  }
                }
                """);

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Should not trigger a bundle rebuild when project theme.json has the same content as in the bundle");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themeJsonUpdates_bundleMissesSomeEntries_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectThemeJsonStub(
                """
                        {
                          "importCss": ["@fortawesome/fontawesome-free/css/all.css",
                            "@vaadin/vaadin-lumo-styles/utility.css"],
                          "assets": {
                            "line-awesome": {
                              "dist/line-awesome/css/**": "line-awesome/dist/line-awesome/css",
                            }
                          }
                        }
                        """,
                "my-theme");

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put(bundleLocation,
                """
                        {
                          "importCss": ["@vaadin/vaadin-lumo-styles/utility.css"],
                          "assets": {
                            "line-awesome": {
                              "dist/line-awesome/css/**": "line-awesome/dist/line-awesome/css",
                              "dist/line-awesome/fonts/**": "line-awesome/dist/line-awesome/fonts"
                            }
                          }
                        }
                        """);

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should rebuild when project theme.json adds extra entries");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themeJsonUpdates_bundleHaveAllEntriesAndMore_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectThemeJsonStub("""
                {
                  "importCss": ["@vaadin/vaadin-lumo-styles/utility.css"]
                }
                """, "my-theme");

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put(bundleLocation,
                """
                        {
                          "importCss": ["@vaadin/vaadin-lumo-styles/utility.css"],
                          "assets": {
                            "line-awesome": {
                              "dist/line-awesome/css/**": "line-awesome/dist/line-awesome/css",
                              "dist/line-awesome/fonts/**": "line-awesome/dist/line-awesome/fonts"
                            }
                          }
                        }
                        """);

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Shouldn't re-bundle when the dev bundle already have all"
                        + " the entries defined in the project's theme.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void themeJsonUpdates_noProjectThemeHashInStats_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectThemeJsonStub("{\"lumoImports\": [\"typography\"]}",
                "my-theme");

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should trigger a bundle rebuild when project has theme"
                        + ".json but stats doesn't");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void parentThemeInFrontend_parentHasEntriesInJson_bundleMissesSomeEntries_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        createProjectThemeJsonStub("{ \"importCss\": [\"foo\"]}",
                "parent-theme");
        createProjectThemeJsonStub("{\"parent\": \"parent-theme\"}",
                "my-theme");

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put(bundleLocation, "{}");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should rebuild when 'theme.json' from parent theme in "
                        + "frontend folder adds extra entries");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectThemeComponentsCSS_contentsAdded_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForProjectThemeComponentsCSS(
                false, false);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets are present "
                        + " in '" + DEFAULT_FRONTEND_DIR
                        + "<theme>/components' folder");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectThemeComponentsCSS_contentsChanged_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForProjectThemeComponentsCSS(
                true, true);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents have changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectThemeComponentsCSS_contentsNotChanged_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForProjectThemeComponentsCSS(
                false, true);
        assertFalse(needsBuild,
                "Should not rebuild when Shadow DOM Stylesheets contents have not changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectThemeComponentsCSS_removedFromProject_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForProjectThemeComponentsCSS(
                false, true, "deleted-component-stylesheet.css");
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents have been removed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void jarResourceThemeComponentsCSS_contentsAdded_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedThemeComponentsCSS(
                false, false);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets are present "
                        + " in 'frontend/generated/jar-resources/<theme>/components' folder");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void jarResourceThemeComponentsCSS_contentsChanged_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedThemeComponentsCSS(
                true, true);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents have changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void jarResourceThemeComponentsCSS_contentsNotChanged_noBundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedThemeComponentsCSS(
                false, true);
        assertFalse(needsBuild,
                "Should not rebuild when Shadow DOM Stylesheets contents have not changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void jarResourceThemeComponentsCSS_removedFromProject_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedThemeComponentsCSS(
                false, true, "deleted-component-stylesheet.css");
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents have been removed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentThemeComponentsCSS_contentsAdded_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForParentProjectThemeComponentsCSS(
                false, false);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets are present "
                        + " in parent theme folder");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentThemeComponentsCSS_contentsChanged_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForParentProjectThemeComponentsCSS(
                true, true);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents in parent theme have changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentThemeComponentsCSS_contentsNotChanged_noBundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForParentProjectThemeComponentsCSS(
                false, true);
        assertFalse(needsBuild,
                "Should not rebuild when Shadow DOM Stylesheets contents in parent theme have not changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentThemeComponentsCSS_removedFromProject_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForParentProjectThemeComponentsCSS(
                false, true, "deleted-component-stylesheet.css");
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents in parent theme have been removed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentInJarThemeComponentsCSS_contentsAdded_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedParentThemeComponentsCSS(
                false, false);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets are present "
                        + " in parent theme folder");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentInJarThemeComponentsCSS_contentsChanged_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedParentThemeComponentsCSS(
                true, true);
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents in parent theme have changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentInJarThemeComponentsCSS_contentsNotChanged_noBundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedParentThemeComponentsCSS(
                false, true);
        assertFalse(needsBuild,
                "Should not rebuild when Shadow DOM Stylesheets contents in parent theme have not changed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectParentInJarThemeComponentsCSS_removedFromProject_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        boolean needsBuild = checkBundleRebuildForJarPackagedParentThemeComponentsCSS(
                false, true, "deleted-component-stylesheet.css");
        assertTrue(needsBuild,
                "Should rebuild when Shadow DOM Stylesheets contents in parent theme have been removed");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void projectThemeComponentsCSS_noThemeJson_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        // Theme has components/ folder with CSS but no theme.json
        String cssTemplate = "[part=\"input-field\"]{background: %s; }";
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        // Create components CSS file without creating theme.json
        String themeLocation = "themes/my-theme/components/";
        File stylesheetFile = new File(temporaryFolder,
                DEFAULT_FRONTEND_DIR + themeLocation + "vaadin-text-field.css");
        FileUtils.forceMkdir(stylesheetFile.getParentFile());
        FileUtils.write(stylesheetFile, String.format(cssTemplate, "blue"),
                StandardCharsets.UTF_8);

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should rebuild when theme has components CSS but no theme.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void indexTsAdded_rebuildRequired(Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File frontendFolder = newFolder(temporaryFolder,
                FrontendUtils.DEFAULT_FRONTEND_DIR);

        File indexTs = new File(frontendFolder, FrontendUtils.INDEX_TS);
        indexTs.createNewFile();

        FileUtils.write(indexTs, "window.alert('');", StandardCharsets.UTF_8);

        ObjectNode stats = getBasicStats();

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild, "Adding 'index.ts' should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void changeInIndexTs_rebuildRequired(Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(
                "{\"dependencies\": {}, \"vaadin\": { \"hash\": \"aHash\"} }");
        File frontendFolder = newFolder(temporaryFolder,
                FrontendUtils.DEFAULT_FRONTEND_DIR);

        File indexTs = new File(frontendFolder, FrontendUtils.INDEX_TS);
        indexTs.createNewFile();

        FileUtils.write(indexTs, "window.alert('');", StandardCharsets.UTF_8);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(FrontendUtils.INDEX_TS,
                "15931fa8c20e3c060c8ea491831e95cc8463962700a9bfb82c8e3844cf608f04");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "'index.ts' equal content should not require bundling");

        FileUtils.write(indexTs, "window.alert('hello');",
                StandardCharsets.UTF_8);

        needsBuild = BundleValidationUtil.needsBuild(options, depScanner, mode);
        assertTrue(needsBuild,
                "changed content for 'index.ts' should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void indexTsDeleted_rebuildRequired(Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(FrontendUtils.INDEX_TS,
                "15931fa8c20e3c060c8ea491831e95cc8463962700a9bfb82c8e3844cf608f04");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild, "'index.ts' delete should require re-bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void indexHtmlNotChanged_rebuildNotRequired(Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File frontendFolder = newFolder(temporaryFolder,
                FrontendUtils.DEFAULT_FRONTEND_DIR);

        File indexHtml = new File(frontendFolder, FrontendUtils.INDEX_HTML);
        indexHtml.createNewFile();
        String defaultIndexHtml = new String(TaskGenerateIndexHtml.class
                .getResourceAsStream(INDEX_HTML).readAllBytes(),
                StandardCharsets.UTF_8);
        FileUtils.write(indexHtml, defaultIndexHtml, StandardCharsets.UTF_8);

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(INDEX_HTML,
                BundleValidationUtil.calculateHash(defaultIndexHtml));

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Default 'index.html' should not require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void indexHtmlChanged_productionMode_rebuildRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File frontendFolder = newFolder(temporaryFolder,
                FrontendUtils.DEFAULT_FRONTEND_DIR);

        File indexHtml = new File(frontendFolder, FrontendUtils.INDEX_HTML);
        indexHtml.createNewFile();
        String defaultIndexHtml = new String(
                getClass().getResourceAsStream(INDEX_HTML).readAllBytes(),
                StandardCharsets.UTF_8);
        String customIndexHtml = defaultIndexHtml.replace("<body>",
                "<body><div>custom content</div>");
        FileUtils.write(indexHtml, customIndexHtml, StandardCharsets.UTF_8);
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(INDEX_HTML,
                BundleValidationUtil.calculateHash(defaultIndexHtml));

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "In production mode, custom 'index.html' should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void indexHtmlChanged_developmentMode_rebuildNotRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        assumeFalse(mode.isProduction());
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        File frontendFolder = newFolder(temporaryFolder,
                FrontendUtils.DEFAULT_FRONTEND_DIR);

        File indexHtml = new File(frontendFolder, FrontendUtils.INDEX_HTML);
        indexHtml.createNewFile();
        String defaultIndexHtml = new String(
                getClass().getResourceAsStream(INDEX_HTML).readAllBytes(),
                StandardCharsets.UTF_8);
        String customIndexHtml = defaultIndexHtml.replace("<body>",
                "<body><div>custom content</div>");
        FileUtils.write(indexHtml, customIndexHtml, StandardCharsets.UTF_8);
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(INDEX_HTML,
                BundleValidationUtil.calculateHash(defaultIndexHtml));

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "In dev mode, custom 'index.html' should not require bundling");
    }

    static Stream<Arguments> unusedBundleImports() {
        return modes().flatMap(mode -> Stream.of(true, false)
                .flatMap(applicationBundle -> Stream.of(
                        // A project file whose import was removed, while the
                        // file itself is still there unchanged
                        Arguments.of(mode, applicationBundle,
                                "Frontend/probe.ts", applicationBundle),
                        // A module of an add-on jar that is no longer used
                        Arguments.of(mode, applicationBundle,
                                "Frontend/generated/jar-resources/my-addon/my-addon.js",
                                applicationBundle),
                        // Generated web component modules are checked
                        // separately
                        Arguments.of(mode, applicationBundle,
                                "Frontend/generated/flow/web-components/my-component.js",
                                false))));
    }

    @ParameterizedTest
    @MethodSource("unusedBundleImports")
    void bundleHasUnusedImport_onlyApplicationBundleRebuilt(Mode mode,
            boolean applicationBundle, String unusedImport,
            boolean expectedRebuild) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        String probeContent = "console.info('probe.ts loaded');";
        File frontendFolder = options.getFrontendDirectory();
        frontendFolder.mkdirs();
        FileUtils.write(new File(frontendFolder, "probe.ts"), probeContent,
                StandardCharsets.UTF_8);

        ObjectNode stats = getBasicStats();
        ((ArrayNode) stats.get(BUNDLE_IMPORTS)).add(unusedImport);
        ObjectNode frontendHashes = (ObjectNode) stats.get(FRONTEND_HASHES);
        frontendHashes.put("probe.ts",
                BundleValidationUtil.calculateHash(probeContent));
        frontendHashes.put("my-addon/my-addon.js",
                BundleValidationUtil.calculateHash("my-addon"));

        if (applicationBundle) {
            givenApplicationBundle(stats);
        } else {
            setupFrontendUtilsMock(stats);
            if (!mode.isProduction()) {
                // Only the default dev bundle of a jar
                devBundleUtils.when(
                        () -> DevBundleUtils.getDevBundleFolder(any(), any()))
                        .thenReturn(new File(temporaryFolder, "no-dev-bundle"));
                devBundleUtils.when(
                        () -> DevBundleUtils.findBundleStatsJson(any(), any()))
                        .thenReturn(stats.toString());
                bundleUtils.when(
                        () -> BundleValidationUtil.hasJarBundle(any(), any()))
                        .thenReturn(true);
            }
        }

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertEquals(expectedRebuild, needsBuild, applicationBundle
                ? "The application bundle should be rebuilt when it has an import the application no longer uses"
                : "A default bundle has more imports than used on purpose and should be reused");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void applicationBundle_projectFileImportsNpmModule_noNodeModules_noRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        String viewContent = "import { html } from 'lit';";
        File frontendFolder = options.getFrontendDirectory();
        frontendFolder.mkdirs();
        FileUtils.write(new File(frontendFolder, "lit-view.ts"), viewContent,
                StandardCharsets.UTF_8);
        when(depScanner.getModules()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL, Collections.singletonList("./lit-view.ts")));

        // As recorded by a build that had node_modules installed
        ObjectNode stats = getBasicStats();
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("Frontend/lit-view.ts");
        bundleImports.add("lit");
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put("lit-view.ts",
                BundleValidationUtil.calculateHash(viewContent));
        givenApplicationBundle(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "An npm import of a used project file is not unused, though node_modules is not installed");
    }

    private void givenApplicationBundle(ObjectNode stats) throws IOException {
        setupFrontendUtilsMock(stats);
        if (mode.isProduction()) {
            File bundleSourceFolder = newFolder(temporaryFolder, "compiled",
                    "config");
            FileUtils.write(new File(bundleSourceFolder, "stats.json"),
                    stats.toString(), StandardCharsets.UTF_8);
            ProdBundleUtils.compressBundle(temporaryFolder,
                    bundleSourceFolder.getParentFile());
        }
    }

    @ParameterizedTest
    @MethodSource("modes")
    void cssImport_cssInMetaInfResources_notThrow_bundleRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        CssData cssData = new CssData("./addons-styles/my-styles.css", null,
                null, null);

        when(depScanner.getCss()).thenReturn(Collections.singletonMap(
                ChunkInfo.GLOBAL, Collections.singletonList(cssData)));

        ObjectNode stats = getBasicStats();

        setupFrontendUtilsMock(stats);

        // Should not throw an IllegalStateException:
        // "Failed to find the following css files in the...."
        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should re-bundle if CSS is imported from META-INF/resources");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void flowFrontendPackageInPackageJson_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(
                "{\"dependencies\": {\"@vaadin/flow-frontend\": \"./target/flow-frontend\"}, \"vaadin\": { \"hash\": \"aHash\"} }");

        ObjectNode stats = getBasicStats();

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Shouldn't re-bundle when old @vaadin/flow-frontend package is in package.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void localPackageInPackageJson_notChanged_noBundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(
                "{\"dependencies\": {\"my-pkg\": \"file:my-pkg\"}, \"vaadin\": { \"hash\": \"aHash\"} }");

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("my-pkg",
                "file:my-pkg");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Shouldn't re-bundle when referencing local packages in package.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void localPackageInPackageJson_differentReference_bundleRebuild(Mode mode)
            throws IOException {
        setupMode(mode);
        createPackageJsonStub(
                "{\"dependencies\": {\"my-pkg\": \"file:my-pkg\"}, \"vaadin\": { \"hash\": \"aHash\"} }");

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("my-pkg",
                "./another-folder");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should re-bundle when local packages have different values");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void localPackageInPackageJson_parsableVersionInStats_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(
                "{\"dependencies\": {\"my-pkg\": \"file:my-pkg\"}, \"vaadin\": { \"hash\": \"aHash\"} }");

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("my-pkg",
                "1.0.0");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should re-bundle when local package in package.json but parsable version in stats");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void localPackageInStats_parsableVersionInPackageJson_bundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        createPackageJsonStub(
                "{\"dependencies\": {\"my-pkg\": \"1.0.0\"}, \"vaadin\": { \"hash\": \"aHash\"} }");

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES)).put("my-pkg",
                "file:my-pkg");

        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Should re-bundle when local package in stats but parsable version in package.json");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void bundleMissesSomeEntries_devMode_skipBundleBuildSet_noBundleRebuild(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(mode == Mode.DEVELOPMENT_BUNDLE);
        options.skipDevBundleBuild(true);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "1.7.5", "@vaadin/text":"1.0.0"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.7.5");

        setupFrontendUtilsMock(stats);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild, "Rebuild should be skipped");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void forceProductionBundle_bundleRequired(Mode mode) {
        setupMode(mode);
        assumeTrue(mode.isProduction());

        options.withForceProductionBuild(true);

        final boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Production bundle required due to force.production.bundle flag.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noDevFolder_compressedDevBundleExists_noBuildRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        assumeTrue(!mode.isProduction());

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());
        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "@polymer/paper-checkbox/paper-checkbox.js")));

        File bundleSourceFolder = newFolder(temporaryFolder, "compiled");

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("@polymer/paper-checkbox/paper-checkbox.js");

        File configFolder = new File(bundleSourceFolder, "config/");
        configFolder.mkdir();

        File statsFile = new File(configFolder, "stats.json");
        FileUtils.write(statsFile, stats.toString(), StandardCharsets.UTF_8);

        DevBundleUtils.compressBundle(temporaryFolder, bundleSourceFolder);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild, "Jar fronted file content hash should match.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void compressedProdBundleExists_noBuildRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());
        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "@polymer/paper-checkbox/paper-checkbox.js")));

        File bundleSourceFolder = newFolder(temporaryFolder, "compiled");

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("@polymer/paper-checkbox/paper-checkbox.js");

        File configFolder = new File(bundleSourceFolder, "config/");
        configFolder.mkdir();

        File statsFile = new File(configFolder, "stats.json");
        FileUtils.write(statsFile, stats.toString(), StandardCharsets.UTF_8);

        ProdBundleUtils.compressBundle(temporaryFolder, bundleSourceFolder);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild, "Jar fronted file content hash should match.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void noFileBundleOrJar_compressedBundleExists_noBuildRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "@vaadin/router": "^1.7.5"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(Collections.emptyMap());
        when(depScanner.getModules()).thenReturn(Collections
                .singletonMap(ChunkInfo.GLOBAL, Collections.singletonList(
                        "@polymer/paper-checkbox/paper-checkbox.js")));

        File bundleSourceFolder = newFolder(temporaryFolder, "compiled");

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/router", "1.8.6");
        ArrayNode bundleImports = (ArrayNode) stats.get(BUNDLE_IMPORTS);
        bundleImports.add("@polymer/paper-checkbox/paper-checkbox.js");

        File configFolder = new File(bundleSourceFolder, "config/");
        configFolder.mkdir();

        File statsFile = new File(configFolder, "stats.json");
        FileUtils.write(statsFile, stats.toString(), StandardCharsets.UTF_8);

        if (mode.isProduction()) {
            ProdBundleUtils.compressBundle(temporaryFolder, bundleSourceFolder);
            when(finder.getResource(PROD_BUNDLE_JAR_PATH + "config/stats.json"))
                    .thenReturn(null);
        } else {
            DevBundleUtils.compressBundle(temporaryFolder, bundleSourceFolder);
            when(finder.getResource(DEV_BUNDLE_JAR_PATH + "config/stats.json"))
                    .thenReturn(null);
        }

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild, "Jar frontend file content hash should match.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void defaultDevBundleExists_noCompressedDevBundleFile_reactDisabled_buildRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        options.withReact(false);
        assumeTrue(!mode.isProduction());

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, "{\"vaadin\": { \"hash\": \"aHash\"} }",
                StandardCharsets.UTF_8);

        ObjectNode stats = getBasicStats();

        URL url = mock(URL.class);
        when(finder.getResource(DEV_BUNDLE_JAR_PATH + "config/stats.json"))
                .thenReturn(url);
        ioUtils.when(() -> FileIOUtils.urlToString(url))
                .thenReturn(stats.toString());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Dev bundle build is expected when react is disabled and using otherwise default dev bundle.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void defaultProdBundleExists_noCompressedProdBundleFile_noBuildRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "react": "18.2.0",
                    "react-dom": "18.2.0",
                    "react-router": "7.0.0"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        ObjectNode stats = getBasicStats();

        URL url = mock(URL.class);
        when(finder.getResource(PROD_BUNDLE_JAR_PATH + "config/stats.json"))
                .thenReturn(url);
        ioUtils.when(() -> FileIOUtils.urlToString(url))
                .thenReturn(stats.toString());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild, "Jar frontend file content hash should match.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void defaultProdBundleExists_noCompressedProdBundleFileAndWithVersionsJsonExclusions_noBuildRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());
        frontendBuildUtils
                .when(() -> FrontendBuildUtils.isReactModuleAvailable(any()))
                .thenAnswer(q -> true);

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, """
                {
                  "dependencies": {
                    "react": "18.2.0",
                    "react-dom": "18.2.0",
                    "react-router": "7.0.0"
                  },
                  "vaadin": {
                    "hash": "aHash"
                  }
                }
                """, StandardCharsets.UTF_8);

        when(depScanner.getPackages()).thenReturn(
                Collections.singletonMap("@vaadin/button", "2.0.0"));

        File versionsFolder = new File(temporaryFolder, "versions");
        versionsFolder.mkdirs();
        File versions = new File(versionsFolder, "versions.json");
        versions.createNewFile();
        FileUtils.write(versions, """
                {
                  "core": {
                    "vaadin-button": {
                      "jsVersion": "2.0.0",
                      "npmName": "@vaadin/button"
                    }
                  },
                  "react": {
                    "react-components": {
                      "exclusions": ["@vaadin/button"],
                      "jsVersion": "24.4.0",
                      "mode": "react",
                      "npmName": "@vaadin/react-components"
                    }
                  },
                  "platform": "123-SNAPSHOT"
                }
                """, StandardCharsets.UTF_8);

        when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of(versionsFolder.toURI().toURL()));

        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(PACKAGE_JSON_DEPENDENCIES))
                .put("@vaadin/react-components", "24.4.0");

        URL url = mock(URL.class);
        when(finder.getResource(PROD_BUNDLE_JAR_PATH + "config/stats.json"))
                .thenReturn(url);
        ioUtils.when(() -> FileIOUtils.urlToString(url))
                .thenReturn(stats.toString());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild, "Jar frontend file content hash should match.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void defaultProdBundleExists_noCompressedProdBundleFile_reactDisabled_buildRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        options.withReact(false);
        assumeTrue(mode.isProduction());

        File packageJson = new File(temporaryFolder, "package.json");
        packageJson.createNewFile();

        FileUtils.write(packageJson, "{\"vaadin\": { \"hash\": \"aHash\"} }",
                StandardCharsets.UTF_8);

        ObjectNode stats = getBasicStats();

        URL url = mock(URL.class);
        when(finder.getResource(PROD_BUNDLE_JAR_PATH + "config/stats.json"))
                .thenReturn(url);
        ioUtils.when(() -> FileIOUtils.urlToString(url))
                .thenReturn(stats.toString());

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "Prod bundle build is expected when react is disabled and using otherwise default prod bundle.");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void commercialBannerBuild_commercialBannerComponentMissing_rebuildRequired(
            Mode mode) {
        setupMode(mode);
        assumeTrue(mode.isProduction());
        options.withCommercialBanner(true);

        ObjectNode stats = getBasicStats();
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "In commercial banner build mode, missing 'commercial-banner.js' should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void commercialBannerBuild_commercialBannerComponentChanged_rebuildRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());
        options.withCommercialBanner(true);

        String defaultCommercialBannerJS = new String(getClass()
                .getResourceAsStream(FrontendUtils.COMMERCIAL_BANNER_JS)
                .readAllBytes(), StandardCharsets.UTF_8);
        String oldCommercialBannerJS = defaultCommercialBannerJS.replace(
                "vaadin-commercial-banner", "vaadin-commercial-banner-old");
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.GENERATED + FrontendUtils.COMMERCIAL_BANNER_JS,
                BundleValidationUtil.calculateHash(oldCommercialBannerJS));
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "In commercial banner build mode, modified 'commercial-banner.js' should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void commercialBannerBuild_commercialBannerComponentNotChanged_rebuildNotRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());
        options.withCommercialBanner(true);

        String defaultCommercialBannerJS = new String(getClass()
                .getResourceAsStream(FrontendUtils.COMMERCIAL_BANNER_JS)
                .readAllBytes(), StandardCharsets.UTF_8);
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.GENERATED + FrontendUtils.COMMERCIAL_BANNER_JS,
                BundleValidationUtil.calculateHash(defaultCommercialBannerJS));
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "In commercial banner build mode, unmodified 'commercial-banner.js' should not require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void nonCommercialBannerBuild_commercialBannerComponentPresent_rebuildRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(mode.isProduction());
        options.withCommercialBanner(false);

        File frontendGeneratedFolder = newFolder(temporaryFolder,
                FrontendUtils.DEFAULT_FRONTEND_DIR + FrontendUtils.GENERATED);
        File commercialBannerJS = new File(frontendGeneratedFolder,
                FrontendUtils.COMMERCIAL_BANNER_JS);
        commercialBannerJS.createNewFile();
        String defaultCommercialBannerJS = new String(getClass()
                .getResourceAsStream(FrontendUtils.COMMERCIAL_BANNER_JS)
                .readAllBytes(), StandardCharsets.UTF_8);
        FileUtils.write(commercialBannerJS, defaultCommercialBannerJS,
                StandardCharsets.UTF_8);
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.GENERATED + FrontendUtils.COMMERCIAL_BANNER_JS,
                BundleValidationUtil.calculateHash(defaultCommercialBannerJS));
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "In non commercial banner build mode, presence of 'commercial-banner.js' should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void developmentMode_commercialBannerComponentNotPresent_rebuildNotRequired(
            Mode mode) {
        setupMode(mode);
        assumeTrue(!mode.isProduction());
        options.withCommercialBanner(true);

        ObjectNode stats = getBasicStats();
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "In development mode, absence of 'commercial-banner.js' should not require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void developmentMode_commercialBannerComponentPresent_rebuildRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        assumeTrue(!mode.isProduction());
        options.withCommercialBanner(true);

        String defaultCommercialBannerJS = new String(getClass()
                .getResourceAsStream(FrontendUtils.COMMERCIAL_BANNER_JS)
                .readAllBytes(), StandardCharsets.UTF_8);
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.GENERATED + FrontendUtils.COMMERCIAL_BANNER_JS,
                BundleValidationUtil.calculateHash(defaultCommercialBannerJS));
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "In development mode, presence of 'commercial-banner.js' should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void offlinePathAdded_statsWithoutOfflinePath_compilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaWithOfflinePath("offline.html"));

        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        ObjectNode stats = getBasicStats();
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "A custom offline path not recorded in the bundle should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void defaultOfflinePath_statsWithoutOfflinePath_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaWithOfflinePath(""));

        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        ObjectNode stats = getBasicStats();
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "The default offline path matches bundles built before it was recorded");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void offlinePathChanged_compilationRequired(Mode mode) throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaWithOfflinePath("offline.html"));

        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        ObjectNode stats = getBasicStats();
        stats.put(PWA_OFFLINE_PATH, "'other-offline.html'");
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "A changed offline path should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void offlinePathUnchanged_noCompilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaWithOfflinePath("offline.html"));

        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        ObjectNode stats = getBasicStats();
        stats.put(PWA_OFFLINE_PATH, "'offline.html'");
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "An unchanged offline path should not require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void offlineEnabled_statsBuiltWithoutOfflineSupport_compilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaConfiguration("", true));

        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        ObjectNode stats = getBasicStats();
        stats.put(PWA_OFFLINE_PATH, "'.'");
        stats.put(PWA_OFFLINE_ENABLED, false);
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertTrue(needsBuild,
                "A bundle built without a service worker should require bundling once offline is enabled");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void offlineDisabled_offlinePathDiffers_noCompilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaConfiguration("offline.html", false));

        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        ObjectNode stats = getBasicStats();
        stats.put(PWA_OFFLINE_PATH, "'.'");
        stats.put(PWA_OFFLINE_ENABLED, true);
        setupFrontendUtilsMock(stats);

        boolean needsBuild = BundleValidationUtil.needsBuild(options,
                depScanner, mode);
        assertFalse(needsBuild,
                "Without offline support the bundle's service worker is unused, so it cannot be stale");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void customServiceWorkerAdded_compilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaWithOfflinePath(""));
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        writeFrontendFile(FrontendUtils.SERVICE_WORKER_SRC,
                "self.skipWaiting();");
        setupFrontendUtilsMock(getBasicStats());

        assertTrue(BundleValidationUtil.needsBuild(options, depScanner, mode),
                "A custom service worker not in the bundle should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void customServiceWorkerChanged_compilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaWithOfflinePath(""));
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        File serviceWorker = writeFrontendFile(
                FrontendUtils.SERVICE_WORKER_SRC_JS, "self.skipWaiting();");
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.SERVICE_WORKER_SRC_JS,
                BundleValidationUtil.calculateHash("self.skipWaiting();"));
        setupFrontendUtilsMock(stats);

        assertFalse(BundleValidationUtil.needsBuild(options, depScanner, mode),
                "An unchanged custom service worker should not require bundling");

        FileUtils.write(serviceWorker, "self.clients.claim();",
                StandardCharsets.UTF_8);

        assertTrue(BundleValidationUtil.needsBuild(options, depScanner, mode),
                "A changed custom service worker should require bundling");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void customServiceWorkerDeleted_compilationRequired(Mode mode)
            throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaWithOfflinePath(""));
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.SERVICE_WORKER_SRC,
                BundleValidationUtil.calculateHash("self.skipWaiting();"));
        setupFrontendUtilsMock(stats);

        assertTrue(BundleValidationUtil.needsBuild(options, depScanner, mode),
                "Removing the custom service worker should require bundling the default one");
    }

    @ParameterizedTest
    @MethodSource("modes")
    void offlineDisabled_customServiceWorkerChanged_noCompilationRequired(
            Mode mode) throws IOException {
        setupMode(mode);
        when(depScanner.getPwaConfiguration())
                .thenReturn(pwaConfiguration("", false));
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);
        writeFrontendFile(FrontendUtils.SERVICE_WORKER_SRC,
                "self.clients.claim();");
        ObjectNode stats = getBasicStats();
        ((ObjectNode) stats.get(FRONTEND_HASHES)).put(
                FrontendUtils.SERVICE_WORKER_SRC,
                BundleValidationUtil.calculateHash("self.skipWaiting();"));
        setupFrontendUtilsMock(stats);

        assertFalse(BundleValidationUtil.needsBuild(options, depScanner, mode),
                "Without offline support no service worker is built, so its source cannot make the bundle stale");
    }

    private File writeFrontendFile(String name, String content)
            throws IOException {
        File file = new File(options.getFrontendDirectory(), name);
        FileUtils.write(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private static PwaConfiguration pwaWithOfflinePath(String offlinePath) {
        return pwaConfiguration(offlinePath, true);
    }

    private static PwaConfiguration pwaConfiguration(String offlinePath,
            boolean offlineEnabled) {
        return new PwaConfiguration(true, "App", "App", "", "#fff", "#000",
                "icons/icon.png", "manifest.webmanifest", offlinePath,
                "standalone", ".", new String[] {}, offlineEnabled);
    }

    private void createPackageJsonStub(String content) throws IOException {
        File packageJson = new File(temporaryFolder, Constants.PACKAGE_JSON);
        boolean created = packageJson.createNewFile();
        assertTrue(created);
        FileUtils.write(packageJson, content, StandardCharsets.UTF_8);
    }

    private void createProjectThemeJsonStub(String content, String theme)
            throws IOException {
        createThemeJsonStub(content, theme, true);
    }

    private void createThemeJsonStub(String content, String theme,
            boolean projectTheme) throws IOException {
        String themeLocation = projectTheme ? "" : "generated/jar-resources/";
        File themeJson = new File(temporaryFolder, DEFAULT_FRONTEND_DIR
                + themeLocation + "themes/" + theme + "/theme.json");
        FileUtils.forceMkdir(themeJson.getParentFile());
        boolean created = themeJson.createNewFile();
        assertTrue(created);
        FileUtils.write(themeJson, content, StandardCharsets.UTF_8);
    }

    private void createProjectFrontendFileStub() throws IOException {
        File frontendFile = new File(temporaryFolder,
                DEFAULT_FRONTEND_DIR + "views/lit-view.ts");
        FileUtils.forceMkdir(frontendFile.getParentFile());
        boolean created = frontendFile.createNewFile();
        assertTrue(created);
        FileUtils.write(frontendFile, "Some codes", StandardCharsets.UTF_8);
    }

    private void setupFrontendUtilsMock(ObjectNode stats) {
        if (mode.isProduction()) {
            prodBundleUtils
                    .when(() -> ProdBundleUtils.findBundleStatsJson(
                            any(File.class), any(ClassFinder.class)))
                    .thenReturn(stats.toString());
        } else {
            devBundleUtils
                    .when(() -> DevBundleUtils.getDevBundleFolder(any(), any()))
                    .thenReturn(temporaryFolder);
            devBundleUtils
                    .when(() -> DevBundleUtils
                            .findBundleStatsJson(temporaryFolder, "target"))
                    .thenAnswer(q -> stats.toString());
        }
        frontendBuildUtils
                .when(() -> FrontendBuildUtils.getJarResourceString(anyString(),
                        any(ClassFinder.class)))
                .thenAnswer(q -> jarResources.get(q.getArgument(0)));
        frontendBuildUtils
                .when(() -> FrontendBuildUtils.getJarResource(anyString(),
                        any(ClassFinder.class)))
                .thenAnswer(q -> jarResources.containsKey(q.getArgument(0))
                        ? new File(temporaryFolder, q.getArgument(0).toString())
                                .toURI().toURL()
                        : null);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./definition-project.js?raw", defaultExport = "project")
    @JsDefinitionImport(from = "./definition-addon.js", namespace = "addon")
    interface ImportingBundledJs extends JsInvokers {
        @JsExpression("addon.focus(this, project)")
        void focus();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./definition-styles.css?inline", defaultExport = "styles")
    @JsDefinitionImport(from = "./definition-probe", namespace = "probe")
    interface UnhashedImportsJs extends JsInvokers {
        @JsExpression("probe.apply(this, styles)")
        void apply();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./definition-missing.js", namespace = "missing")
    interface MissingModuleJs extends JsInvokers {
        @JsExpression("missing.apply(this)")
        void apply();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./bundled-connector.js")
    // Found as bundled-helper.ts, as the bundler finds it
    @JsDefinitionImport(from = "./bundled-helper", exports = "helper")
    interface BundledConnectorJs extends JsModuleInvokers {
        void initLazy(Element grid);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./views/lit-view.ts", namespace = "view")
    interface ImportingAppModuleJs extends JsInvokers {
        @JsExpression("view.render(this)")
        void render();
    }

    @JsDefinition
    interface BundledJs extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsDefinition
    interface DynamicImportJs extends JsInvokers {
        @JsExpression("import('./views/lit-view.ts').then(view => view.render(this))")
        void render();
    }

    @JsDefinition
    interface SnippetJs extends JsSnippets {
        @JsExpression("console.log($0)")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./views/lit-view.ts")
    interface ModuleInvokersJs extends JsModuleInvokers {
        void render(Element element);
    }

    @JsDefinition
    interface ExecutionContextJs extends JsInvokers {
        @JsExpression("$executionContext.stopApplication()")
        @JsWithExecutionContext
        void stop();
    }

    @JsDefinition
    interface UrlImportJs extends JsInvokers {
        @JsExpression("import('/VAADIN/static/a.js').then(a => a.render(this))")
        void render();
    }

    @JsDefinition
    interface BuildConstantJs extends JsInvokers {
        // The build replaces the constant, which the browser does not know
        @JsExpression(value = "this.hidden = !VITE_ENABLED", requiresBundle = true)
        void hide();
    }

    @JsDefinition
    interface AlsoBundledJs extends JsInvokers {
        @JsExpression("this.blur()")
        void blur();
    }

    @LoadDependenciesOnStartup
    static class AllEagerAppConf implements AppShellConfigurator {

    }

    @JsModule(NPM_PACKAGE_TEMPLATE)
    static class NpmPackageTemplate implements Template {

    }

    @JsModule(PROJECT_TEMPLATE)
    static class ProjectTemplate implements Template {

    }

    @JsModule(JAR_PACKAGED_TEMPLATE)
    static class JarPackagedTemplate implements Template {

    }

    private boolean checkBundleRebuildForProjectThemeComponentsCSS(
            boolean contentChanged, boolean bundled,
            String... otherBundledComponentCss) throws IOException {
        return checkBundleRebuildForThemeComponentsCSS(true, false,
                contentChanged, bundled, otherBundledComponentCss);
    }

    private boolean checkBundleRebuildForJarPackagedThemeComponentsCSS(
            boolean contentChanged, boolean bundled,
            String... otherBundledComponentCss) throws IOException {
        return checkBundleRebuildForThemeComponentsCSS(false, false,
                contentChanged, bundled, otherBundledComponentCss);
    }

    private boolean checkBundleRebuildForParentProjectThemeComponentsCSS(
            boolean contentChanged, boolean bundled,
            String... otherBundledComponentCss) throws IOException {
        return checkBundleRebuildForThemeComponentsCSS(true, true,
                contentChanged, bundled, otherBundledComponentCss);
    }

    private boolean checkBundleRebuildForJarPackagedParentThemeComponentsCSS(
            boolean contentChanged, boolean bundled,
            String... otherBundledComponentCss) throws IOException {
        return checkBundleRebuildForThemeComponentsCSS(false, true,
                contentChanged, bundled, otherBundledComponentCss);
    }

    private boolean checkBundleRebuildForThemeComponentsCSS(
            boolean projectTheme, boolean useParentTheme,
            boolean contentChanged, boolean bundled,
            String... otherBundledComponentCss) throws IOException {
        String cssTemplate = "[part=\"input-field\"]{background: %s; }";
        createPackageJsonStub(BLANK_PACKAGE_JSON_WITH_HASH);

        String themeContents = "{ \"importCss\": [\"foo\"] }";
        String themeWithParentContents = "{\"parent\": \"parent-theme\"}";
        if (useParentTheme) {
            createThemeJsonStub(themeContents, "parent-theme", projectTheme);
            createThemeJsonStub(themeWithParentContents, "my-theme",
                    projectTheme);
        } else {
            createThemeJsonStub(themeContents, "my-theme", projectTheme);
        }

        String themeLocation = (projectTheme ? "" : "generated/jar-resources/")
                + "themes/" + ((useParentTheme) ? "parent-theme" : "my-theme")
                + "/components/";
        File stylesheetFile = new File(temporaryFolder,
                DEFAULT_FRONTEND_DIR + themeLocation + "vaadin-text-field.css");
        FileUtils.forceMkdir(stylesheetFile.getParentFile());
        boolean created = stylesheetFile.createNewFile();
        assertTrue(created);
        FileUtils.write(stylesheetFile, String.format(cssTemplate, "blue"),
                StandardCharsets.UTF_8);

        final ThemeDefinition themeDefinition = mock(ThemeDefinition.class);
        when(themeDefinition.getName()).thenReturn("my-theme");
        when(depScanner.getThemeDefinition()).thenReturn(themeDefinition);

        ObjectNode stats = getBasicStats();
        if (useParentTheme) {
            ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put("parent-theme",
                    themeContents);
            ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put("my-theme",
                    themeWithParentContents);
        } else {
            ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put("my-theme",
                    themeContents);
        }
        ((ObjectNode) stats.get(THEME_JSON_CONTENTS)).put(bundleLocation,
                themeContents);
        if (bundled) {
            ((ObjectNode) stats.get(FRONTEND_HASHES))
                    .put(themeLocation + "vaadin-text-field.css",
                            BundleValidationUtil.calculateHash(String.format(
                                    cssTemplate,
                                    (contentChanged) ? "red" : "blue")));
        }
        for (String path : otherBundledComponentCss) {
            ((ObjectNode) stats.get(FRONTEND_HASHES)).put(themeLocation + path,
                    BundleValidationUtil.calculateHash(
                            "[part=\"input-field\"]{background: green; }"));
        }

        setupFrontendUtilsMock(stats);

        return BundleValidationUtil.needsBuild(options, depScanner, mode);
    }

    private static File newFolder(File parent, String... paths) {
        File folder = new File(parent, String.join(File.separator, paths));
        folder.mkdirs();
        return folder;
    }

}
