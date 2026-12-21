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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import com.vaadin.flow.di.Lookup;

import static com.vaadin.flow.internal.FrontendUtils.COMMERCIAL_BANNER_JS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskGenerateCommercialBannerTest {
    @TempDir
    File temporaryFolder;

    private File frontendFolder;
    private TaskGenerateCommercialBanner task;
    private Options options;

    @BeforeEach
    void setUp() throws IOException {
        frontendFolder = Files
                .createTempDirectory(temporaryFolder.toPath(), "tmp").toFile();
        options = new Options(Mockito.mock(Lookup.class), null)
                .withFrontendDirectory(frontendFolder);
        options.withProductionMode(true);
        options.withBundleBuild(true);
        options.withCommercialBanner(true);
        task = new TaskGenerateCommercialBanner(options);
    }

    @Test
    void execute_commercialBannerBuild_commercialBannerComponentGenerated()
            throws Exception {
        task.execute();
        assertTrue(task.getGeneratedFile().exists(),
                "The generated file should exists only for bundle builds");
        assertEquals(
                IOUtils.toString(
                        getClass().getResourceAsStream(COMMERCIAL_BANNER_JS),
                        StandardCharsets.UTF_8),
                Files.readString(task.getGeneratedFile().toPath(),
                        StandardCharsets.UTF_8),
                "Should load correct default content from commercial-banner.js");
    }

    @Test
    void execute_developmentMode_commercialBannerComponentNotGenerated()
            throws Exception {
        options.withProductionMode(false);
        task.execute();
        assertFalse(task.getGeneratedFile().exists(),
                "The generated file should exists in development mode");
    }

    @Test
    void execute_notBundleBuild_commercialBannerComponentNotGenerated()
            throws Exception {
        options.withBundleBuild(false);
        task.execute();
        assertFalse(task.getGeneratedFile().exists(),
                "The generated file should exists only for bundle builds");
    }

    @Test
    void execute_notCommercialBannerBuild_commercialBannerComponentNotGenerated()
            throws Exception {
        options.withCommercialBanner(false);
        task.execute();
        assertFalse(task.getGeneratedFile().exists(),
                "The generated file should exists only for bundle builds");
    }

}
