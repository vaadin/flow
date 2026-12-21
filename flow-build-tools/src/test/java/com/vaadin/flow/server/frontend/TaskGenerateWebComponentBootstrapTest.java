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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;

import static com.vaadin.flow.internal.FrontendUtils.DEFAULT_FRONTEND_DIR;
import static com.vaadin.flow.internal.FrontendUtils.FEATURE_FLAGS_FILE_NAME;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskGenerateWebComponentBootstrapTest {
    @TempDir
    File temporaryFolder;

    private File frontendDirectory;
    private File generatedImports;
    private TaskGenerateWebComponentBootstrap taskGenerateWebComponentBootstrap;

    @BeforeEach
    void setup() throws Exception {
        frontendDirectory = new File(temporaryFolder, DEFAULT_FRONTEND_DIR);
        generatedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        generatedImports.getParentFile().mkdirs();
        generatedImports.createNewFile();
        FrontendDependenciesScanner scanner = Mockito
                .mock(FrontendDependenciesScanner.class);
        Mockito.when(scanner.getThemeDefinition()).thenReturn(null);
        Options options = new Options(Mockito.mock(Lookup.class), null)
                .withFrontendDirectory(frontendDirectory)
                .withFrontendDependenciesScanner(scanner);

        taskGenerateWebComponentBootstrap = new TaskGenerateWebComponentBootstrap(
                options);
    }

    @Test
    void should_importGeneratedImports() throws ExecutionFailedException {
        taskGenerateWebComponentBootstrap.execute();
        String content = taskGenerateWebComponentBootstrap.getFileContent();
        assertTrue(content.contains("import 'Frontend/generated/flow/"
                + FrontendUtils.IMPORTS_WEB_COMPONENT_NAME + "'"));
    }

    @Test
    void should_importAndInitializeFlowClient()
            throws ExecutionFailedException {
        taskGenerateWebComponentBootstrap.execute();
        String content = taskGenerateWebComponentBootstrap.getFileContent();
        assertTrue(content.contains(
                "import { init } from '" + FrontendUtils.JAR_RESOURCES_IMPORT
                        + "FlowClient.js';\n" + "init()"));
    }

    @Test
    void should_importFeatureFlagTS() throws ExecutionFailedException {
        taskGenerateWebComponentBootstrap.execute();
        String content = taskGenerateWebComponentBootstrap.getFileContent();
        assertTrue(content.contains(
                String.format("import './%s';", FEATURE_FLAGS_FILE_NAME)));
    }

}
