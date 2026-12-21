/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.ReflectTools;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DevToolsTokenTest {
    @TempDir
    Path projectFolder;
    private VaadinService service;
    private DeploymentConfiguration configuration;
    private String initialToken;
    private String systemTempDir;

    @BeforeEach
    void setUp() throws Exception {
        configuration = Mockito.mock(DeploymentConfiguration.class);
        Mockito.when(configuration.getProjectFolder())
                .thenReturn(projectFolder.toFile());
        service = Mockito.mock(VaadinService.class);
        Mockito.when(service.getDeploymentConfiguration())
                .thenReturn(configuration);
        initialToken = DevToolsToken.getToken();
        systemTempDir = System.getProperty("java.io.tmpdir");
        System.setProperty("java.io.tmpdir",
                projectFolder.toFile().getAbsolutePath());
    }

    @AfterEach
    void tearDown() {
        overwriteToken(initialToken);
        System.setProperty("java.io.tmpdir", systemTempDir);
    }

    @Test
    void init_tokenFileNotExising_createTokenFile() {
        DevToolsToken.init(service);
        assertEquals(initialToken, DevToolsToken.getToken());

        overwriteToken("EMPTY");

        // Token restored from file
        DevToolsToken.init(service);
        assertEquals(initialToken, DevToolsToken.getToken());
    }

    @Test
    void init_nullProjectFolder_useInMemoryToken() {
        Mockito.when(configuration.getProjectFolder()).thenReturn(null);

        String testToken = UUID.randomUUID().toString();
        overwriteToken(testToken);
        DevToolsToken.init(service);
        assertEquals(testToken, DevToolsToken.getToken());
    }

    private void overwriteToken(String token) {
        try {
            ReflectTools.setJavaFieldValue(null,
                    DevToolsToken.class.getDeclaredField("randomDevToolsToken"),
                    token);
        } catch (NoSuchFieldException e) {
            throw new RuntimeException(e);
        }
    }

}
