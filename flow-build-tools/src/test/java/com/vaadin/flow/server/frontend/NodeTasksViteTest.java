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
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import com.vaadin.experimental.FeatureFlags;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.frontend.NodeTestComponents.ExampleExperimentalComponent;
import com.vaadin.flow.server.frontend.NodeTestComponents.FlagView;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.ClassFinder.DefaultClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;

import static com.vaadin.flow.internal.FrontendUtils.DEFAULT_FRONTEND_DIR;
import static com.vaadin.flow.internal.FrontendUtils.IMPORTS_NAME;
import static com.vaadin.flow.internal.FrontendUtils.PARAM_FRONTEND_DIR;
import static com.vaadin.flow.server.Constants.TARGET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

class NodeTasksViteTest {

    @TempDir
    File temporaryFolder;

    private static final String USER_DIR = "user.dir";

    private static String globalUserDirValue;
    private static String globalFrontendDirValue;

    private String userDir;
    private File npmFolder;

    @BeforeEach
    void setup() {
        userDir = temporaryFolder.getAbsolutePath();
        npmFolder = new File(userDir);
        System.setProperty(USER_DIR, userDir);
        System.clearProperty(PARAM_FRONTEND_DIR);
    }

    @BeforeAll
    static void setupBeforeClass() {
        globalUserDirValue = System.getProperty(USER_DIR);
        globalFrontendDirValue = System.getProperty(PARAM_FRONTEND_DIR);
    }

    @AfterAll
    static void tearDownAfterClass() {
        setPropertyIfPresent(USER_DIR, globalUserDirValue);
        setPropertyIfPresent(PARAM_FRONTEND_DIR, globalFrontendDirValue);
    }

    @Test
    void should_ExcludeExperimentalComponent_WhenFeatureDisabled()
            throws Exception {
        Class<?>[] classes = { FlagView.class,
                ExampleExperimentalComponent.class };

        Lookup mockedLookup = mock(Lookup.class);
        ClassFinder finder = NodeUpdateTestUtil.getClassFinder(classes);
        doReturn(finder).when(mockedLookup).lookup(ClassFinder.class);

        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(false)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .withEmbeddableWebComponents(false)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withBuildResultFolders(npmFolder, npmFolder);

        assertEquals(1, finder.getAnnotatedClasses(JsModule.class).size());
        assertEquals(1, finder.getAnnotatedClasses(JavaScript.class).size());

        new NodeTasks(options).execute();
        File importsFile = FrontendUtils
                .getFlowGeneratedImports(getFrontendFolder());
        String content = FileUtils.readFileToString(importsFile,
                Charset.defaultCharset());

        assertFalse(content
                .contains("@vaadin/example-flag/experimental-module-1.js"));
        assertFalse(content
                .contains("@vaadin/example-flag/experimental-module-2.js"));
        assertFalse(content.contains("experimental-Connector.js"));
    }

    @Test
    void should_IncludeExperimentalComponent_WhenFeatureEnabled()
            throws Exception {
        Class<?>[] classes = { FlagView.class,
                ExampleExperimentalComponent.class };

        File propertiesDir = Files
                .createTempDirectory(temporaryFolder.toPath(), "tmp").toFile();
        FileUtils.write(
                new File(propertiesDir, FeatureFlags.PROPERTIES_FILENAME),
                "com.vaadin.experimental.exampleFeatureFlag=true\n",
                StandardCharsets.UTF_8);

        Lookup mockedLookup = mock(Lookup.class);
        ClassFinder finder = NodeUpdateTestUtil.getClassFinder(classes);
        doReturn(finder).when(mockedLookup).lookup(ClassFinder.class);

        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(false)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .withEmbeddableWebComponents(false)
                .setJavaResourceFolder(propertiesDir)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withBuildResultFolders(npmFolder, npmFolder);

        new NodeTasks(options).execute();
        File importsFile = FrontendUtils
                .getFlowGeneratedImports(getFrontendFolder());
        String content = FileUtils.readFileToString(importsFile,
                Charset.defaultCharset());

        assertTrue(content
                .contains("@vaadin/example-flag/experimental-module-1.js"));
        assertTrue(content
                .contains("@vaadin/example-flag/experimental-module-2.js"));
        assertTrue(content.contains("experimental-Connector.js"));
    }

    @Test
    void reuseProductionBundle_bundleBuildNeeded_fails() {
        Lookup mockedLookup = mock(Lookup.class);
        doReturn(new DefaultClassFinder(this.getClass().getClassLoader()))
                .when(mockedLookup).lookup(ClassFinder.class);
        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(true)
                .withProductionMode(true).withReuseProductionBundle(true)
                .withRunNpmInstall(false).withEmbeddableWebComponents(false)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withBuildResultFolders(npmFolder, npmFolder);

        try (MockedStatic<BundleValidationUtil> validation = mockStatic(
                BundleValidationUtil.class)) {
            validation.when(
                    () -> BundleValidationUtil.needsBuild(any(), any(), any()))
                    .thenReturn(true);

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class, () -> new NodeTasks(options));
            assertTrue(exception.getMessage().contains("reuseProductionBundle"),
                    exception.getMessage());
        }
    }

    @Test
    void should_UseDefaultFolders() throws Exception {
        Lookup mockedLookup = mock(Lookup.class);
        doReturn(new DefaultClassFinder(this.getClass().getClassLoader()))
                .when(mockedLookup).lookup(ClassFinder.class);
        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(false)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .withEmbeddableWebComponents(false)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withBuildResultFolders(npmFolder, npmFolder);

        assertEquals(new File(userDir, DEFAULT_FRONTEND_DIR).getAbsolutePath(),
                options.getFrontendDirectory().getAbsolutePath());

        new NodeTasks(options).execute();
        assertTrue(Paths.get(userDir, DEFAULT_FRONTEND_DIR,
                FrontendUtils.GENERATED, "flow", IMPORTS_NAME).toFile()
                .exists());
    }

    @Test
    void should_generateServiceWorkerWhenPwa() throws Exception {
        Lookup mockedLookup = mock(Lookup.class);
        doReturn(new DefaultClassFinder(this.getClass().getClassLoader()))
                .when(mockedLookup).lookup(ClassFinder.class);
        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(false)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .withEmbeddableWebComponents(false)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withBuildResultFolders(npmFolder, npmFolder);

        assertEquals(new File(userDir, DEFAULT_FRONTEND_DIR).getAbsolutePath(),
                options.getFrontendDirectory().getAbsolutePath());

        new NodeTasks(options).execute();
        assertTrue(FrontendUtils.getFlowGeneratedImports(getFrontendFolder())
                .exists());
    }

    @Test
    void should_BeAbleToCustomizeFolders() throws Exception {
        System.setProperty(PARAM_FRONTEND_DIR, "my_custom_sources_folder");

        Lookup mockedLookup = mock(Lookup.class);
        doReturn(new DefaultClassFinder(this.getClass().getClassLoader()))
                .when(mockedLookup).lookup(ClassFinder.class);
        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(false)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .withEmbeddableWebComponents(false)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withBuildResultFolders(npmFolder, npmFolder);

        assertEquals(
                new File(userDir, "my_custom_sources_folder").getAbsolutePath(),
                options.getFrontendDirectory().getAbsolutePath());

        new NodeTasks(options).execute();
        assertTrue(new File(userDir,
                "my_custom_sources_folder/generated/flow/" + IMPORTS_NAME)
                .exists());
    }

    private File getFrontendFolder() {
        return new File(userDir, FrontendUtils.DEFAULT_FRONTEND_DIR);
    }

    private File getJarFrontendResourcesFolder() {
        return FrontendUtils.getJarResourcesFolder(getFrontendFolder());
    }

    @Test
    void should_GenerateTsConfigAndTsDefinitions_When_Vaadin14BootstrapMode()
            throws ExecutionFailedException {
        Lookup mockedLookup = mock(Lookup.class);
        doReturn(new DefaultClassFinder(this.getClass().getClassLoader()))
                .when(mockedLookup).lookup(ClassFinder.class);
        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(false)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .withEmbeddableWebComponents(false)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withBuildResultFolders(npmFolder, npmFolder);
        new NodeTasks(options).execute();

        assertTrue(new File(userDir, "tsconfig.json").exists());
        assertTrue(new File(userDir, "types.d.ts").exists());
    }

    @Test
    void should_copyPackageLockJson_When_frontendHotdeploy()
            throws ExecutionFailedException {
        Lookup mockedLookup = mock(Lookup.class);
        doReturn(new DefaultClassFinder(this.getClass().getClassLoader()))
                .when(mockedLookup).lookup(ClassFinder.class);
        Options options = new Options(mockedLookup, npmFolder)
                .withBuildDirectory(TARGET).enablePackagesUpdate(false)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .withEmbeddableWebComponents(false)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .withFrontendHotdeploy(true).withProductionMode(false)
                .withBuildResultFolders(npmFolder, npmFolder);
        try (MockedStatic<BundleBuildUtils> bundleBuildUtils = mockStatic(
                BundleBuildUtils.class);
                MockedStatic<BundleValidationUtil> validationUtil = mockStatic(
                        BundleValidationUtil.class)) {
            new NodeTasks(options).execute();
            bundleBuildUtils.verify(
                    () -> BundleBuildUtils.copyPackageLockFromBundle(options),
                    times(1));
            validationUtil.verify(() -> BundleValidationUtil.needsBuild(
                    any(Options.class), any(FrontendDependenciesScanner.class),
                    any(Mode.class)), never());
        }
    }

    private static void setPropertyIfPresent(String key, String value) {
        if (value != null) {
            System.setProperty(key, value);
        }
    }

}
