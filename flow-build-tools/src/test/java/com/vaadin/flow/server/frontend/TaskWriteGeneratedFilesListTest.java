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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.tests.util.MockOptions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskWriteGeneratedFilesListTest {

    @TempDir
    File temporaryFolder;
    private File generatedFolder;
    private Options options;

    @BeforeEach
    void setUp() {
        options = new MockOptions(temporaryFolder);
        generatedFolder = options.getFrontendGeneratedFolder();
    }

    @Test
    void execute_listsOnlyTrackedFilesUnderGeneratedFolder() throws Exception {
        GeneratedFilesSupport support = new GeneratedFilesSupport();
        File index = new File(generatedFolder, FrontendUtils.INDEX_TSX);
        File reactAdapter = generatedFolder.toPath()
                .resolve(Path.of("flow", "ReactAdapter.tsx")).toFile();
        File outside = new File(temporaryFolder, "outside.tsx");
        support.writeIfChanged(index, "A");
        support.writeIfChanged(reactAdapter, "B");
        support.writeIfChanged(outside, "C");

        TaskWriteGeneratedFilesList task = new TaskWriteGeneratedFilesList(
                options);
        task.setGeneratedFileSupport(support);
        task.execute();

        File manifest = new File(generatedFolder,
                FrontendUtils.GENERATED_FILES_LIST_NAME);
        assertTrue(manifest.exists(), "Manifest should be written");

        Set<Path> listed = Files.readAllLines(manifest.toPath()).stream()
                .filter(line -> !line.isBlank())
                .map(line -> generatedFolder.toPath().resolve(line).normalize())
                .collect(Collectors.toSet());
        assertEquals(
                Set.of(index.toPath().normalize(),
                        reactAdapter.toPath().normalize()),
                listed,
                "Manifest should list tracked files under the generated folder, "
                        + "relative to it, and exclude files outside it");
    }

    @Test
    void execute_missingGeneratedFileSupport_noManifestWritten() {
        TaskWriteGeneratedFilesList task = new TaskWriteGeneratedFilesList(
                options);
        task.setGeneratedFileSupport(null);

        assertDoesNotThrow(task::execute);
        assertTrue(
                !new File(generatedFolder,
                        FrontendUtils.GENERATED_FILES_LIST_NAME).exists(),
                "No manifest should be written without generated file support");
    }
}
