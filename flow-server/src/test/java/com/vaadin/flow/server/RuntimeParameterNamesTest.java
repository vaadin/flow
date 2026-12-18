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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeParameterNamesTest {

    @Test
    void getAll_containsRuntimeParametersIncludingDeprecatedOnes() {
        List<String> names = RuntimeParameterNames.getAll();

        assertTrue(names
                .contains(InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL));
        assertTrue(names.contains(InitParameters.URL_SAFE_SCHEMES_LEGACY),
                "A deprecated parameter that is still read must be listed");
    }

    @Test
    @SuppressWarnings("removal")
    void getAll_skipsNamesThatAreNotReadAtRuntime() throws Exception {
        List<String> names = RuntimeParameterNames.getAll();

        for (Field field : BuildTimeProperties.class.getFields()) {
            String name = (String) field.get(null);
            assertFalse(names.contains(name),
                    "Build-time property '" + name + "' must not be listed");
        }
        assertFalse(names.contains(InitParameters.COMPRESS_BUNDLE));
        assertFalse(names.contains(InitParameters.SERVLET_PARAMETER_JSBUNDLE));
        assertFalse(names
                .contains(InitParameters.SERVLET_PARAMETER_STATISTICS_JSON));
        assertFalse(
                names.contains(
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
