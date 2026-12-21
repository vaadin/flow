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
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vaadin.tests.util.MockOptions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskCopyLocalFrontendFilesTest {

    @TempDir
    File temporaryFolder;

    @Test
    void directoryWithReadOnlyFile_copyIsNotReadOnly() throws IOException {
        final File sourceFolder = createReadOnlySource();

        final File outFolder = new File(temporaryFolder, "out");
        outFolder.mkdirs();

        TaskCopyLocalFrontendFiles.copyLocalResources(sourceFolder, outFolder);

        final File copiedReadOnly = new File(outFolder, "readOnly.txt");
        assertTrue(copiedReadOnly.canWrite(),
                "Copied files should be writable even when source is readOnly");

    }

    @Test
    void directoryWithReadOnlyFile_canCopyMultipleTimesToSource()
            throws IOException {
        final File sourceFolder = createReadOnlySource();

        final File outFolder = new File(temporaryFolder, "out");
        outFolder.mkdirs();

        TaskCopyLocalFrontendFiles.copyLocalResources(sourceFolder, outFolder);

        TaskCopyLocalFrontendFiles.copyLocalResources(sourceFolder, outFolder);
    }

    @Test
    void execute_copiedFilesAreTracked() throws IOException {
        final File sourceFolder = createReadOnlySource();

        final File outFolder = new File(temporaryFolder, "out");
        outFolder.mkdirs();

        Options options = new MockOptions(temporaryFolder)
                .withJarFrontendResourcesFolder(outFolder)
                .copyLocalResources(sourceFolder);

        GeneratedFilesSupport generatedFileSupport = new GeneratedFilesSupport();
        TaskCopyLocalFrontendFiles task = new TaskCopyLocalFrontendFiles(
                options);
        task.setGeneratedFileSupport(generatedFileSupport);
        task.execute();

        final File copiedReadOnly = new File(outFolder, "readOnly.txt");
        assertTrue(copiedReadOnly.canWrite(),
                "Copied files should be writable even when source is readOnly");

        assertEquals(Set.of(copiedReadOnly.toPath()),
                generatedFileSupport.getFiles(),
                "Copied files should have been tracked");
    }

    private File createReadOnlySource() throws IOException {
        final File sourceFolder = new File(temporaryFolder, "source");
        sourceFolder.mkdirs();
        File readOnly = new File(sourceFolder, "readOnly.txt");
        readOnly.createNewFile();
        assertTrue(readOnly.setReadOnly(), "Could not make file read-only");

        return sourceFolder;
    }
}
