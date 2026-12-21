/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbstractConfigurationTest {
    @TempDir
    Path temporaryFolder;
    AbstractConfiguration configuration = new AbstractConfiguration() {
        @Override
        public boolean isProductionMode() {
            return false;
        }

        @Override
        public String getStringProperty(String name, String defaultValue) {
            return null;
        }

        @Override
        public boolean getBooleanProperty(String name, boolean defaultValue) {
            return false;
        }
    };

    @Test
    void getProjectFolder_mavenProject_detected() throws IOException {
        assertProjectFolderDetected("pom.xml");
    }

    @Test
    void getProjectFolder_gradleProject_detected() throws IOException {
        assertProjectFolderDetected("build.gradle");
    }

    @Test
    void getProjectFolder_gradleKotlinProject_detected() throws IOException {
        assertProjectFolderDetected("build.gradle.kts");
    }

    @Test
    void getProjectFolder_unknownProject_throws() throws IOException {
        withTemporaryUserDir(() -> {
            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    configuration::getProjectFolder);
            assertTrue(exception.getMessage().contains(
                    "Failed to determine project directory for dev mode"));
            assertTrue(exception.getMessage()
                    .contains(temporaryFolder.toFile().getAbsolutePath()));
        });
    }

    private void assertProjectFolderDetected(String projectFile)
            throws IOException {
        Files.createFile(temporaryFolder.resolve(projectFile));
        withTemporaryUserDir(() -> {
            File projectFolder = configuration.getProjectFolder();
            assertEquals(temporaryFolder.toFile(), projectFolder);
        });
    }

    private void withTemporaryUserDir(Runnable test) throws IOException {
        String userDir = System.getProperty("user.dir");
        try {
            System.setProperty("user.dir",
                    temporaryFolder.toFile().getAbsolutePath());
            test.run();
        } finally {
            if (userDir != null) {
                System.setProperty("user.dir", userDir);
            } else {
                System.clearProperty("user.dir");
            }
        }
    }

}
