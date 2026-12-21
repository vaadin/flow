/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Test VaadinServletConfig property handling and function with VaadinContext.
 */
class VaadinServletConfigTest {

    private VaadinServletConfig config;

    private ServletContext servletContext;
    private final Map<String, Object> attributeMap = new HashMap<>();
    private Map<String, String> properties;

    @BeforeEach
    void setup() {
        ServletConfig servletConfig = Mockito.mock(ServletConfig.class);
        servletContext = Mockito.mock(ServletContext.class);

        Mockito.when(servletConfig.getServletContext())
                .thenReturn(servletContext);

        Mockito.when(servletContext.getAttribute(Mockito.anyString()))
                .then(invocationOnMock -> attributeMap
                        .get(invocationOnMock.getArguments()[0].toString()));
        Mockito.doAnswer(invocationOnMock -> attributeMap.put(
                invocationOnMock.getArguments()[0].toString(),
                invocationOnMock.getArguments()[1])).when(servletContext)
                .setAttribute(Mockito.anyString(), Mockito.any());

        properties = new HashMap<>();
        properties.put(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE,
                "true");
        properties.put(InitParameters.FRONTEND_HOTDEPLOY, "false");

        Mockito.when(servletConfig.getInitParameterNames())
                .thenReturn(Collections.enumeration(properties.keySet()));
        Mockito.when(servletConfig.getInitParameter(Mockito.anyString())).then(
                invocation -> properties.get(invocation.getArguments()[0]));
        config = new VaadinServletConfig(servletConfig);
    }

    @Test
    void getPropertyNames_returnsExpectedProperties() {
        List<String> list = Collections.list(config.getConfigParameterNames());
        assertEquals(properties.size(), list.size(),
                "Context should return only keys defined in ServletContext");
        for (String key : properties.keySet()) {
            assertEquals(properties.get(key), config.getConfigParameter(key),
                    String.format(
                            "Value should be same from context for key '%s'",
                            key));
        }
    }

    @Test
    void vaadinContextThroughConfig_setAndGetAttribute() {
        String value = "my-attribute";
        config.getVaadinContext().setAttribute(value);
        String result = config.getVaadinContext().getAttribute(String.class);
        assertEquals(value, result);
        // overwrite
        String newValue = "this is a new value";
        config.getVaadinContext().setAttribute(newValue);
        result = config.getVaadinContext().getAttribute(String.class);
        assertEquals(newValue, result);
        // now the provider should not be called, so value should be still there
        result = config.getVaadinContext().getAttribute(String.class, () -> {
            throw new AssertionError("Should not be called");
        });
        assertEquals(newValue, result);
    }
}
