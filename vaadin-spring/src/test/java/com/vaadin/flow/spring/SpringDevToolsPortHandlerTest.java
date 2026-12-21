/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringDevToolsPortHandlerTest {

    private SpringDevToolsPortHandler handler;
    private ConfigurableEnvironment environment;
    private SpringApplication application;

    @BeforeEach
    void setUp() {
        handler = new SpringDevToolsPortHandler();
        environment = Mockito.mock(ConfigurableEnvironment.class);
        application = Mockito.mock(SpringApplication.class);
    }

    @Test
    void liveReloadEnabled_portIsAssigned() {
        // Arrange: livereload explicitly enabled, no port set
        Mockito.when(environment.getProperty(
                "spring.devtools.livereload.enabled", Boolean.class, false))
                .thenReturn(true);
        Mockito.when(environment.getProperty("spring.devtools.livereload.port"))
                .thenReturn(null);

        // Act
        handler.postProcessEnvironment(environment, application);

        // Assert: port should be set via System.setProperty
        String portProperty = System
                .getProperty("spring.devtools.livereload.port");
        assertNotNull(portProperty,
                "Port should be set when livereload is enabled");

        // Verify it's a valid port number
        int port = Integer.parseInt(portProperty);
        assertTrue(port > 0, "Port should be positive");
        assertTrue(port <= 65535, "Port should be in valid range");

        // Clean up
        System.clearProperty("spring.devtools.livereload.port");
    }

    @Test
    void liveReloadDisabled_portIsNotAssigned() {
        // Arrange: livereload explicitly disabled, no port set
        Mockito.when(environment.getProperty(
                "spring.devtools.livereload.enabled", Boolean.class, false))
                .thenReturn(false);
        Mockito.when(environment.getProperty("spring.devtools.livereload.port"))
                .thenReturn(null);

        // Clear any previously set system property
        System.clearProperty("spring.devtools.livereload.port");

        // Act
        handler.postProcessEnvironment(environment, application);

        // Assert: port should NOT be set
        String portProperty = System
                .getProperty("spring.devtools.livereload.port");
        assertNull(portProperty,
                "Port should not be set when livereload is disabled");
    }
}
