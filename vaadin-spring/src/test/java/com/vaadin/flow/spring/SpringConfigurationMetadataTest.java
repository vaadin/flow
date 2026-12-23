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

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.vaadin.flow.server.BuildTimeProperties;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.RuntimeParameterNames;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the Spring Boot configuration metadata, which IDEs use to
 * autocomplete properties in {@code application.properties}, matches the Vaadin
 * parameters that are read from the Spring environment.
 */
class SpringConfigurationMetadataTest {

    private static final Set<String> UNDOCUMENTED_PARAMETERS = Set.of(
            // Set from the UI class that encloses the servlet class
            InitParameters.UI_PARAMETER,
            // Set by test tooling, not by applications
            InitParameters.BROWSERLESS,
            // Spring always provides a MenuAccessControl bean, which is used
            // instead
            InitParameters.MENU_ACCESS_CONTROL,
            // Only read by the legacy bootstrap page, or not read at all
            InitParameters.SERVLET_PARAMETER_POLYFILLS,
            InitParameters.COMPILED_WEB_COMPONENTS_PATH);

    @Test
    void additionalMetadata_eachPropertyIsReadAsOneRuntimeParameter()
            throws IOException {
        String resource = "META-INF/additional-spring-configuration-metadata.json";
        List<String> notAccepted = readValues(resource, "properties",
                "deprecation", "level");
        List<String> properties = readPropertyNames(resource);
        for (int i = 0; i < properties.size(); i++) {
            String property = properties.get(i);
            if ("error".equals(notAccepted.get(i))
                    || isBuildSetting(property)) {
                // Not read as a parameter, only listed to point to its
                // replacement or, for a build setting, to describe how the
                // configuration factories check a runtime value
                assertTrue(findParametersReading(property).isEmpty(),
                        "'" + property + "' is still read");
                continue;
            }
            Set<String> parameters = findParametersReading(property);
            assertEquals(1, parameters.size(), "'" + property
                    + "' must be read as exactly one Vaadin parameter, but is read as "
                    + parameters);
            String parameter = parameters.iterator().next();
            assertFalse(UNDOCUMENTED_PARAMETERS.contains(parameter),
                    "'" + property + "' is read as '" + parameter
                            + "', which is intentionally not documented");
        }
    }

    @Test
    void additionalMetadata_eachHintIsForDocumentedProperty()
            throws IOException {
        String resource = "META-INF/additional-spring-configuration-metadata.json";
        List<String> properties = readPropertyNames(resource);
        for (String hint : readNames(resource, "hints")) {
            assertTrue(properties.contains(hint),
                    "Hint '" + hint + "' is for a property that is not listed");
        }
    }

    @Test
    void additionalMetadata_eachVaadinTypeExists() throws IOException {
        for (String type : readValues(
                "META-INF/additional-spring-configuration-metadata.json",
                "properties", "type")) {
            if (type != null && type.startsWith("com.vaadin.")) {
                assertDoesNotThrow(() -> Class.forName(type),
                        "Property type '" + type + "' does not exist");
            }
        }
    }

    @Test
    void metadata_documentsEveryRuntimeParameter() throws IOException {
        Set<String> documented = new HashSet<>();
        for (String property : readPropertyNames(
                "META-INF/spring-configuration-metadata.json")) {
            documented.addAll(findParametersReading(property));
        }

        Set<String> undocumented = new TreeSet<>(
                RuntimeParameterNames.getAll());
        undocumented.removeAll(UNDOCUMENTED_PARAMETERS);
        undocumented.removeAll(documented);
        assertEquals(Set.of(), undocumented,
                "Add the parameters to additional-spring-configuration-metadata.json");
    }

    private static boolean isBuildSetting(String property) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(
                new MapPropertySource("test", Map.of(property, "value")));
        return BuildTimeProperties.getNamesDecidedByBuild().stream().anyMatch(
                name -> SpringUtil.getVaadinProperty(env, name) != null);
    }

    private static Set<String> findParametersReading(String property) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(
                new MapPropertySource("test", Map.of(property, "value")));
        Set<String> parameters = new TreeSet<>();
        for (String parameter : RuntimeParameterNames.getAll()) {
            if (SpringUtil.getVaadinProperty(env, parameter) != null) {
                parameters.add(parameter);
            }
        }
        return parameters;
    }

    private static List<String> readPropertyNames(String resource)
            throws IOException {
        return readNames(resource, "properties");
    }

    private static List<String> readNames(String resource, String section)
            throws IOException {
        List<String> names = readValues(resource, section, "name");
        assertFalse(names.contains(null),
                "An entry in '" + section + "' has no name");
        return names;
    }

    private static List<String> readValues(String resource, String section,
            String... path) throws IOException {
        try (InputStream stream = SpringConfigurationMetadataTest.class
                .getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream, resource + " not found");
            JsonNode metadata = JsonMapper.builder().build().readTree(stream);
            return metadata.get(section).valueStream().map(item -> {
                JsonNode value = item;
                for (String field : path) {
                    value = value.path(field);
                }
                return value.isMissingNode() ? null : value.asString();
            }).toList();
        }
    }
}
