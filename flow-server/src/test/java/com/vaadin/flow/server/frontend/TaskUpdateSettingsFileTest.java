/*
 * Copyright (C) 2000-2024 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.frontend;

import java.io.File;
import java.io.IOException;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.server.PwaConfiguration;

import static com.vaadin.flow.server.frontend.TaskUpdateSettingsFile.DEV_SETTINGS_FILE;

public class TaskUpdateSettingsFileTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void settingsFileUpToDate_fileNotRewritten() throws IOException {
        Options options = new Options(Mockito.mock(Lookup.class),
                temporaryFolder.getRoot(),
                temporaryFolder.newFolder("generated"),
                temporaryFolder.newFolder("frontend"), "target");
        options.withJarFrontendResourcesFolder(
                temporaryFolder.newFolder("resources"));
        TaskUpdateSettingsFile task = new TaskUpdateSettingsFile(options,
                "theme", new PwaConfiguration());

        task.execute();
        File settingsFile = new File(temporaryFolder.getRoot(),
                "target/" + DEV_SETTINGS_FILE);
        long lastModified = 1000L;
        Assert.assertTrue(settingsFile.setLastModified(lastModified));

        task.execute();

        Assert.assertEquals(
                "Unchanged settings file should not be written, as Vite restarts when it changes",
                lastModified, settingsFile.lastModified());
    }
}
