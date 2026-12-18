/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.spring;

import jakarta.servlet.ServletContext;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.web.context.WebApplicationContext;

import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.RuntimeParameterNames;
import com.vaadin.flow.server.VaadinServletContext;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.spring.SpringLookupInitializer.SpringApplicationContextInit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SpringApplicationConfigurationFactoryTest {

    private WebApplicationContext webAppContext = mock(
            WebApplicationContext.class);

    private ServletContext servletContext = mock(ServletContext.class);

    private VaadinServletContext context = new VaadinServletContext(
            servletContext);

    private Environment env = mock(Environment.class);

    private SpringApplicationConfigurationFactory factory = new SpringApplicationConfigurationFactory();

    private Map<String, Object> map = new HashMap<>();

    @BeforeEach
    void setUp() {
        doAnswer(invocation -> {
            map.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(servletContext).setAttribute(anyString(), any());

        doAnswer(invocation -> {
            return map.get(invocation.getArgument(0));
        }).when(servletContext).getAttribute(anyString());

        when(servletContext.getAttribute(
                WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE))
                .thenReturn(webAppContext);

        when(webAppContext.getBean(Environment.class)).thenReturn(env);
    }

    @Test
    void doCreate_vaadinApplicationConfigurationHasSpringPropertiesPrefixedByVaadin() {
        String prefix = "foo_";
        RuntimeParameterNames.getAll().stream()
                .forEach(name -> when(env.getProperty("vaadin." + name))
                        .thenReturn(prefix + name));
        Map<String, String> props = new HashMap<>();
        ApplicationConfiguration config = factory.doCreate(context, props);

        for (String prop : RuntimeParameterNames.getAll()) {
            assertEquals(prefix + prop, config.getStringProperty(prop, null),
                    "'" + prop + "' property is not available via "
                            + ApplicationConfiguration.class);
            assertEquals(prefix + prop, props.get(prop), "'" + prop
                    + "' property is not set in the properties map passed to the "
                    + ApplicationConfiguration.class.getSimpleName() + " CTOR");
        }

        assertEquals(RuntimeParameterNames.getAll().size(), props.size());
    }

    @Test
    void doCreate__servletContextIsNotYetAvailableViaSrpingUtils_vaadinApplicationConfigurationHasSpringPropertiesPrefixedByVaadin() {
        when(webAppContext.getServletContext()).thenReturn(servletContext);
        when(servletContext.getAttribute(
                WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE))
                .thenReturn(null);

        new SpringApplicationContextInit().setApplicationContext(webAppContext);

        doCreate_vaadinApplicationConfigurationHasSpringPropertiesPrefixedByVaadin();
    }

    @Test
    void doCreate_camelCaseParameterSetInDashSeparatedForm_parameterIsAvailable() {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources().addFirst(new MapPropertySource("app", Map
                .of("vaadin.devmode.session-serialization.enabled", "true")));
        ConfigurationPropertySources.attach(springEnv);
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);

        ApplicationConfiguration config = factory.doCreate(context,
                new HashMap<>());

        assertEquals("true", config.getStringProperty(
                InitParameters.APPLICATION_PARAMETER_DEVMODE_ENABLE_SERIALIZE_SESSION,
                null));
    }

    @Test
    @SuppressWarnings("removal")
    void doCreate_parameterNotReadAtRuntime_isNotCopied() {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources().addFirst(new MapPropertySource("app",
                Map.of("vaadin." + InitParameters.CI_BUILD, "true",
                        "vaadin." + InitParameters.COMPRESS_BUNDLE, "true",
                        "vaadin."
                                + InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                        "42")));
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);
        Map<String, String> props = new HashMap<>();

        factory.doCreate(context, props);

        assertEquals(Map.of(InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                "42"), props);
    }

    @Test
    @SuppressWarnings("removal")
    void doCreate_nameAddedToPropertyNames_isCopied() {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources().addFirst(new MapPropertySource("app",
                Map.of("vaadin.custom.parameter", "value")));
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);
        Map<String, String> props = new HashMap<>();

        SpringServlet.PROPERTY_NAMES.add("custom.parameter");
        try {
            factory.doCreate(context, props);
        } finally {
            SpringServlet.PROPERTY_NAMES.remove("custom.parameter");
        }

        assertEquals("value", props.get("custom.parameter"));
    }

    @Test
    void getRuntimeValue_relaxedSpringProperty_isRead() {
        StandardEnvironment springEnv = new StandardEnvironment();
        springEnv.getPropertySources().addFirst(new MapPropertySource("app",
                Map.of("vaadin.production-mode", "true")));
        when(webAppContext.getBean(Environment.class)).thenReturn(springEnv);

        assertEquals("true", factory.getRuntimeValue(context,
                InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE));
    }

    @Test
    void getRuntimeValue_notInSpringEnvironment_contextParameterIsRead() {
        when(webAppContext.getBean(Environment.class))
                .thenReturn(new StandardEnvironment());
        when(servletContext.getInitParameter(
                InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE))
                .thenReturn("true");

        assertEquals("true", factory.getRuntimeValue(context,
                InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE));
    }
}
