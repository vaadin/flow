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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.junit.Assert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.PwaConfiguration;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependencies;
import com.vaadin.tests.util.MockOptions;

import static com.vaadin.flow.server.Constants.PACKAGE_JSON;
import static com.vaadin.flow.server.Constants.TARGET;
import static com.vaadin.flow.server.frontend.NodeUpdater.DEPENDENCIES;
import static com.vaadin.flow.server.frontend.NodeUpdater.DEV_DEPENDENCIES;
import static com.vaadin.flow.server.frontend.NodeUpdater.OVERRIDES;
import static com.vaadin.flow.server.frontend.NodeUpdater.PNPM;
import static com.vaadin.flow.server.frontend.NodeUpdater.VAADIN_DEP_KEY;
import static com.vaadin.flow.server.frontend.VersionsJsonConverter.VAADIN_CORE_NPM_PACKAGE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Isolated
class TaskUpdatePackagesNpmTest {

    private static final String PINNED_DIALOG_VERSION = "2.5.2";
    private static final String USER_SPECIFIED_MIXIN_VERSION = "2.4.1";
    private static final String VAADIN_ELEMENT_MIXIN = "@vaadin/vaadin-element-mixin";
    private static final String VAADIN_DIALOG = "@vaadin/vaadin-dialog";
    private static final String VAADIN_OVERLAY = "@vaadin/vaadin-overlay";

    private static final String REACT_COMPONENTS = "@vaadin/react-components";

    private static final String PINNED_ELEMENT_MIXIN_VERSION = "2.4.2";
    private static final String PINNED_OVERLAY_VERSION = "3.5.1";

    @TempDir
    File temporaryFolder;

    private File npmFolder;

    private ClassFinder finder;

    private final Logger logger = Mockito
            .spy(LoggerFactory.getLogger(NodeUpdater.class));
    private File generatedPath;

    private File versionJsonFile;

    private File packageJson;

    private File versionsFolder;

    @BeforeEach
    void setUp() throws IOException {
        npmFolder = Files.createTempDirectory(temporaryFolder.toPath(), "tmp")
                .toFile();
        generatedPath = new File(npmFolder, "generated");
        generatedPath.mkdir();
        versionsFolder = new File(npmFolder, "versions");
        versionsFolder.mkdirs();
        versionJsonFile = new File(versionsFolder, "versions.json");
        finder = Mockito.mock(ClassFinder.class);
        Mockito.when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of(versionsFolder.toURI().toURL()));

        packageJson = new File(npmFolder, PACKAGE_JSON);
    }

    @Test
    void npmIsInUse_versionsJsonHasPinnedVersions_versionsArePinned()
            throws IOException {
        runTestWithoutPreexistingPackageJson();
    }

    private void runTestWithoutPreexistingPackageJson() throws IOException {
        createBasicVaadinVersionsJson();
        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();
        assertTrue(task.modified, "Updates we're not written");
        verifyVersions(PINNED_DIALOG_VERSION, PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        verifyVersionPinningWithNpmOverrides(true, true, true);
    }

    @Test
    void npmIsInUse_userHasPinnedTheProvidedVersionInPackageJson_userPinnedVersionUsed()
            throws IOException {
        // run the basic test to produce an existing package.json
        runTestWithoutPreexistingPackageJson();

        // user pins a transitive dependency in package.json
        final ObjectNode packageJsonJson = getOrCreatePackageJson();
        ObjectNode dependencies = (ObjectNode) packageJsonJson
                .get(DEPENDENCIES);
        dependencies.put(VAADIN_ELEMENT_MIXIN, USER_SPECIFIED_MIXIN_VERSION);
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJsonJson.toPrettyString(), StandardCharsets.UTF_8);

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();
        assertTrue(task.modified,
                "User's updates in package.json should have been noticed.");

        // versions should be the same, except overridden mixin
        verifyVersions(PINNED_DIALOG_VERSION, USER_SPECIFIED_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
    }

    @Test
    void npmIsInUse_applicationPinsOwnTypescript_versionPreserved()
            throws IOException {
        // An explicit application version is preserved when adding the
        // classic TypeScript alias to Flow's defaults.
        createBasicVaadinVersionsJson();

        final ObjectNode packageJsonJson = getOrCreatePackageJson();
        ObjectNode devDependencies = JacksonUtils.createObjectNode();
        devDependencies.put("typescript", "6.0.3");
        packageJsonJson.set(DEV_DEPENDENCIES, devDependencies);
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJsonJson.toPrettyString(), StandardCharsets.UTF_8);

        generateDefaultPackageJson();
        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();

        final ObjectNode result = getOrCreatePackageJson();
        assertEquals("6.0.3",
                result.get(DEV_DEPENDENCIES).get("typescript").asString(),
                "Application's own typescript version must not be replaced");
        assertNull(result.get(OVERRIDES).get("typescript"));
    }

    @Test
    void npmIsInUse_newProject_bothTypescriptAliasesManaged()
            throws IOException {
        createBasicVaadinVersionsJson();
        generateDefaultPackageJson();
        createTask(createApplicationDependencies()).execute();

        ObjectNode result = getOrCreatePackageJson();
        assertTypescriptAliases(result);
        assertNull(result.get(OVERRIDES).get("typescript"));
        assertFalse(generateDefaultPackageJson().modified);
        TaskUpdatePackages secondRun = createTask(
                createApplicationDependencies());
        secondRun.execute();
        assertFalse(secondRun.modified);
    }

    @Test
    void npmIsInUse_previousManagedTypescript7_migratesToClassicAlias()
            throws IOException {
        createPreviousTypescriptPackageJson("7.0.2");
        generateDefaultPackageJson();
        createTask(createApplicationDependencies()).execute();

        ObjectNode result = getOrCreatePackageJson();
        assertTypescriptAliases(result);
        assertEquals("$typescript",
                result.get(OVERRIDES).get("typescript").asString());
        assertFalse(generateDefaultPackageJson().modified);
        TaskUpdatePackages secondRun = createTask(
                createApplicationDependencies());
        secondRun.execute();
        assertFalse(secondRun.modified);
    }

    @Test
    void npmIsInUse_previousManagedTypescript7_applicationChangePreserved()
            throws IOException {
        createPreviousTypescriptPackageJson("6.0.3");
        generateDefaultPackageJson();
        createTask(createApplicationDependencies()).execute();

        ObjectNode result = getOrCreatePackageJson();
        assertEquals("6.0.3",
                result.get(DEV_DEPENDENCIES).get("typescript").asString());
        assertEquals("npm:@typescript/typescript6@6.0.2",
                result.get(VAADIN_DEP_KEY).get(DEV_DEPENDENCIES)
                        .get("typescript").asString());
        assertEquals("$typescript",
                result.get(OVERRIDES).get("typescript").asString());
        assertFalse(generateDefaultPackageJson().modified);
        TaskUpdatePackages secondRun = createTask(
                createApplicationDependencies());
        secondRun.execute();
        assertFalse(secondRun.modified);
    }

    private void createPreviousTypescriptPackageJson(String applicationVersion)
            throws IOException {
        createBasicVaadinVersionsJson();
        ObjectNode json = getOrCreatePackageJson();
        ObjectNode devDependencies = JacksonUtils.createObjectNode();
        devDependencies.put("typescript", applicationVersion);
        json.set(DEV_DEPENDENCIES, devDependencies);
        ObjectNode managedDevDependencies = JacksonUtils.createObjectNode();
        managedDevDependencies.put("typescript", "7.0.2");
        ObjectNode vaadin = JacksonUtils.createObjectNode();
        vaadin.set(DEV_DEPENDENCIES, managedDevDependencies);
        json.set(VAADIN_DEP_KEY, vaadin);
        ObjectNode overrides = JacksonUtils.createObjectNode();
        overrides.put("typescript", "$typescript");
        json.set(OVERRIDES, overrides);
        FileUtils.writeStringToFile(packageJson, json.toPrettyString(),
                StandardCharsets.UTF_8);
    }

    private void assertTypescriptAliases(ObjectNode json) {
        for (JsonNode section : List.of(json.get(DEV_DEPENDENCIES),
                json.get(VAADIN_DEP_KEY).get(DEV_DEPENDENCIES))) {
            assertEquals("npm:@typescript/typescript6@6.0.2",
                    section.get("typescript").asString());
            assertEquals("npm:typescript@7.1.2",
                    section.get("@typescript/native").asString());
        }
        assertNull(json.get(OVERRIDES).get("@typescript/native"));
    }

    private TaskGeneratePackageJson generateDefaultPackageJson() {
        // These integration cases need the real defaults; other tests in this
        // class use an empty mocked resource lookup to isolate version pinning.
        Mockito.when(finder.getResource(Mockito.anyString()))
                .thenAnswer(invocation -> getClass().getClassLoader()
                        .getResource(invocation.getArgument(0)));
        TaskGeneratePackageJson task = new TaskGeneratePackageJson(
                new MockOptions(finder, npmFolder).withBuildDirectory(TARGET)
                        .withBundleBuild(true).withReact(false));
        task.execute();
        return task;
    }

    @Test
    void npmIsInUse_applicationHasPinnedTheProvidedVersionInAddon_applicationPinnedVersionIsUsed()
            throws IOException {
        // run the basic test to produce an existing package.json
        runTestWithoutPreexistingPackageJson();

        // user adds an application/add-on specific version,
        // in practice excludes the vaadin brought in version
        final Map<String, String> applicationDependencies = createApplicationDependencies();
        applicationDependencies.put(VAADIN_ELEMENT_MIXIN,
                USER_SPECIFIED_MIXIN_VERSION);
        final TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        assertTrue(task.modified,
                "User's added application dependency updates should have been noticed");

        // versions should be the same, except overridden mixin
        verifyVersions(PINNED_DIALOG_VERSION, USER_SPECIFIED_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
    }

    @Test
    void npmIsInUse_pinnedVersionIsBumped_versionsAreUpdated()
            throws IOException {
        // run the basic test to produce an existing package.json
        runTestWithoutPreexistingPackageJson();
        // write new versions json and scanned deps
        final String newVersion = "20.0.0";
        createVaadinVersionsJson(newVersion, newVersion, newVersion);

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        applicationDependencies.put(VAADIN_DIALOG, newVersion);
        final TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(newVersion, newVersion, newVersion);
        verifyVersionPinningWithNpmOverrides(true, true, true);
    }

    @Test
    void npmIsInUse_noVersionsJsonPresent_noFailure() throws IOException {
        Mockito.when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of());
        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        Mockito.when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of(versionsFolder.toURI().toURL()));
        JsonNode dependencies = getOrCreatePackageJson().get(DEPENDENCIES);
        assertEquals(PINNED_DIALOG_VERSION,
                dependencies.get(VAADIN_DIALOG).asString());
    }

    @Test
    void npmIsInUse_versionsJsonAdded_versionsPinned() throws IOException {
        Mockito.when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of());
        createTask(createApplicationDependencies()).execute();

        Mockito.when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of(versionsFolder.toURI().toURL()));
        final String newVersion = "20.0.0";
        createVaadinVersionsJson(newVersion, newVersion, newVersion);

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        applicationDependencies.put(VAADIN_DIALOG, newVersion);
        final TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(newVersion, newVersion, newVersion);
        verifyVersionPinningWithNpmOverrides(true, true, true);
    }

    @Test
    void overridesContainPinnedVersion_pinnedVersionUpdatedToNewerWhileDependencyAdded_versionGetsReference()
            throws IOException {

        ObjectNode packageJson = getOrCreatePackageJson();
        packageJson.set(OVERRIDES, JacksonUtils.createObjectNode());
        ((ObjectNode) packageJson.get(OVERRIDES)).put("@vaadin/aura", "1.0");
        // Assuming Vaadin added the override, set Vaadin overrides accordingly
        JacksonUtils.setNestedKey(packageJson,
                List.of(VAADIN_DEP_KEY, OVERRIDES, "@vaadin/aura"),
                StringNode.valueOf("1.0"),
                (nonObjectNode) -> JacksonUtils.createObjectNode());

        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        JsonNode overrides = getOrCreatePackageJson().get(OVERRIDES);
        assertEquals("1.0", overrides.get("@vaadin/aura").asString());

        Mockito.when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of(versionsFolder.toURI().toURL()));
        String versionJsonString = """
                {
                  "core": {
                    "vaadin-aura": {
                      "jsVersion": "2.0",
                      "npmName": "@vaadin/aura"
                    }
                  }
                }
                """;
        try {
            FileUtils.write(versionJsonFile, versionJsonString,
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        final Map<String, String> applicationDependencies = Collections
                .singletonMap("@vaadin/aura", "2.0");
        final TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        overrides = getOrCreatePackageJson().get(OVERRIDES);

        assertEquals("$@vaadin/aura", overrides.get("@vaadin/aura").asString());
    }

    @Test
    void execute_dependencyPinnedToDifferentMinor_warningLogged()
            throws IOException {
        // The project pins dialog in 'dependencies' to an older minor (25.1.0)
        // than the versions file pins it to (25.3.0), and nothing scanned
        // declares it. The version pinning respects the pin and even enforces
        // it for the transitive uses, so the build should warn about it.
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        writePinnedDependencyPackageJson("25.1.0");

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger, Collections.emptyMap()).execute();

        Mockito.verify(logger, Mockito.atLeastOnce()).warn(Mockito.anyString(),
                Mockito.contains(VAADIN_DIALOG + ": 25.1.0 (in dependencies)"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "25.1.0", "24.3.0", "~25.1.0", "^24.3.0",
            "25.1.0-beta1" })
    void warnOnVersionRangeMismatch_dependencyOutsideExpectedMinor_warningLogged(
            String declaredVersion) throws IOException {
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger).warnOnVersionRangeMismatch(
                dependencyPackageJson(declaredVersion, "25.1.4"));

        Mockito.verify(logger).warn(Mockito.anyString(),
                Mockito.eq("  - " + VAADIN_DIALOG + ": " + declaredVersion
                        + " (in dependencies), expected 25.3.0"));
    }

    @ParameterizedTest
    // Another maintenance release of the same minor is supported, a caret
    // range resolves to the expected minor, and what the other values
    // resolve to is not known: a missing minor resolves to the latest one,
    // and compound ranges can include the expected version
    @ValueSource(strings = { "25.3.9", "25.3.1-beta1", "^25.1.0", ">=24.0.0",
            "25", "~25", "25.1.0 - 25.4.0", "~25.1.0 || ~25.3.0", "latest",
            "file:../dialog", "$" + VAADIN_DIALOG })
    void warnOnVersionRangeMismatch_dependencyNotKnownOutsideExpectedMinor_noWarning(
            String declaredVersion) throws IOException {
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger).warnOnVersionRangeMismatch(
                dependencyPackageJson(declaredVersion, "25.1.4"));

        verifyNoRangeWarning(logger);
    }

    @Test
    void warnOnVersionRangeMismatch_caretRangeOnZeroMajor_warningLogged()
            throws IOException {
        // Before 1.0.0, a caret range stays within its minor
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                "0.3.0");
        ObjectNode packageJson = dependencyPackageJson("25.3.0", "25.3.0");
        ((ObjectNode) packageJson.get(DEPENDENCIES)).put(VAADIN_OVERLAY,
                "^0.2.0");

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger).warnOnVersionRangeMismatch(packageJson);

        Mockito.verify(logger).warn(Mockito.anyString(),
                Mockito.eq("  - " + VAADIN_OVERLAY
                        + ": ^0.2.0 (in dependencies), expected 0.3.0"));
    }

    @Test
    void warnOnVersionRangeMismatch_packageForAnotherMode_warningLogged()
            throws IOException, ClassNotFoundException {
        // The lit dialog is not pinned in React mode, but the overrides still
        // force the declared version on its transitive uses
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        Mockito.doReturn(Object.class).when(finder).loadClass(
                "com.vaadin.flow.component.react.ReactAdapterComponent");

        Logger logger = Mockito.mock(Logger.class);
        createTask(new MockOptions(finder, npmFolder).withBuildDirectory(TARGET)
                .withBundleBuild(true).withReact(true), logger)
                .warnOnVersionRangeMismatch(
                        dependencyPackageJson("25.1.0", "25.1.4"));

        Mockito.verify(logger).warn(Mockito.anyString(),
                Mockito.eq("  - " + VAADIN_DIALOG
                        + ": 25.1.0 (in dependencies), expected 25.3.0"));
    }

    @Test
    void warnOnVersionRangeMismatch_webComponentsExcluded_noWarning()
            throws IOException {
        // With the web components excluded, Vaadin does not use the lit
        // dialog, so the version the project declares is its own choice.
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        ObjectNode packageJson = dependencyPackageJson("24.3.0", "24.3.0");
        ((ObjectNode) packageJson.get(VAADIN_DEP_KEY)).set(DEPENDENCIES,
                JacksonUtils.createObjectNode());

        Logger logger = Mockito.mock(Logger.class);
        createTask(new MockOptions(finder, npmFolder).withBuildDirectory(TARGET)
                .withBundleBuild(true).withReact(false)
                .withNpmExcludeWebComponents(true), logger)
                .warnOnVersionRangeMismatch(packageJson);

        verifyNoRangeWarning(logger);
    }

    @Test
    void warnOnVersionRangeMismatch_severalMismatches_singleWarningInPackageJsonOrder()
            throws IOException {
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        ObjectNode packageJson = dependencyPackageJson("25.1.0", "25.1.4");
        ObjectNode dependencies = JacksonUtils.createObjectNode();
        dependencies.put(VAADIN_OVERLAY, "3.1.0");
        dependencies.setAll((ObjectNode) packageJson.get(DEPENDENCIES));
        packageJson.set(DEPENDENCIES, dependencies);

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger).warnOnVersionRangeMismatch(packageJson);

        Mockito.verify(logger).warn(Mockito.anyString(),
                Mockito.eq("  - " + VAADIN_OVERLAY
                        + ": 3.1.0 (in dependencies), expected "
                        + PINNED_OVERLAY_VERSION + "\n  - " + VAADIN_DIALOG
                        + ": 25.1.0 (in dependencies), expected 25.3.0"));
        Mockito.verify(logger).warn(Mockito.anyString(),
                Mockito.any(Object.class));
    }

    @Test
    void warnOnVersionRangeMismatch_dependencyManagedByVaadin_noWarning()
            throws IOException {
        // The dependency matches the Vaadin-managed version, so it is not a
        // user opt-out: the build updates it itself and no warning should be
        // emitted, even though it is currently from an older minor than the
        // version it is pinned to.
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger).warnOnVersionRangeMismatch(
                dependencyPackageJson("25.1.4", "25.1.4"));

        verifyNoRangeWarning(logger);
    }

    @Test
    void execute_pinnedDependencyUpdatedByScannedVersion_noWarning()
            throws IOException {
        // The scanned version is newer than the pin, so the dependency update
        // overwrites the pin in this very run. Warning about a pin that is no
        // longer there would send the user looking for nothing.
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        writePinnedDependencyPackageJson("25.1.0");

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger,
                Collections.singletonMap(VAADIN_DIALOG, "25.3.0")).execute();

        Mockito.verify(logger, Mockito.never()).warn(Mockito.anyString(),
                Mockito.contains(VAADIN_DIALOG));
        assertEquals("25.3.0", getOrCreatePackageJson().get(DEPENDENCIES)
                .get(VAADIN_DIALOG).asString());
    }

    @Test
    void execute_devDependencyPinnedToDifferentMinor_warningLogged()
            throws IOException {
        // A devDependency the project added itself has no counterpart in the
        // Vaadin-managed section, so the build leaves it in place and the
        // check applies to it the same way as to dependencies.
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        ObjectNode packageJson = dependencyPackageJson("25.3.0", "25.3.0");
        ObjectNode devDependencies = JacksonUtils.createObjectNode();
        devDependencies.put(VAADIN_DIALOG, "25.1.0");
        packageJson.set(DEV_DEPENDENCIES, devDependencies);
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger,
                Collections.singletonMap(VAADIN_DIALOG, "25.3.0")).execute();

        Mockito.verify(logger).warn(Mockito.anyString(),
                Mockito.eq("  - " + VAADIN_DIALOG
                        + ": 25.1.0 (in devDependencies), expected 25.3.0"));
        assertEquals("25.1.0", getOrCreatePackageJson().get(DEV_DEPENDENCIES)
                .get(VAADIN_DIALOG).asString());
    }

    @Test
    void warnOnVersionRangeMismatch_devDependencyManagedByVaadin_noWarning()
            throws IOException {
        // A scanned dev package keeps its vaadin.devDependencies entry, so
        // the value managed by Vaadin must be skipped there too.
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        ObjectNode packageJson = JacksonUtils.createObjectNode();
        ObjectNode devDependencies = JacksonUtils.createObjectNode();
        devDependencies.put(VAADIN_DIALOG, "25.1.0");
        packageJson.set(DEV_DEPENDENCIES, devDependencies);
        ObjectNode vaadin = JacksonUtils.createObjectNode();
        vaadin.set(DEV_DEPENDENCIES, devDependencies.deepCopy());
        packageJson.set(VAADIN_DEP_KEY, vaadin);

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger).warnOnVersionRangeMismatch(packageJson);

        verifyNoRangeWarning(logger);
    }

    @Test
    void warnOnVersionRangeMismatch_overrideFromDifferentMinor_noWarning()
            throws IOException {
        // The overrides are reconciled with the pinned versions by the
        // override management, so a version range difference there is not for
        // this warning to report.
        createVaadinVersionsJson("25.3.0", PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        ObjectNode packageJson = dependencyPackageJson("25.3.0", "25.3.0");
        ObjectNode overrides = JacksonUtils.createObjectNode();
        overrides.put(VAADIN_DIALOG, "25.1.0");
        packageJson.set(OVERRIDES, overrides);

        Logger logger = Mockito.mock(Logger.class);
        createTaskWithLogger(logger).warnOnVersionRangeMismatch(packageJson);

        verifyNoRangeWarning(logger);
    }

    /**
     * Builds a package.json where {@link #VAADIN_DIALOG} is declared in
     * {@code dependencies} at {@code dependencyVersion} while the
     * Vaadin-managed {@code vaadin.dependencies} section references
     * {@code vaadinVersion}.
     */
    private ObjectNode dependencyPackageJson(String dependencyVersion,
            String vaadinVersion) {
        ObjectNode packageJson = JacksonUtils.createObjectNode();
        ObjectNode dependencies = JacksonUtils.createObjectNode();
        dependencies.put(VAADIN_DIALOG, dependencyVersion);
        packageJson.set(DEPENDENCIES, dependencies);

        ObjectNode vaadin = JacksonUtils.createObjectNode();
        ObjectNode vaadinDependencies = JacksonUtils.createObjectNode();
        vaadinDependencies.put(VAADIN_DIALOG, vaadinVersion);
        vaadin.set(DEPENDENCIES, vaadinDependencies);
        packageJson.set(VAADIN_DEP_KEY, vaadin);
        return packageJson;
    }

    /**
     * Writes a package.json where {@link #VAADIN_DIALOG} is pinned in
     * {@code dependencies} to {@code dependencyVersion}, while the
     * Vaadin-managed section still references 25.1.4 (simulating a project
     * upgraded from 25.1 with a user pin).
     */
    private void writePinnedDependencyPackageJson(String dependencyVersion)
            throws IOException {
        ObjectNode packageJson = dependencyPackageJson(dependencyVersion,
                "25.1.4");
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);
    }

    /**
     * Verifies that no warning was logged, while the reading of package.json
     * may log other messages.
     */
    private void verifyNoRangeWarning(Logger logger) {
        Mockito.verify(logger, Mockito.never()).warn(Mockito.anyString(),
                Mockito.any(Object.class));
    }

    private TaskUpdatePackages createTaskWithLogger(Logger logger) {
        return createTaskWithLogger(logger, createApplicationDependencies());
    }

    private TaskUpdatePackages createTaskWithLogger(Logger logger,
            Map<String, String> applicationDependencies) {
        return createTask(applicationDependencies, false, logger);
    }

    @Test
    void pnpmIsInUse_versionsJsonAdded_dependenciesAdded() throws IOException {
        verifyPinnedDependenciesAreAdded(true);
    }

    @Test
    void npmIsInUse_versionsJsonAdded_dependenciesAdded() throws IOException {
        verifyPinnedDependenciesAreAdded(false);
    }

    @Test
    void npmIsInUse_versionJsonHasBadVersion_noFailureNothingAdded()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, "{{{foobar}}");

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(PINNED_DIALOG_VERSION, PINNED_ELEMENT_MIXIN_VERSION,
                null);
        verifyVersionPinningWithNpmOverrides(true, true, false);
    }

    @Test
    void npmIsInUse_versionsJsonHasUrlVersion_exoticVersionsAllowed_urlVersionPinnedAndUpdated()
            throws IOException {
        final String overlayUrl = "https://pkg.pr.new/vaadin/web-components/@vaadin/overlay@275762d";
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, overlayUrl);
        createTask(createApplicationDependencies(), false, true).execute();
        verifyVersions(PINNED_DIALOG_VERSION, PINNED_ELEMENT_MIXIN_VERSION,
                overlayUrl);
        verifyVersionPinningWithNpmOverrides(true, true, true);

        final String newOverlayUrl = "https://pkg.pr.new/vaadin/web-components/@vaadin/overlay@3a1f0c9";
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, newOverlayUrl);
        createTask(createApplicationDependencies(), false, true).execute();
        verifyVersions(PINNED_DIALOG_VERSION, PINNED_ELEMENT_MIXIN_VERSION,
                newOverlayUrl);

        createBasicVaadinVersionsJson();
        createTask(createApplicationDependencies(), false, true).execute();
        verifyVersions(PINNED_DIALOG_VERSION, PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
    }

    @Test
    void npmIsInUse_versionsJsonHasUrlVersion_exoticVersionsNotAllowed_urlVersionIgnored()
            throws IOException {
        final String overlayUrl = "https://pkg.pr.new/vaadin/web-components/@vaadin/overlay@275762d";
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, overlayUrl);
        createTask(createApplicationDependencies()).execute();

        verifyVersions(PINNED_DIALOG_VERSION, PINNED_ELEMENT_MIXIN_VERSION,
                null);
        verifyVersionPinningWithNpmOverrides(true, true, false);
    }

    @Test
    void npmIsInUse_transitiveUrlVersionPinned_exoticVersionsNoLongerAllowed_overrideRemoved()
            throws IOException {
        // A React-mode package is only pinned through overrides in a Lit
        // build, so its override holds the URL itself, not a $ reference
        final String reactComponentsUrl = "https://pkg.pr.new/vaadin/web-components/@vaadin/react-components@275762d";
        FileUtils.write(versionJsonFile, """
                {
                  "core": {
                    "vaadin-dialog": {
                      "jsVersion": "%s",
                      "npmName": "%s"
                    }
                  },
                  "react": {
                    "react-components": {
                      "jsVersion": "%s",
                      "npmName": "@vaadin/react-components",
                      "mode": "react"
                    }
                  }
                }
                """.formatted(PINNED_DIALOG_VERSION, VAADIN_DIALOG,
                reactComponentsUrl), StandardCharsets.UTF_8);

        createTask(createApplicationDependencies(), false, true).execute();
        assertEquals(reactComponentsUrl, getOrCreatePackageJson().get(OVERRIDES)
                .get("@vaadin/react-components").asString());

        createTask(createApplicationDependencies()).execute();
        final JsonNode overrides = getOrCreatePackageJson().get(OVERRIDES);
        assertFalse(overrides.has("@vaadin/react-components"),
                "Override of an exotic version left behind");
        assertEquals("$" + VAADIN_DIALOG,
                overrides.get(VAADIN_DIALOG).asString());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void npmIsInUse_packageJsonHasUserUrlVersion_exoticVersionsNotAllowed_urlVersionReferencedInOverrides(
            boolean urlVersionInVersionsFile) throws IOException {
        final String libUrl = "https://example.com/some-lib-1.0.0.tgz";
        final String lib = urlVersionInVersionsFile ? VAADIN_OVERLAY
                : "some-lib";
        final ObjectNode packageJson = getOrCreatePackageJson();
        ((ObjectNode) packageJson.get(DEPENDENCIES)).put(lib, libUrl);
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION,
                urlVersionInVersionsFile
                        ? "https://pkg.pr.new/vaadin/web-components/@vaadin/overlay@275762d"
                        : PINNED_OVERLAY_VERSION);

        createTask(createApplicationDependencies()).execute();
        createTask(createApplicationDependencies()).execute();

        final ObjectNode result = getOrCreatePackageJson();
        assertEquals(libUrl, result.get(DEPENDENCIES).get(lib).asString());
        assertEquals("$" + lib, result.get(OVERRIDES).get(lib).asString());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void npmIsInUse_npmPackageHasUrlVersion_exoticVersionsNotAllowed_fails(
            boolean dev) throws IOException {
        createBasicVaadinVersionsJson();
        final String dialogUrl = "https://pkg.pr.new/vaadin/web-components/@vaadin/dialog@275762d";
        final TaskUpdatePackages task = dev
                ? createTask(createApplicationDependencies(),
                        Map.of("dev-tool", dialogUrl), false, false)
                : createTask(Map.of(VAADIN_DIALOG, dialogUrl));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class, task::execute);
        assertTrue(exception.getMessage().contains(dialogUrl));
        assertTrue(exception.getMessage()
                .contains(InitParameters.NPM_ALLOW_EXOTIC_VERSIONS));
    }

    @Test
    void npmIsInUse_npmPackageHasUrlVersion_exoticVersionsAllowed_urlVersionAdded()
            throws IOException {
        createBasicVaadinVersionsJson();
        final Map<String, String> dependencies = createApplicationDependencies();
        final String dialogUrl = "https://pkg.pr.new/vaadin/web-components/@vaadin/dialog@275762d";
        dependencies.put(VAADIN_DIALOG, dialogUrl);
        createTask(dependencies, false, true).execute();

        verifyVersions(dialogUrl, PINNED_ELEMENT_MIXIN_VERSION,
                PINNED_OVERLAY_VERSION);
        verifyVersionPinningWithNpmOverrides(true, true, true);
    }

    @Test
    void npmIsInUse_executionAfterDependencyRemoved_overlayIsCleanedOfDependency()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        applicationDependencies.put(VAADIN_ELEMENT_MIXIN,
                PINNED_ELEMENT_MIXIN_VERSION);
        applicationDependencies.put(VAADIN_OVERLAY, PINNED_OVERLAY_VERSION);
        TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersionPinningWithNpmOverrides(true, true, true);

        // Remove the pin for vaadin-element-mixin
        final ObjectNode versions = JacksonUtils.readTree(FileUtils
                .readFileToString(versionJsonFile, StandardCharsets.UTF_8));
        ((ObjectNode) versions.get("core")).remove("vaadin-element-mixin");
        FileUtils.writeStringToFile(versionJsonFile, versions.toString(),
                StandardCharsets.UTF_8);

        // Remove VAADIN_ELEMENT_MIXIN from the application dependencies
        applicationDependencies.remove(VAADIN_ELEMENT_MIXIN);
        task = createTask(applicationDependencies);

        task.execute();

        assertTrue(task.modified, "Updates not picked");

        verifyVersionPinningWithNpmOverrides(true, false, true);
    }

    @Test
    void npmIsInUse_dependencyMovedToDevDependencies_overrideNotRemoved()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        applicationDependencies.put(VAADIN_ELEMENT_MIXIN,
                PINNED_ELEMENT_MIXIN_VERSION);
        applicationDependencies.put(VAADIN_OVERLAY, PINNED_OVERLAY_VERSION);
        TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersionPinningWithNpmOverrides(true, true, true);

        // Remove the pin for vaadin-element-mixin
        final ObjectNode versions = JacksonUtils.readTree(FileUtils
                .readFileToString(versionJsonFile, StandardCharsets.UTF_8));
        ((ObjectNode) versions.get("core")).remove("vaadin-element-mixin");
        FileUtils.writeStringToFile(versionJsonFile, versions.toString(),
                StandardCharsets.UTF_8);

        // Move element-mixin to devDependencies
        ObjectNode packageJson = getOrCreatePackageJson();
        ((ObjectNode) packageJson.get(DEV_DEPENDENCIES))
                .put(VAADIN_ELEMENT_MIXIN, PINNED_ELEMENT_MIXIN_VERSION);
        // Remove VAADIN_ELEMENT_MIXIN override from Vaadin overrides
        JacksonUtils.removeNestedKey(packageJson,
                List.of(VAADIN_DEP_KEY, OVERRIDES, VAADIN_ELEMENT_MIXIN));
        // Save modified package.json
        FileUtils.writeStringToFile(this.packageJson,
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        // Remove VAADIN_ELEMENT_MIXIN from the application dependencies
        applicationDependencies.remove(VAADIN_ELEMENT_MIXIN);
        task = createTask(applicationDependencies);

        task.execute();

        assertTrue(task.modified, "Updates not picked");

        verifyVersionPinningWithNpmOverrides(true, true, true);
    }

    @Test
    void npmIsInUse_emptyVaadinOverrides_obsoleteOverride_overrideRemoved()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        applicationDependencies.put(VAADIN_ELEMENT_MIXIN,
                PINNED_ELEMENT_MIXIN_VERSION);
        applicationDependencies.put(VAADIN_OVERLAY, PINNED_OVERLAY_VERSION);
        TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();

        // Remove the pin for vaadin-element-mixin
        final ObjectNode versions = JacksonUtils.readTree(FileUtils
                .readFileToString(versionJsonFile, StandardCharsets.UTF_8));
        ((ObjectNode) versions.get("core")).remove("vaadin-element-mixin");
        FileUtils.writeStringToFile(versionJsonFile, versions.toString(),
                StandardCharsets.UTF_8);

        // Remove Vaadin overrides from package.json (simulate old style
        // overrides not tracked using Vaadin overrides section introduced in
        // PR #24008)
        ObjectNode packageJson = getOrCreatePackageJson();
        JacksonUtils.removeNestedKey(packageJson,
                List.of(VAADIN_DEP_KEY, OVERRIDES));
        FileUtils.writeStringToFile(this.packageJson,
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        // Remove VAADIN_ELEMENT_MIXIN from the application dependencies
        applicationDependencies.remove(VAADIN_ELEMENT_MIXIN);
        task = createTask(applicationDependencies);

        task.execute();

        assertTrue(task.modified, "Updates not picked");

        verifyVersionPinningWithNpmOverrides(true, false, true);
    }

    @Test
    void npmIsInUse_versionsJsonHasSnapshotVersions_notAddedToPackageJson()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, "20.0-SNAPSHOT");

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(PINNED_DIALOG_VERSION, PINNED_ELEMENT_MIXIN_VERSION,
                null);
        verifyVersionPinningWithNpmOverrides(true, true, false);
    }

    @Test
    void npmIsInUse_packageJsonHasNonNumericVersion_versionNotOverridden()
            throws IOException {
        final ObjectNode packageJson = getOrCreatePackageJson();
        ObjectNode dependencies = (ObjectNode) packageJson.get(DEPENDENCIES);
        dependencies.put(VAADIN_ELEMENT_MIXIN, "file:../foobar");
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        createBasicVaadinVersionsJson();

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();

        assertTrue(task.modified, "Updates not picked");

        verifyVersions(PINNED_DIALOG_VERSION, "file:../foobar",
                PINNED_OVERLAY_VERSION);
        verifyVersionPinningWithNpmOverrides(true, false, true);

        // A package Vaadin pinned is then changed to a link by the user
        final ObjectNode pinnedPackageJson = getOrCreatePackageJson();
        assertEquals(PINNED_OVERLAY_VERSION,
                pinnedPackageJson.get(VAADIN_DEP_KEY).get(DEPENDENCIES)
                        .get(VAADIN_OVERLAY).asString());
        ((ObjectNode) pinnedPackageJson.get(DEPENDENCIES)).put(VAADIN_OVERLAY,
                "file:../overlay");
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                pinnedPackageJson.toPrettyString(), StandardCharsets.UTF_8);

        createTask(createApplicationDependencies()).execute();

        verifyVersions(PINNED_DIALOG_VERSION, "file:../foobar",
                "file:../overlay");
        verifyVersionPinningWithNpmOverrides(true, false, false);
    }

    @Test
    void missingTypeInPackageJson_typeModuleIsAdded() throws IOException {
        ObjectNode packageJson = getOrCreatePackageJson();
        assertFalse(packageJson.has("type"), "No type should be available");

        createBasicVaadinVersionsJson();

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();

        // get latest package.json file
        packageJson = getOrCreatePackageJson();

        assertTrue(packageJson.has("type"), "Type should have been addded.");
        assertEquals("module", packageJson.get("type").asString(),
                "Type should be module");
    }

    @Test
    void faultyTypeInPackageJson_typeModuleIsAdded() throws IOException {
        ObjectNode packageJson = getOrCreatePackageJson();
        packageJson.put("type", "commonjs");

        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        createBasicVaadinVersionsJson();

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();

        // get latest package.json file
        packageJson = getOrCreatePackageJson();

        assertTrue(packageJson.has("type"),
                "Type should not have been removed");
        assertEquals("module", packageJson.get("type").asString(),
                "Type should have been updated to 'module'");
    }

    @Test
    void npmIsInUse_packageJsonVersionIsUpdated_vaadinSectionIsNotChanged()
            throws IOException {
        final ObjectNode packageJson = getOrCreatePackageJson();
        ObjectNode dependencies = (ObjectNode) packageJson.get(DEPENDENCIES);
        dependencies.put(VAADIN_ELEMENT_MIXIN, "1.2.3");
        ObjectNode vaadinSection = JacksonUtils.createObjectNode();
        ObjectNode vaadinDependencies = JacksonUtils.createObjectNode();
        packageJson.set(VAADIN_DEP_KEY, vaadinSection);
        vaadinSection.set(DEPENDENCIES, vaadinDependencies);
        vaadinDependencies.put(VAADIN_ELEMENT_MIXIN,
                PINNED_ELEMENT_MIXIN_VERSION);
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        createBasicVaadinVersionsJson();

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();

        JsonNode newVaadinDeps = getOrCreatePackageJson().get(VAADIN_DEP_KEY)
                .get(DEPENDENCIES);

        assertEquals(PINNED_ELEMENT_MIXIN_VERSION,
                newVaadinDeps.get(VAADIN_ELEMENT_MIXIN).asString());
    }

    // #11025
    @Test
    void npmIsInUse_versionsJsonHasVaadinCoreVersionPinned_vaadinCoreVersionIgnored()
            throws IOException {
        final String expectedElementMixinVersion = "21.0.0-alpha2";
        String versionJsonString =
        //@formatter:off
                "{ \"core\": {"
                        + "\"vaadin-element-mixin\": {\n"
                        + "    \"jsVersion\": \"" + expectedElementMixinVersion + "\",\n"
                        + "    \"npmName\": \"" + VAADIN_ELEMENT_MIXIN + "\"\n"
                        + "},\n"
                        + "\"vaadin-core\": {\n"
                        + "    \"jsVersion\": \"21.0.0.alpha1\",\n"
                        // broken for npm
                        + "    \"npmName\": \"" + VAADIN_CORE_NPM_PACKAGE + "\"\n"
                        + "}\n"
                        + "}}\n";//@formatter:on
        FileUtils.write(versionJsonFile, versionJsonString,
                StandardCharsets.UTF_8);

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(PINNED_DIALOG_VERSION, expectedElementMixinVersion,
                null);
        verifyVersionPinningWithNpmOverrides(true, true, false);
        final ObjectNode packageJson = getOrCreatePackageJson();
        JsonNode dependencies = packageJson.get(DEPENDENCIES);

        assertFalse(dependencies.has(VAADIN_CORE_NPM_PACKAGE),
                VAADIN_CORE_NPM_PACKAGE
                        + " version should not be written to package.json");
        final JsonNode vaadinDependencies = packageJson.get(VAADIN_DEP_KEY)
                .get(DEPENDENCIES);
        assertFalse(vaadinDependencies.has(VAADIN_CORE_NPM_PACKAGE),
                VAADIN_CORE_NPM_PACKAGE
                        + " version should not be written to vaadin dependencies in package.json");
    }

    @Test
    void passUnorderedApplicationDependenciesAndReadUnorderedPackageJson_resultingPackageJsonIsOrdered()
            throws IOException {
        createBasicVaadinVersionsJson();

        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        map.put("foo", "bar");
        // "bar" is lexicographically before the "foo" but in the linked hash
        // map it's set after
        map.put("baz", "foobar");

        ObjectNode packageJson = getOrCreatePackageJson();
        ObjectNode dependencies = (ObjectNode) packageJson.get(DEPENDENCIES);

        packageJson.remove(DEPENDENCIES);

        packageJson.put("name", "a");
        packageJson.put("license", "b");
        packageJson.put("version", "c");
        packageJson.put("type", "module");

        LinkedHashSet<String> mainKeys = new LinkedHashSet<>(
                JacksonUtils.getKeys(packageJson));

        packageJson.set(DEPENDENCIES, dependencies);

        // Json object preserve the order of keys
        dependencies.put("foo-pack", "bar");
        dependencies.put("baz-pack", "foobar");
        FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                packageJson.toPrettyString(), StandardCharsets.UTF_8);

        TaskUpdatePackages task = createTask(map);

        task.execute();

        // now read the package json file
        packageJson = getOrCreatePackageJson();

        List<String> list = JacksonUtils.getKeys(packageJson);
        int indexOfOverrides = list.indexOf(OVERRIDES);
        if (indexOfOverrides == -1) {
            // the "vaadin" key is the last one if no overrides
            assertEquals(list.size() - 1, list.indexOf(VAADIN_DEP_KEY));
        } else {
            // the "vaadin" key is the second to the last one with overrides
            assertEquals(list.size() - 2, list.indexOf(VAADIN_DEP_KEY));
        }

        List<String> keysBeforeDeps = new ArrayList<>();

        for (String key : JacksonUtils.getKeys(packageJson)) {
            if (key.equals(DEV_DEPENDENCIES) || key.equals(DEPENDENCIES)) {
                break;
            }
            if (mainKeys.contains(key)) {
                keysBeforeDeps.add(key);
            }
        }

        // the order of the main keys is the same
        assertArrayEquals(mainKeys.toArray(), keysBeforeDeps.toArray());

        checkOrder(DEPENDENCIES, packageJson.get(DEPENDENCIES));
        checkOrder(DEV_DEPENDENCIES, packageJson.get(DEV_DEPENDENCIES));
        checkOrder(VAADIN_DEP_KEY, packageJson.get(VAADIN_DEP_KEY));
    }

    private void checkOrder(String path, JsonNode object) {
        List<String> keys = JacksonUtils.getKeys(object);
        if (path.isEmpty()) {
            assertTrue(isSorted(keys),
                    "Keys in the package Json are not sorted");
        } else {
            assertTrue(isSorted(keys), "Keys for the object " + path
                    + " in the package Json are not sorted");
        }
        for (String key : keys) {
            JsonNode value = object.get(key);
            if (value instanceof ObjectNode) {
                checkOrder(path + "/" + key, value);
            }
        }
    }

    private boolean isSorted(List<String> array) {
        if (array.size() < 2) {
            return true;
        }
        for (int i = 0; i < array.size() - 1; i++) {
            if (array.get(i).compareTo(array.get(i + 1)) > 0) {
                return false;
            }
        }
        return true;
    }

    // #11888
    @Test
    void npmIsInUse_versionsJsonContainsSameVersions_nothingIsModified()
            throws IOException {
        String versionJsonString =
        //@formatter:off
                          "{ \"core\": {"
                        + "\"vaadin-element-mixin\": {\n"
                        + "    \"jsVersion\": \"" + PINNED_DIALOG_VERSION + "\",\n"
                        + "    \"npmName\": \"" + VAADIN_DIALOG + "\"\n"
                        + "}\n"
                        + "}}\n";
                //@formatter:on
        FileUtils.write(versionJsonFile, versionJsonString,
                StandardCharsets.UTF_8);

        TaskUpdatePackages task = createTask(createApplicationDependencies());
        task.execute();
        assertTrue(task.modified,
                "Creation of package.json should be marked with modified");

        // Rewriting with the same packages should not mark as modified
        task = createTask(createApplicationDependencies());
        task.execute();
        assertFalse(task.modified, "PackageJson modified without changes.");
    }

    @Test
    void nonNumericVersionsNotPinned() throws IOException {
        final JsonNode packageJson = getOrCreatePackageJson();
        createBasicVaadinVersionsJson();
        ObjectNode dependencies = (ObjectNode) packageJson.get(DEPENDENCIES);
        dependencies.put("localdep", "./localdeps/localdep");
        File file = new File(npmFolder, PACKAGE_JSON);
        FileUtils.writeStringToFile(file, packageJson.toPrettyString(),
                StandardCharsets.UTF_8);

        assertFalse(packageJson.has("overrides")
                && packageJson.get("overrides").has("localdep"));

        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();

        final JsonNode newPackageJson = getOrCreatePackageJson();

        assertFalse(newPackageJson.has("overrides")
                && newPackageJson.get("overrides").has("localdep"));
    }

    @Test
    void npmAlias_isPinnedUsingDependencyReference() throws IOException {
        createBasicVaadinVersionsJson();
        Map<String, String> dependencies = createApplicationDependencies();
        String alias = "npm:@typescript/typescript6@6.0.2";
        dependencies.put("compiler", alias);
        createTask(dependencies).execute();

        JsonNode result = getOrCreatePackageJson();
        assertEquals(alias,
                result.get(DEPENDENCIES).get("compiler").asString());
        assertEquals("$compiler",
                result.get(OVERRIDES).get("compiler").asString());
    }

    @Test
    void oldVersionsJson_shouldDowngrade() throws IOException {
        // run the basic test to produce an existing package.json
        runTestWithoutPreexistingPackageJson();
        // write new versions json and scanned deps
        final String oldPinnedVersion = "1.0.0";
        createVaadinVersionsJson(oldPinnedVersion, oldPinnedVersion,
                oldPinnedVersion);

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        final String appDependencyVersion = "1.5.0";
        applicationDependencies.put(VAADIN_DIALOG, appDependencyVersion);
        final TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(appDependencyVersion, oldPinnedVersion,
                oldPinnedVersion);
        verifyVersionPinningWithNpmOverrides(true, true, true);
    }

    @Test
    void oldVersionsJson_shouldDowngrade_verifyPnpmOverrides()
            throws IOException {
        // run the basic test to produce an existing package.json
        runTestWithoutPreexistingPackageJson();
        // write new versions json and scanned deps
        final String oldPinnedVersion = "1.0.0";
        createVaadinVersionsJson(oldPinnedVersion, oldPinnedVersion,
                oldPinnedVersion);

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        final String appDependencyVersion = "1.5.0";
        applicationDependencies.put(VAADIN_DIALOG, appDependencyVersion);
        final TaskUpdatePackages task = createTask(applicationDependencies,
                true);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(appDependencyVersion, oldPinnedVersion,
                oldPinnedVersion);
        verifyVersionPinningWithPnpmOverrides(true, true, true);
    }

    @Test
    void npmOverridesExist_customOverridesCopiedOver_verifyPnpmOverrides()
            throws IOException {
        // run the basic test to produce an existing package.json
        runTestWithoutPreexistingPackageJson();
        // write new versions json and scanned deps
        final String oldPinnedVersion = "1.0.0";
        createVaadinVersionsJson(oldPinnedVersion, oldPinnedVersion,
                oldPinnedVersion);

        String CUSTOM_COMPONENT = "@custom/component";

        try {
            ObjectNode versionJson = getOrCreatePackageJson();
            if (versionJson.has(OVERRIDES)) {
                ((ObjectNode) versionJson.get(OVERRIDES)).set(CUSTOM_COMPONENT,
                        JacksonUtils.createNode("1.2.1"));
            } else {
                ObjectNode npmOverrides = JacksonUtils.createObjectNode();
                npmOverrides.set(CUSTOM_COMPONENT,
                        JacksonUtils.createNode("1.2.1"));
                versionJson.set(OVERRIDES, npmOverrides);
            }
            FileUtils.write(packageJson, versionJson.toPrettyString(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        final Map<String, String> applicationDependencies = createApplicationDependencies();
        final String appDependencyVersion = "1.5.0";
        applicationDependencies.put(VAADIN_DIALOG, appDependencyVersion);
        final TaskUpdatePackages task = createTask(applicationDependencies,
                true);
        task.execute();
        assertTrue(task.modified, "Updates not picked");

        verifyVersions(appDependencyVersion, oldPinnedVersion,
                oldPinnedVersion);
        verifyVersionPinningWithPnpmOverrides(true, true, true);

        Map<String, String> overrides = new PnpmWorkspaceFile(npmFolder)
                .getOverrides();

        assertTrue(overrides.containsKey(CUSTOM_COMPONENT),
                "Custom component override was not present");
        assertEquals("1.2.1", overrides.get(CUSTOM_COMPONENT));
    }

    @Test
    void pnpmOverridesInPackageJson_workspaceFileNotEditable_overridesKept()
            throws IOException {
        runTestWithoutPreexistingPackageJson();
        // Several documents cannot be edited, so the overrides moved out of
        // package.json would have nowhere to go.
        FileUtils.writeStringToFile(
                new File(npmFolder, PnpmWorkspaceFile.WORKSPACE_FILE), """
                        packages:
                          - "packages/*"
                        ---
                        shamefully-hoist: true
                        """, StandardCharsets.UTF_8);
        ObjectNode packageJsonContent = getOrCreatePackageJson();
        ObjectNode pnpm = JacksonUtils.createObjectNode();
        pnpm.set(OVERRIDES, JacksonUtils.createObjectNode()
                .put("@custom/component", "1.2.1"));
        packageJsonContent.set("pnpm", pnpm);
        FileUtils.write(packageJson, packageJsonContent.toPrettyString(),
                StandardCharsets.UTF_8);

        createTask(createApplicationDependencies(), true).execute();

        assertEquals("1.2.1",
                getOrCreatePackageJson().get("pnpm").get(OVERRIDES)
                        .get("@custom/component").asString(),
                "Overrides must stay in package.json when they cannot be "
                        + "written to pnpm-workspace.yaml");
    }

    @Test
    void reactEnabled_scannerDependencies_coreDependenciesNotAdded()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);
        final FrontendDependencies frontendDependenciesScanner = Mockito
                .mock(FrontendDependencies.class);
        Mockito.when(frontendDependenciesScanner.getPackages())
                .thenReturn(createApplicationDependencies());
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(true)
                .withFrontendDependenciesScanner(frontendDependenciesScanner);
        final TaskUpdatePackages task = new TaskUpdatePackages(options) {
        };
        task.execute();
        final ObjectNode newPackageJson = getOrCreatePackageJson();

        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_DIALOG));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_DIALOG));
        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_OVERLAY));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_OVERLAY));
        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(REACT_COMPONENTS));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(REACT_COMPONENTS));
    }

    @Test
    void reactEnabled_scannerDependenciesAndExclusions_excludedDependenciesNotAdded()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION,
                Set.of(VAADIN_DIALOG, VAADIN_OVERLAY));
        final FrontendDependencies frontendDependenciesScanner = Mockito
                .mock(FrontendDependencies.class);
        Mockito.when(frontendDependenciesScanner.getPackages())
                .thenReturn(createApplicationDependencies());
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(true)
                .withFrontendDependenciesScanner(frontendDependenciesScanner);
        final TaskUpdatePackages task = new TaskUpdatePackages(options) {
        };
        task.execute();
        final JsonNode newPackageJson = getOrCreatePackageJson();

        assertFalse(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_DIALOG));
        assertFalse(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_DIALOG));
        assertFalse(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_OVERLAY));
        assertFalse(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_OVERLAY));
        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(REACT_COMPONENTS));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(REACT_COMPONENTS));
    }

    @Test
    void reactEnabled_noScannerDependencies_coreDependenciesNotAdded()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);
        final FrontendDependencies frontendDependenciesScanner = Mockito
                .mock(FrontendDependencies.class);
        Mockito.when(frontendDependenciesScanner.getPackages())
                .thenReturn(new HashMap<>());
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(true)
                .withFrontendDependenciesScanner(frontendDependenciesScanner);
        final TaskUpdatePackages task = new TaskUpdatePackages(options) {
        };
        task.execute();
        final JsonNode newPackageJson = getOrCreatePackageJson();

        assertFalse(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_DIALOG));
        assertFalse(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_DIALOG));
        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_OVERLAY));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_OVERLAY));
        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(REACT_COMPONENTS));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(REACT_COMPONENTS));
    }

    @Test
    void reactDisabled_coreDependenciesAdded() throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);
        final FrontendDependencies frontendDependenciesScanner = Mockito
                .mock(FrontendDependencies.class);
        Mockito.when(frontendDependenciesScanner.getPackages())
                .thenReturn(createApplicationDependencies());
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(false)
                .withFrontendDependenciesScanner(frontendDependenciesScanner);
        final TaskUpdatePackages task = new TaskUpdatePackages(options) {
        };
        task.execute();
        final JsonNode newPackageJson = getOrCreatePackageJson();

        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_DIALOG));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_DIALOG));
        assertTrue(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(VAADIN_OVERLAY));
        assertTrue(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(VAADIN_OVERLAY));
        assertFalse(newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(REACT_COMPONENTS));
        assertFalse(newPackageJson.has("vaadin") && newPackageJson.get("vaadin")
                .get("dependencies").has(REACT_COMPONENTS));

    }

    @Test
    void webComponentsExcluded_reactDisabled_noExclusionsInVersions()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(false)
                .withNpmExcludeWebComponents(true);
        // with scanned application dependencies
        execTaskUpdatePackages(createApplicationDependencies(), options);
        JsonNode pkgJson = getOrCreatePackageJson();

        assertTrue(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));

        // without scanned application dependencies
        execTaskUpdatePackages(new HashMap<>(), options);
        pkgJson = getOrCreatePackageJson();

        assertFalse(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertFalse(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));
    }

    @Test
    void webComponentsExcluded_reactDisabled_exclusionsInVersions_noWebComponentsIncluded()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION,
                Set.of(VAADIN_DIALOG));
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(false)
                .withNpmExcludeWebComponents(true);

        // with scanned application dependencies
        execTaskUpdatePackages(createApplicationDependencies(), options);
        JsonNode pkgJson = getOrCreatePackageJson();

        assertFalse(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertFalse(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));

        // without scanned application dependencies
        execTaskUpdatePackages(new HashMap<>(), options);
        pkgJson = getOrCreatePackageJson();

        assertFalse(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertFalse(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));
    }

    @Test
    void webComponentsExcluded_reactEnabled_noExclusionsInVersions()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(true)
                .withNpmExcludeWebComponents(true);

        // with scanned application dependencies
        execTaskUpdatePackages(createApplicationDependencies(), options);
        JsonNode pkgJson = getOrCreatePackageJson();

        assertTrue(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));

        // without scanned application dependencies
        execTaskUpdatePackages(new HashMap<>(), options);
        pkgJson = getOrCreatePackageJson();

        assertFalse(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertFalse(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));
    }

    @Test
    void webComponentsExcluded_reactEnabled_exclusionsInVersions_noWebComponentsIncluded()
            throws IOException {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION,
                Set.of(VAADIN_DIALOG));
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(false)
                .withBundleBuild(true).withReact(true)
                .withNpmExcludeWebComponents(true);

        // with scanned application dependencies
        execTaskUpdatePackages(createApplicationDependencies(), options);
        JsonNode pkgJson = getOrCreatePackageJson();

        assertFalse(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertFalse(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));

        // without scanned application dependencies
        execTaskUpdatePackages(new HashMap<>(), options);
        pkgJson = getOrCreatePackageJson();

        assertFalse(hasInDependencies(pkgJson, VAADIN_DIALOG));
        assertFalse(hasInVaadinDependencies(pkgJson, VAADIN_DIALOG));
        assertTrue(hasInDependencies(pkgJson, VAADIN_OVERLAY));
        assertTrue(hasInVaadinDependencies(pkgJson, VAADIN_OVERLAY));
        assertFalse(hasInDependencies(pkgJson, REACT_COMPONENTS));
        assertFalse(hasInVaadinDependencies(pkgJson, REACT_COMPONENTS));
    }

    private void execTaskUpdatePackages(
            Map<String, String> scannedApplicationDependencies,
            Options options) {
        final FrontendDependencies frontendDependenciesScanner = Mockito
                .mock(FrontendDependencies.class);
        Mockito.when(frontendDependenciesScanner.getPackages())
                .thenReturn(scannedApplicationDependencies);
        options = options
                .withFrontendDependenciesScanner(frontendDependenciesScanner);
        final TaskUpdatePackages task = new TaskUpdatePackages(options) {
        };
        task.execute();
    }

    private boolean hasInDependencies(JsonNode newPackageJson, String key) {
        return newPackageJson.has("dependencies")
                && newPackageJson.get("dependencies").has(key);
    }

    private boolean hasInVaadinDependencies(JsonNode newPackageJson,
            String key) {
        return newPackageJson.has("vaadin")
                && newPackageJson.get("vaadin").get("dependencies").has(key);
    }

    private void createBasicVaadinVersionsJson() {
        createVaadinVersionsJson(PINNED_DIALOG_VERSION,
                PINNED_ELEMENT_MIXIN_VERSION, PINNED_OVERLAY_VERSION);
    }

    private void createVaadinVersionsJson(String dialogVersion,
            String elementMixinVersion, String overlayVersion) {
        createVaadinVersionsJson(dialogVersion, elementMixinVersion,
                overlayVersion, null);
    }

    private void createVaadinVersionsJson(String dialogVersion,
            String elementMixinVersion, String overlayVersion,
            Set<String> exclusions) {
        String exclusionsString = exclusions != null
                ? ",\"exclusions\": ["
                        + exclusions.stream().map(str -> "\"" + str + "\"")
                                .collect(Collectors.joining(","))
                        + "]\n"
                : "";
        // testing with exact versions json content instead of mocking parsing
        String versionJsonString = //@formatter:off
                "{ \"core\": {"
                        + "\"vaadin-dialog\": {\n"
                        + "   \"component\": true,\n"
                        + "   \"javaVersion\": \"{{version}}\",\n"
                        + "    \"jsVersion\": \"" + dialogVersion + "\",\n"
                        + "    \"npmName\": \"" + VAADIN_DIALOG + "\",\n"
                        + "    \"mode\": \"lit\"\n"
                        + "},\n"
                        + "\"vaadin-element-mixin\": {\n"
                        + "    \"jsVersion\": \"" + elementMixinVersion
                        + "\",\n" + "    \"npmName\": \"" + VAADIN_ELEMENT_MIXIN
                        + "\"\n" + "},\n"
                        + "\"vaadin-overlay\": {\n"
                        + "    \"jsVersion\": \"" + overlayVersion + "\",\n"
                        + "    \"npmName\": \"" + VAADIN_OVERLAY + "\",\n"
                        + "    \"releasenotes\": true\n"
                        + "}},\n"
                        + "\"react\": {\n" +
                        "        \"react-components\": {\n" +
                        "            \"jsVersion\": \"24.4.0-alpha13\",\n" +
                        "            \"npmName\": \"@vaadin/react-components\",\n" +
                        "            \"mode\": \"react\"\n" + exclusionsString +
                        "        }\n" +
                        "    }}\n";//@formatter:on
        try {
            FileUtils.write(versionJsonFile, versionJsonString,
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private Map<String, String> createApplicationDependencies() {
        Map<String, String> applicationScannedDependencies = new HashMap<>();
        applicationScannedDependencies.put(VAADIN_DIALOG,
                PINNED_DIALOG_VERSION);
        return applicationScannedDependencies;
    }

    private TaskUpdatePackages createTask(
            Map<String, String> applicationDependencies) {
        return createTask(applicationDependencies, false);
    }

    private TaskUpdatePackages createTask(
            Map<String, String> applicationDependencies, boolean enablePnpm) {
        return createTask(applicationDependencies, enablePnpm, false);
    }

    private TaskUpdatePackages createTask(
            Map<String, String> applicationDependencies, boolean enablePnpm,
            boolean allowExoticVersions) {
        return createTask(applicationDependencies, Map.of(), enablePnpm,
                allowExoticVersions, null);
    }

    /**
     * Creates the task, logging through the given logger when one is given.
     */
    private TaskUpdatePackages createTask(
            Map<String, String> applicationDependencies, boolean enablePnpm,
            Logger taskLogger) {
        return createTask(applicationDependencies, Map.of(), enablePnpm, false,
                taskLogger);
    }

    private TaskUpdatePackages createTask(
            Map<String, String> applicationDependencies,
            Map<String, String> applicationDevDependencies, boolean enablePnpm,
            boolean allowExoticVersions) {
        return createTask(applicationDependencies, applicationDevDependencies,
                enablePnpm, allowExoticVersions, null);
    }

    private TaskUpdatePackages createTask(
            Map<String, String> applicationDependencies,
            Map<String, String> applicationDevDependencies, boolean enablePnpm,
            boolean allowExoticVersions, Logger taskLogger) {
        final FrontendDependencies frontendDependenciesScanner = Mockito
                .mock(FrontendDependencies.class);
        Mockito.when(frontendDependenciesScanner.getPackages())
                .thenReturn(applicationDependencies);
        Mockito.when(frontendDependenciesScanner.getDevPackages())
                .thenReturn(applicationDevDependencies);
        Options options = new MockOptions(finder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(enablePnpm)
                .withBundleBuild(true).withReact(false)
                .withNpmAllowExoticVersions(allowExoticVersions)
                .withFrontendDependenciesScanner(frontendDependenciesScanner);
        return createTask(options, taskLogger);
    }

    /**
     * Creates the task with the given options, logging through the given logger
     * when one is given.
     */
    private TaskUpdatePackages createTask(Options options, Logger taskLogger) {
        return new TaskUpdatePackages(options) {
            @Override
            Logger log() {
                return taskLogger == null ? super.log() : taskLogger;
            }
        };
    }

    private ObjectNode getOrCreatePackageJson() throws IOException {
        if (packageJson.exists()) {
            return JacksonUtils.readTree(FileUtils.readFileToString(packageJson,
                    StandardCharsets.UTF_8));
        } else {
            final ObjectNode packageJsonJson = JacksonUtils.createObjectNode();
            packageJsonJson.set(DEPENDENCIES, JacksonUtils.createObjectNode());
            FileUtils.writeStringToFile(new File(npmFolder, PACKAGE_JSON),
                    packageJsonJson.toPrettyString(), StandardCharsets.UTF_8);
            return packageJsonJson;
        }
    }

    private void verifyVersions(String expectedDialogVersion,
            String expectedElementMixinVersion, String expectedOverlayVersion)
            throws IOException {
        JsonNode dependencies = getOrCreatePackageJson().get(DEPENDENCIES);
        if (expectedDialogVersion == null) {
            assertNull(dependencies.get(VAADIN_DIALOG),
                    "Dependency added when it should not have been");
        } else {
            assertEquals(expectedDialogVersion,
                    dependencies.get(VAADIN_DIALOG).asString());
        }
        if (expectedElementMixinVersion == null) {
            assertNull(dependencies.get(VAADIN_ELEMENT_MIXIN),
                    "Dependency added when it should not have been");
        } else {
            assertEquals(expectedElementMixinVersion,
                    dependencies.get(VAADIN_ELEMENT_MIXIN).asString());
        }
        if (expectedOverlayVersion == null) {
            assertNull(dependencies.get(VAADIN_OVERLAY),
                    "Dependency added when it should not have been");
        } else {
            assertEquals(expectedOverlayVersion,
                    dependencies.get(VAADIN_OVERLAY).asString());
        }
    }

    private void verifyVersionPinningWithNpmOverrides(boolean hasDialogPinning,
            boolean hasElementMixinPinning, boolean hasOverlayPinning)
            throws IOException {
        JsonNode overrides = getOrCreatePackageJson().get(OVERRIDES);
        assertNotNull(overrides, "Object for 'overrides' should exist");

        if (hasDialogPinning) {
            assertTrue(overrides.has(VAADIN_DIALOG),
                    "Dialog override was not present");
            assertEquals("$" + VAADIN_DIALOG,
                    overrides.get(VAADIN_DIALOG).asString());
        } else {
            assertNull(overrides.get(VAADIN_DIALOG),
                    "vaadin-dialog dependency should not be present");
        }
        if (hasElementMixinPinning) {
            assertTrue(overrides.has(VAADIN_ELEMENT_MIXIN),
                    "Element-Mixin override was not present");
            assertEquals("$" + VAADIN_ELEMENT_MIXIN,
                    overrides.get(VAADIN_ELEMENT_MIXIN).asString());
        } else {
            assertNull(overrides.get(VAADIN_ELEMENT_MIXIN),
                    "vaadin-element-mixin dependency should not be present");
        }
        if (hasOverlayPinning) {
            assertTrue(overrides.has(VAADIN_OVERLAY),
                    "Overlay override was not present");
            assertEquals("$" + VAADIN_OVERLAY,
                    overrides.get(VAADIN_OVERLAY).asString());
        } else {
            assertNull(overrides.get(VAADIN_OVERLAY),
                    "vaadin-overlay dependency should not be present");
        }
    }

    private void verifyVersionPinningWithPnpmOverrides(boolean hasDialogPinning,
            boolean hasElementMixinPinning, boolean hasOverlayPinning)
            throws IOException {
        Map<String, String> overrides = new PnpmWorkspaceFile(npmFolder)
                .getOverrides();

        if (hasDialogPinning) {
            assertTrue(overrides.containsKey(VAADIN_DIALOG),
                    "Dialog override was not present");
            assertEquals("$" + VAADIN_DIALOG, overrides.get(VAADIN_DIALOG));
        } else {
            assertNull(overrides.get(VAADIN_DIALOG),
                    "vaadin-dialog dependency should not be present");
        }
        if (hasElementMixinPinning) {
            assertTrue(overrides.containsKey(VAADIN_ELEMENT_MIXIN),
                    "Element-Mixin override was not present");
            assertEquals("$" + VAADIN_ELEMENT_MIXIN,
                    overrides.get(VAADIN_ELEMENT_MIXIN));
        } else {
            assertNull(overrides.get(VAADIN_ELEMENT_MIXIN),
                    "vaadin-element-mixin dependency should not be present");
        }
        if (hasOverlayPinning) {
            assertTrue(overrides.containsKey(VAADIN_OVERLAY),
                    "Overlay override was not present");
            assertEquals("$" + VAADIN_OVERLAY, overrides.get(VAADIN_OVERLAY));
        } else {
            assertNull(overrides.get(VAADIN_OVERLAY),
                    "vaadin-overlay dependency should not be present");
        }
    }

    private void verifyPinnedDependenciesAreAdded(boolean enablePnpm)
            throws IOException {
        Mockito.when(finder.getResources(Constants.PINNED_NPM_VERSIONS_FOLDER))
                .thenReturn(List.of(versionsFolder.toURI().toURL()));
        final String newVersion = "20.0.0";
        createVaadinVersionsJson(newVersion, newVersion, newVersion);

        final Map<String, String> applicationDependencies = Collections
                .emptyMap();
        final TaskUpdatePackages task = createTask(applicationDependencies,
                enablePnpm);

        verifyVersions(null, null, null);

        task.execute();

        verifyVersions(newVersion, newVersion, newVersion);
    }

    @Test
    void npmIsInUse_pwaOfflineEnabled_workboxOverridesAdded()
            throws IOException {
        createBasicVaadinVersionsJson();
        final TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), false, true);
        task.execute();

        ObjectNode pkgJson = getOrCreatePackageJson();
        assertTrue(pkgJson.has(OVERRIDES), "overrides section should exist");
        JsonNode overrides = pkgJson.get(OVERRIDES);

        // Verify workbox-build nested object override is present
        assertTrue(overrides.has("workbox-build"),
                "workbox-build override should be added when PWA offline is enabled");
        JsonNode workboxBuildOverride = overrides.get("workbox-build");
        assertTrue(workboxBuildOverride.isObject(),
                "workbox-build override should be a nested object");
        assertTrue(workboxBuildOverride.has("glob"),
                "workbox-build override should contain glob");
    }

    @Test
    void npmIsInUse_pwaOfflineDisabled_workboxOverridesNotAdded()
            throws IOException {
        createBasicVaadinVersionsJson();
        final TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), false, false);
        task.execute();

        ObjectNode pkgJson = getOrCreatePackageJson();
        if (pkgJson.has(OVERRIDES)) {
            JsonNode overrides = pkgJson.get(OVERRIDES);
            assertFalse(overrides.has("workbox-build"),
                    "workbox-build override should not be added when PWA offline is disabled");
        }
    }

    @Test
    void npmIsInUse_pwaOfflineEnabled_overridesNotTrackedInVaadinSection()
            throws IOException {
        createBasicVaadinVersionsJson();
        final TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), false, true);
        task.execute();

        ObjectNode pkgJson = getOrCreatePackageJson();
        // The workbox override is added to the main overrides section
        assertTrue(pkgJson.get(OVERRIDES).has("workbox-build"),
                "workbox-build override should be present");

        // The obsolete vaadin.overrides tracking section is not written
        assertTrue(pkgJson.has(VAADIN_DEP_KEY), "vaadin section should exist");
        assertFalse(pkgJson.get(VAADIN_DEP_KEY).has(OVERRIDES),
                "vaadin.overrides should not be written");
    }

    @Test
    void npmIsInUse_staleOverridesAndTrackingSection_healedToPinnedVersionsOnBump()
            throws IOException {
        // Reproduces the upgrade scenario from #24702: a project carried over
        // from an earlier Vaadin version where the "overrides" section and the
        // obsolete "vaadin.overrides" tracking section have drifted out of sync
        // and pin the packages to an older version. On the next run with
        // newer pinned versions, all pins must heal to the new versions and
        // the tracking section must be dropped, without needing clean-frontend.
        final String oldVersion = "1.0.0";
        final String newVersion = "2.0.0";
        createVaadinVersionsJson(newVersion, newVersion, newVersion);
        ObjectNode pkgJson = getOrCreatePackageJson();
        // Dialog is a direct dependency pinned to the old version; overlay is a
        // transitive pinned package pinned to the old version directly.
        ((ObjectNode) pkgJson.get(DEPENDENCIES)).put(VAADIN_DIALOG, oldVersion);
        ObjectNode overrides = JacksonUtils.createObjectNode();
        overrides.put(VAADIN_DIALOG, "$" + VAADIN_DIALOG);
        overrides.put(VAADIN_OVERLAY, oldVersion);
        pkgJson.set(OVERRIDES, overrides);
        // Drifted tracking section: differs from the live overrides so the old
        // diff logic would treat the live values as user opt-outs and freeze
        // them at the old version.
        JacksonUtils.setNestedKey(pkgJson,
                List.of(VAADIN_DEP_KEY, OVERRIDES, VAADIN_OVERLAY),
                StringNode.valueOf(newVersion),
                (nonObjectNode) -> JacksonUtils.createObjectNode());
        FileUtils.writeStringToFile(packageJson, pkgJson.toPrettyString(),
                StandardCharsets.UTF_8);
        final Map<String, String> applicationDependencies = createApplicationDependencies();
        applicationDependencies.put(VAADIN_DIALOG, newVersion);
        final TaskUpdatePackages task = createTask(applicationDependencies);
        task.execute();
        pkgJson = getOrCreatePackageJson();
        JsonNode healed = pkgJson.get(OVERRIDES);
        // The direct dependency was bumped to the new version and stays pinned
        // by reference.
        assertEquals(newVersion,
                pkgJson.get(DEPENDENCIES).get(VAADIN_DIALOG).asString());
        assertEquals("$" + VAADIN_DIALOG, healed.get(VAADIN_DIALOG).asString());
        // The overlay pin was frozen at the old version by the drifted
        // tracking section; it now heals to the bumped pinned version. The
        // old diff logic would have left it stuck at oldVersion.
        assertEquals(newVersion,
                pkgJson.get(DEPENDENCIES).get(VAADIN_OVERLAY).asString());
        assertEquals("$" + VAADIN_OVERLAY,
                healed.get(VAADIN_OVERLAY).asString());
        // The obsolete tracking section is removed.
        assertFalse(pkgJson.get(VAADIN_DEP_KEY).has(OVERRIDES),
                "vaadin.overrides tracking section should be removed on upgrade");
    }

    @Test
    void npmIsInUse_pwaOfflineDisabledAfterEnabled_workboxOverridesRemoved()
            throws IOException {
        createBasicVaadinVersionsJson();

        // First run with PWA offline enabled
        TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), false, true);
        task.execute();

        // Verify workbox override was added
        ObjectNode pkgJson = getOrCreatePackageJson();
        assertTrue(pkgJson.has(OVERRIDES));
        assertTrue(pkgJson.get(OVERRIDES).has("workbox-build"),
                "workbox-build override should be present after first run");
        JsonNode workboxOverride = pkgJson.get(OVERRIDES).get("workbox-build");
        assertTrue(workboxOverride.isObject(),
                "workbox-build should be a nested object");

        // Verify nested structure exists
        assertTrue(workboxOverride.size() > 0,
                "workbox-build nested object should have at least one child");

        // Second run with PWA offline disabled
        task = createTaskWithPwa(createApplicationDependencies(), false, false);
        task.execute();

        // Verify workbox override was removed
        pkgJson = getOrCreatePackageJson();
        if (pkgJson.has(OVERRIDES)) {
            assertFalse(pkgJson.get(OVERRIDES).has("workbox-build"),
                    "workbox-build override should be removed when PWA offline is disabled");
            // Verify the entire nested object structure is gone, not just the
            // key
            ObjectNode overridesSection = (ObjectNode) pkgJson.get(OVERRIDES);
            for (String key : JacksonUtils.getKeys(overridesSection)) {
                assertNotEquals("workbox-build", key,
                        "No workbox-build key should remain in any form");
            }
        }

        // Verify vaadin.overrides was cleaned up properly
        if (pkgJson.has(VAADIN_DEP_KEY)
                && pkgJson.get(VAADIN_DEP_KEY).has(OVERRIDES)) {
            assertFalse(
                    pkgJson.get(VAADIN_DEP_KEY).get(OVERRIDES)
                            .has("workbox-build"),
                    "workbox-build should be removed from vaadin.overrides");
            // Verify empty vaadin.overrides section is removed
            JsonNode vaadinOverrides = pkgJson.get(VAADIN_DEP_KEY)
                    .get(OVERRIDES);
            if (vaadinOverrides != null && vaadinOverrides.size() == 0) {
                assertFalse(pkgJson.get(VAADIN_DEP_KEY).has(OVERRIDES),
                        "Empty vaadin.overrides should be removed");
            }
        }

        // Add user override and re-enable PWA to verify proper coexistence
        pkgJson = getOrCreatePackageJson();
        if (!pkgJson.has(OVERRIDES)) {
            pkgJson.set(OVERRIDES, JacksonUtils.createObjectNode());
        }
        ((ObjectNode) pkgJson.get(OVERRIDES)).put("user-dep", "1.0.0");
        FileUtils.writeStringToFile(packageJson, pkgJson.toPrettyString(),
                StandardCharsets.UTF_8);

        // Third run with PWA re-enabled
        task = createTaskWithPwa(createApplicationDependencies(), false, true);
        task.execute();

        // Verify both user override and workbox override coexist
        pkgJson = getOrCreatePackageJson();
        assertTrue(pkgJson.get(OVERRIDES).has("user-dep"),
                "User override should be preserved");
        assertEquals("1.0.0",
                pkgJson.get(OVERRIDES).get("user-dep").asString());
        assertTrue(pkgJson.get(OVERRIDES).has("workbox-build"),
                "workbox-build override should be re-added");
    }

    @Test
    void npmIsInUse_nestedObjectOverrides_handledCorrectlyInVersionPinning()
            throws IOException {
        createBasicVaadinVersionsJson();

        // Create package.json with a nested object override (not a string)
        ObjectNode pkgJson = getOrCreatePackageJson();
        ObjectNode overrides = JacksonUtils.createObjectNode();
        ObjectNode nestedOverride = JacksonUtils.createObjectNode();
        nestedOverride.put("some-dep", "1.0.0");
        overrides.set("parent-pkg", nestedOverride);
        pkgJson.set(OVERRIDES, overrides);
        FileUtils.writeStringToFile(packageJson, pkgJson.toPrettyString(),
                StandardCharsets.UTF_8);

        // Run the task - should not fail with nested object overrides
        final TaskUpdatePackages task = createTask(
                createApplicationDependencies());
        task.execute();

        // Verify the nested override is preserved (not treated as string)
        pkgJson = getOrCreatePackageJson();
        assertTrue(pkgJson.has(OVERRIDES));
        JsonNode parentPkgOverride = pkgJson.get(OVERRIDES).get("parent-pkg");
        if (parentPkgOverride != null) {
            assertTrue(parentPkgOverride.isObject(),
                    "nested object override should be preserved");
        }
    }

    @Test
    void npmIsInUse_emptyVaadinOverrides_removedFromPackageJson()
            throws IOException {
        // Setup: Create package.json with vaadin.overrides that will be removed
        FileUtils.write(versionJsonFile, "{}", StandardCharsets.UTF_8);

        // First run to create a valid package.json with empty dependencies
        TaskUpdatePackages task = createTask(Map.of());
        task.execute();

        // Now add a Vaadin-managed override (both in vaadin.overrides and main
        // overrides). This simulates an override that was added by Vaadin but
        // is no longer needed.
        ObjectNode pkgJson = getOrCreatePackageJson();
        pkgJson.set(VAADIN_DEP_KEY,
                JacksonUtils.createObjectNode().set(OVERRIDES, JacksonUtils
                        .createObjectNode().put("some-old-override", "value")));

        // Also add to main overrides section (this makes it a "Vaadin-managed"
        // override)
        pkgJson.set(OVERRIDES, JacksonUtils.createObjectNode()
                .put("some-old-override", "value"));

        FileUtils.writeStringToFile(packageJson, pkgJson.toPrettyString(),
                StandardCharsets.UTF_8);

        // Execute task again
        task.execute();

        // Verify vaadin.overrides is removed when empty
        ObjectNode resultJson = getOrCreatePackageJson();
        ObjectNode resultVaadin = (ObjectNode) resultJson.get(VAADIN_DEP_KEY);
        assertFalse(resultVaadin.has(OVERRIDES),
                "Empty vaadin.overrides should be removed from package.json");
    }

    @Test
    void pnpmIsInUse_pwaOfflineEnabled_workboxOverridesFlattened()
            throws IOException {
        createBasicVaadinVersionsJson();
        final TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), true, true);
        task.execute();

        ObjectNode pkgJson = getOrCreatePackageJson();

        // Verify npm-style overrides are NOT at root level
        assertFalse(pkgJson.has(OVERRIDES),
                "npm overrides should not exist at root when pnpm is enabled");

        // Verify the pnpm field is not left in package.json
        assertFalse(pkgJson.has(PNPM),
                "pnpm field should not be written to package.json");

        // Verify overrides are flattened into pnpm-workspace.yaml
        Map<String, String> overrides = new PnpmWorkspaceFile(npmFolder)
                .getOverrides();

        // Verify workbox-build nested overrides are flattened with > separator
        assertTrue(overrides.containsKey("workbox-build>glob"),
                "Flattened workbox-build>glob should be present");

        // Verify nested object form does NOT exist
        assertFalse(overrides.containsKey("workbox-build"),
                "Nested object workbox-build should not exist in pnpm overrides");
    }

    @Test
    void pnpmIsInUse_pwaOfflineDisabledAfterEnabled_flattenedOverridesRemoved()
            throws IOException {
        createBasicVaadinVersionsJson();

        // First run with PWA offline enabled (creates flattened overrides)
        TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), true, true);
        task.execute();

        // Verify flattened overrides were added
        ObjectNode pkgJson = getOrCreatePackageJson();
        Map<String, String> overrides = new PnpmWorkspaceFile(npmFolder)
                .getOverrides();
        assertTrue(overrides.containsKey("workbox-build>glob"),
                "Flattened override should be present after first run");

        // Second run with PWA offline disabled
        task = createTaskWithPwa(createApplicationDependencies(), true, false);
        task.execute();

        // Verify all flattened workbox overrides were removed
        pkgJson = getOrCreatePackageJson();
        overrides = new PnpmWorkspaceFile(npmFolder).getOverrides();
        assertFalse(overrides.containsKey("workbox-build>glob"),
                "Flattened workbox-build>glob should be removed");

        // Also verify vaadin.overrides was cleaned up
        if (pkgJson.has(VAADIN_DEP_KEY)
                && pkgJson.get(VAADIN_DEP_KEY).has(OVERRIDES)) {
            assertFalse(
                    pkgJson.get(VAADIN_DEP_KEY).get(OVERRIDES)
                            .has("workbox-build"),
                    "workbox-build should be removed from vaadin.overrides");
        }
    }

    /**
     * This tests that other systems generate the same hash as we get for a
     * Windows machine. There was an issue in the jackson indenter that used
     * different line separators on windows (\r\n) and linux (\n).
     */
    @Test
    void windowsHashedPackageJson_otherSystemsGetSameHash() {
        var json = """
                {
                  "name": "no-name",
                  "license": "UNLICENSED",
                  "type": "module",
                  "dependencies": {
                    "@vaadin/common-frontend": "0.0.23",
                    "@vaadin/react-components": "25.1.2",
                    "@vaadin/vaadin-development-mode-detector": "2.0.7",
                    "adaptivecards": "1.2.6",
                    "brace": "0.11.1",
                    "date-fns": "4.1.0",
                    "lit": "3.3.2",
                    "react": "19.2.4",
                    "react-dom": "19.2.4",
                    "react-router": "7.13.1"
                  },
                  "devDependencies": {
                    "@babel/plugin-proposal-object-rest-spread": "7.20.7",
                    "@types/node": "25.5.0",
                    "@types/react": "19.2.14",
                    "@types/react-dom": "19.2.3",
                    "typescript": "5.9.3",
                    "vite": "7.3.2",
                    "vite-plugin-checker": "0.12.0"
                  },
                  "vaadin": {
                    "dependencies": {
                        "@vaadin/common-frontend": "0.0.23",
                        "@vaadin/react-components": "25.1.2",
                        "@vaadin/vaadin-development-mode-detector": "2.0.7",
                        "adaptivecards": "1.2.6",
                        "brace": "0.11.1",
                        "date-fns": "4.1.0",
                        "lit": "3.3.2",
                        "react": "19.2.4",
                        "react-dom": "19.2.4",
                        "react-router": "7.13.1"
                    },
                    "devDependencies": {
                        "@babel/plugin-proposal-object-rest-spread": "7.20.7",
                        "@types/node": "25.5.0",
                        "@types/react": "19.2.14",
                        "@types/react-dom": "19.2.3",
                        "typescript": "5.9.3",
                        "vite": "7.3.2",
                        "vite-plugin-checker": "0.12.0"
                    },
                    "hash": "3e24abefab9213fc1c8c312e7bb14eb645dfefda1f0ce799eef30bc00d2eb9c4"
                  }
                }
                """;

        var packageJson = JacksonUtils.readTree(json);
        var hash = TaskUpdatePackages.generatePackageJsonHash(packageJson,
                Map.of());
        Assert.assertEquals(packageJson.get("vaadin").get("hash").asString(),
                hash);
    }

    @Test
    void generatePackageJsonHash_pnpmOverrides_includedInHash()
            throws IOException {
        // Create package.json and pnpm overrides (stored in
        // pnpm-workspace.yaml, passed in separately from package.json)
        ObjectNode pkgJson = getOrCreatePackageJson();

        String hashWithPnpmOverrides = TaskUpdatePackages
                .generatePackageJsonHash(pkgJson,
                        Map.of("some-package", "1.0.0"));

        // Modify pnpm overrides and verify hash changes
        String hashWithModifiedOverrides = TaskUpdatePackages
                .generatePackageJsonHash(pkgJson,
                        Map.of("some-package", "2.0.0"));

        assertNotEquals(hashWithPnpmOverrides, hashWithModifiedOverrides,
                "Hash should change when pnpm overrides are modified");
    }

    @Test
    void generatePackageJsonHash_pnpmOverridesAdded_hashChanges()
            throws IOException {
        // Create package.json without pnpm overrides
        ObjectNode pkgJson = getOrCreatePackageJson();
        String hashWithoutPnpmOverrides = TaskUpdatePackages
                .generatePackageJsonHash(pkgJson, Map.of());

        // Add pnpm overrides (stored in pnpm-workspace.yaml)
        String hashWithPnpmOverrides = TaskUpdatePackages
                .generatePackageJsonHash(pkgJson,
                        Map.of("workbox-build>glob", "13.0.5"));

        assertNotEquals(hashWithoutPnpmOverrides, hashWithPnpmOverrides,
                "Hash should change when pnpm overrides are added");
    }

    @Test
    void pnpmIsInUse_pwaOfflineEnabled_hashIncludesWorkboxOverrides()
            throws IOException {
        createBasicVaadinVersionsJson();

        // First run without PWA - record the hash
        TaskUpdatePackages taskNoPwa = createTaskWithPwa(
                createApplicationDependencies(), true, false);
        taskNoPwa.execute();

        ObjectNode pkgJsonNoPwa = getOrCreatePackageJson();
        String hashWithoutWorkboxOverrides = pkgJsonNoPwa.get(VAADIN_DEP_KEY)
                .get("hash").asString();

        // Reset package.json
        FileUtils.writeStringToFile(packageJson, "{\"dependencies\": {}}",
                StandardCharsets.UTF_8);

        // Second run with PWA offline enabled - should have different hash
        TaskUpdatePackages taskWithPwa = createTaskWithPwa(
                createApplicationDependencies(), true, true);
        taskWithPwa.execute();

        ObjectNode pkgJsonWithPwa = getOrCreatePackageJson();
        String hashWithWorkboxOverrides = pkgJsonWithPwa.get(VAADIN_DEP_KEY)
                .get("hash").asString();

        assertNotEquals(hashWithoutWorkboxOverrides, hashWithWorkboxOverrides,
                "Hash should be different when workbox overrides are added");

        // Verify flattened overrides exist in pnpm-workspace.yaml
        Map<String, String> overrides = new PnpmWorkspaceFile(npmFolder)
                .getOverrides();
        assertTrue(overrides.containsKey("workbox-build>glob"),
                "Flattened workbox override should be present");
    }

    @Test
    void pwaOfflineEnabled_npmToPnpmTransition_workboxOverridesFlattened()
            throws IOException {
        // Create initial package.json in npm mode
        createBasicVaadinVersionsJson();
        TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), false, true);
        task.execute();

        // Add user nested override (npm format)
        ObjectNode pkgJson = getOrCreatePackageJson();
        ((ObjectNode) pkgJson.get(OVERRIDES)).set("user-nested", JacksonUtils
                .createObjectNode().put(".", "1.0").put("dep", "2.0"));
        FileUtils.writeStringToFile(packageJson, pkgJson.toPrettyString(),
                StandardCharsets.UTF_8);

        // Run update in pnpm mode
        task = createTaskWithPwa(createApplicationDependencies(), true, true);
        task.execute();

        pkgJson = getOrCreatePackageJson();

        // Verify npm-style overrides are NOT at root level
        assertFalse(pkgJson.has(OVERRIDES),
                "npm overrides should not exist at root when pnpm is enabled");

        // Verify the pnpm field is not left in package.json
        assertFalse(pkgJson.has(PNPM),
                "pnpm field should not be written to package.json");

        // Verify overrides are flattened into pnpm-workspace.yaml
        Map<String, String> overrides = new PnpmWorkspaceFile(npmFolder)
                .getOverrides();

        // Verify workbox-build nested overrides are flattened with > separator
        assertTrue(overrides.containsKey("workbox-build>glob"),
                "Flattened workbox-build>glob should be present");

        // Verify user overrides are converted to pnpm format
        assertTrue(overrides.containsKey("user-nested"),
                "Flattened user-nested should be present");
        assertTrue(overrides.containsKey("user-nested>dep"),
                "Flattened user-nested>dep should be present");

        // Verify nested object form does NOT exist
        assertFalse(overrides.containsKey("workbox-build"),
                "Nested object workbox-build should not exist in pnpm overrides");
    }

    @Test
    void pwaOfflineEnabled_pnpmToNpmTransition_workboxOverridesFlattened()
            throws IOException {
        // Create initial package.json in pnpm mode
        createBasicVaadinVersionsJson();
        TaskUpdatePackages task = createTaskWithPwa(
                createApplicationDependencies(), true, true);
        task.execute();

        // Simulate a user override left in package.json.pnpm.overrides by an
        // older Flow version; this legacy location must still be migrated
        // when switching to npm, even though current pnpm runs write
        // overrides to pnpm-workspace.yaml instead.
        ObjectNode pkgJson = getOrCreatePackageJson();
        ObjectNode legacyOverrides = JacksonUtils.createObjectNode();
        legacyOverrides.put("user-nested", "1.0").put("user-nested>dep", "2.0")
                .put("user-nested-reverse>dep", "3.0")
                .put("user-nested-reverse", "4.0");
        pkgJson.set(PNPM, JacksonUtils.createObjectNode().set(OVERRIDES,
                legacyOverrides));
        FileUtils.writeStringToFile(packageJson, pkgJson.toPrettyString(),
                StandardCharsets.UTF_8);

        // Run update in npm mode
        task = createTaskWithPwa(createApplicationDependencies(), false, true);
        task.execute();

        pkgJson = getOrCreatePackageJson();
        assertTrue(pkgJson.has(OVERRIDES), "overrides section should exist");
        JsonNode overrides = pkgJson.get(OVERRIDES);

        // Verify workbox-build nested object override is present
        assertTrue(overrides.has("workbox-build"),
                "workbox-build override should be added when PWA offline is enabled");
        JsonNode workboxBuildOverride = overrides.get("workbox-build");
        assertTrue(workboxBuildOverride.isObject(),
                "workbox-build override should be a nested object");
        assertTrue(workboxBuildOverride.has("glob"),
                "workbox-build override should contain glob");

        // Verify user overrides are converted to npm format
        JsonNode nestedOverride = overrides.get("user-nested");
        assertNotNull(nestedOverride, "user-nested override should be present");
        assertTrue(nestedOverride.isObject(),
                "user-nested override should be an object");
        assertTrue(nestedOverride.has("."),
                "user-nested override should have a version");
        assertTrue(nestedOverride.has("dep"),
                "user-nested>dep override should have a version");
        JsonNode nestedReverse = overrides.get("user-nested-reverse");
        assertNotNull(nestedReverse,
                "user-nested-reverse override should be present");
        assertTrue(nestedReverse.isObject(),
                "user-nested-reverse override should be an object");
        assertTrue(nestedReverse.has("."),
                "user-nested-reverse override should have a version");
        assertTrue(nestedReverse.has("dep"),
                "user-nested-reverse>dep override should have a version");

        // Verify pnpm.overrides was removed
        assertFalse(pkgJson.has(PNPM));
    }

    private TaskUpdatePackages createTaskWithPwa(
            Map<String, String> applicationDependencies, boolean enablePnpm,
            boolean pwaOfflineEnabled) {
        final FrontendDependencies frontendDependenciesScanner = Mockito
                .mock(FrontendDependencies.class);
        Mockito.when(frontendDependenciesScanner.getPackages())
                .thenReturn(applicationDependencies);

        PwaConfiguration pwaConfig = Mockito.mock(PwaConfiguration.class);
        Mockito.when(pwaConfig.isOfflineEnabled())
                .thenReturn(pwaOfflineEnabled);
        Mockito.when(frontendDependenciesScanner.getPwaConfiguration())
                .thenReturn(pwaConfig);

        // Use a real ClassFinder to access workbox resources from flow-server
        ClassFinder realFinder = new ClassFinder.DefaultClassFinder(
                this.getClass().getClassLoader());

        Options options = new MockOptions(realFinder, npmFolder)
                .withBuildDirectory(TARGET).withEnablePnpm(enablePnpm)
                .withBundleBuild(true).withReact(false)
                .withFrontendDependenciesScanner(frontendDependenciesScanner);

        return new TaskUpdatePackages(options) {
        };
    }

}
