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

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.server.BuildTimeProperties.RuntimeOverride;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class BuildTimePropertiesTest {

    private static final String NAME = "someProperty";

    @Test
    void check_ignore_differentRuntimeValue_buildValueIsUsedAndErrorLogged() {
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            assertEquals(Map.of(NAME, "build"),
                    check(RuntimeOverride.IGNORE, "build", "runtime"));
            assertEquals(Map.of(NAME, "build"),
                    check(RuntimeOverride.IGNORE, "build", "BUILD"));
        }
        verify(logger).error("{} The runtime value is ignored.",
                "The 'someProperty' property is set to 'runtime' at runtime, "
                        + "but the application was built with 'build'. Set it "
                        + "in the build configuration instead, and remove it "
                        + "from the runtime configuration.");
        verifyNoMoreInteractions(logger);
    }

    @Test
    void check_noBuildValue_runtimeValueIsUsed() {
        assertEquals(Map.of(NAME, "runtime"),
                check(RuntimeOverride.IGNORE, null, "runtime"));
        assertEquals(Map.of(NAME, "runtime"),
                check(RuntimeOverride.REJECT, null, "runtime"));
        assertEquals(Map.of(), check(RuntimeOverride.IGNORE, null, null));
    }

    @Test
    void check_reject_differentRuntimeValue_throws() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> check(RuntimeOverride.REJECT, "build", "runtime"));
        assertEquals("The 'someProperty' property is set to 'runtime' at "
                + "runtime, but the application was built with 'build'. "
                + "Set it in the build configuration instead, and remove it "
                + "from the runtime configuration.", exception.getMessage());
    }

    @Test
    void check_reject_sameValueInOtherForm_buildValueIsUsed() {
        assertEquals(Map.of(NAME, "true"),
                check(RuntimeOverride.REJECT, "true", " TRUE "));
        assertEquals(Map.of(NAME, "true"),
                check(RuntimeOverride.REJECT, "true", ""));
    }

    @Test
    void check_forbid_anyRuntimeValue_throws() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> check(RuntimeOverride.FORBID, "build", "build"));
        assertEquals("The 'someProperty' property cannot be set at runtime. "
                + "Set it in the build configuration instead, and remove it "
                + "from the runtime configuration.", exception.getMessage());
        assertThrows(IllegalStateException.class,
                () -> check(RuntimeOverride.FORBID, null, "runtime"));
    }

    @Test
    void check_forbid_noRuntimeValue_buildValueIsUsed() {
        assertEquals(Map.of(NAME, "build"),
                check(RuntimeOverride.FORBID, "build", null));
    }

    private static Map<String, String> check(RuntimeOverride override,
            String buildValue, String runtimeValue) {
        Map<String, String> buildValues = buildValue == null ? Map.of()
                : Map.of(NAME, buildValue);
        return BuildTimeProperties.check(Map.of(NAME, override), buildValues,
                name -> NAME.equals(name) ? runtimeValue : null);
    }
}
