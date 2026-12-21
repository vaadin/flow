/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.frontend;

import java.io.File;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.testutil.TestUtils;

import static com.vaadin.flow.server.Constants.TARGET;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FrontendResourcesAreCopiedAfterCleaningTest {

    @TempDir
    File npmFolder;

    private File testJar = TestUtils
            .getTestJar("jar-with-frontend-resources.jar");

    @Test
    void frontendResources_should_beCopiedFromJars_when_TaskUpdatePackagesRemovesThem()
            throws IOException, ExecutionFailedException {
        copyResources();
        assertCopiedFrontendFileAmount(17);

        performPackageClean();
        assertCopiedFrontendFileAmount(0);

        copyResources();
        assertCopiedFrontendFileAmount(17);
    }

    private void assertCopiedFrontendFileAmount(int fileCount)
            throws IOException {
        File dir = getJarFrontendResourcesFolder();
        FileUtils.forceMkdir(dir);
        // The tsconfig.json generated for the copied add-on sources is not
        // itself a copied resource. Only the one at the root of the folder is
        // generated, so that a copied one still counts.
        List<String> files = TestUtils.listFilesRecursively(dir).stream()
                .filter(file -> !TaskGenerateTsConfig.TSCONFIG_JSON
                        .equals(file))
                .toList();

        assertEquals(fileCount, files.size(), "Should have frontend files");
    }

    private File getJarFrontendResourcesFolder() {
        return new File(npmFolder,
                Paths.get(FrontendUtils.DEFAULT_FRONTEND_DIR,
                        FrontendUtils.GENERATED,
                        FrontendUtils.JAR_RESOURCES_FOLDER).toString());
    }

    private void copyResources() throws ExecutionFailedException {
        ClassFinder classFinder = new ClassFinder.DefaultClassFinder(
                FrontendResourcesAreCopiedAfterCleaningTest.class
                        .getClassLoader());
        Lookup mockLookup = Mockito.mock(Lookup.class);
        Mockito.doReturn(classFinder).when(mockLookup)
                .lookup(ClassFinder.class);
        Options options = new Options(mockLookup, npmFolder)
                .withBuildDirectory(TARGET);

        new NodeTasks(options.withEmbeddableWebComponents(false)
                .enableImportsUpdate(false).createMissingPackageJson(true)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .enablePackagesUpdate(true).withFrontendDirectory(npmFolder)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .copyResources(Collections.singleton(testJar))
                .withBuildResultFolders(npmFolder, npmFolder)).execute();
    }

    private void performPackageClean() throws ExecutionFailedException {
        ClassFinder classFinder = new ClassFinder.DefaultClassFinder(
                FrontendResourcesAreCopiedAfterCleaningTest.class
                        .getClassLoader());
        Lookup mockLookup = Mockito.mock(Lookup.class);
        Mockito.doReturn(classFinder).when(mockLookup)
                .lookup(ClassFinder.class);
        Options options = new Options(mockLookup, npmFolder)
                .withBuildDirectory(TARGET).withEmbeddableWebComponents(false)
                .enableImportsUpdate(false).createMissingPackageJson(true)
                .enableImportsUpdate(true).withRunNpmInstall(false)
                .enableNpmFileCleaning(true).withFrontendDirectory(npmFolder)
                .withJarFrontendResourcesFolder(getJarFrontendResourcesFolder())
                .copyResources(Collections.emptySet())
                .withBuildResultFolders(npmFolder, npmFolder)
                .enablePackagesUpdate(true);
        new NodeTasks(options).execute();
    }
}
