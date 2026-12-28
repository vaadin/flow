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
package com.vaadin.flow.server;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeParameterNamesTest {

    @SuppressWarnings("unused")
    private static class Constants {
        public static final String NAME = "name";
        public static final int NUMBER = 1;
        public final String instanceName = "instance";
        private static final String PRIVATE_NAME = "private";
    }

    @Test
    void getAll_containsRuntimeParameters() {
        List<String> names = RuntimeParameterNames.getAll();

        assertTrue(names
                .contains(InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL));
    }

    @Test
    void buildTimeProperties_notReadAtRuntime() throws Exception {
        Set<String> buildTime = RuntimeParameterNames
                .getConstantValues(BuildTimeProperties.class)
                .collect(Collectors.toSet());

        for (Field field : InitParameters.class.getFields()) {
            // The deprecated copies of the build-time properties keep their
            // values until they are removed
            if (field.isAnnotationPresent(Deprecated.class)) {
                continue;
            }
            String name = (String) field.get(null);
            assertFalse(buildTime.contains(name),
                    field.getName()
                            + " is a runtime parameter, so it must not be in"
                            + " BuildTimeProperties");
        }
    }

    @Test
    void getAll_deprecatedConstants_skippedUnlessStillRead() throws Exception {
        // Deprecated InitParameters constants that the runtime still reads
        Set<String> stillRead = Set.of(InitParameters.URL_SAFE_SCHEMES_LEGACY);
        List<String> names = RuntimeParameterNames.getAll();

        for (Field field : InitParameters.class.getFields()) {
            if (!field.isAnnotationPresent(Deprecated.class)) {
                continue;
            }
            String name = (String) field.get(null);
            if (stillRead.contains(name)) {
                assertTrue(names.contains(name), field.getName()
                        + " is still read, so it must be listed");
            } else {
                assertFalse(names.contains(name), field.getName()
                        + " is deprecated. If the runtime no longer reads it,"
                        + " move it to BuildTimeProperties or skip it in"
                        + " RuntimeParameterNames. Otherwise add it to the"
                        + " names that are still read in this test.");
            }
        }
    }

    @Test
    void getConstantValues_readsOnlyPublicStaticStringFields() {
        assertEquals(List.of("name"), RuntimeParameterNames
                .getConstantValues(Constants.class).toList());
    }

    @Test
    void getAll_skipsPropertiesDecidedByBuild() {
        assertFalse(
                RuntimeParameterNames.getAll().contains(
                        InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE),
                "A property that the build decides must not be listed");
    }

    @Test
    void getAll_isUnmodifiable() {
        List<String> names = RuntimeParameterNames.getAll();

        assertThrows(UnsupportedOperationException.class,
                () -> names.add("custom"));
    }
}
