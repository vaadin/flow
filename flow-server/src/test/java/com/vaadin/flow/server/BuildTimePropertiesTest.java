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

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.server.BuildTimeProperties.RuntimeOverride;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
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
        verify(logger).error(eq("{} The runtime value is ignored."),
                argThat((String message) -> message.contains(NAME)
                        && message.contains("'runtime'")
                        && message.contains("'build'")));
        verifyNoMoreInteractions(logger);
    }

    @Test
    void check_ignore_emptyRuntimeValue_messageSaysItMeansTrue() {
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            assertEquals(Map.of(NAME, "false"),
                    check(RuntimeOverride.IGNORE, "false", ""));
        }
        verify(logger).error(eq("{} The runtime value is ignored."),
                argThat((String message) -> message
                        .contains("an empty value, which means 'true'")));
    }

    @Test
    void check_notReporting_rejectedRuntimeValue_buildValueIsUsedWithoutReporting() {
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            assertEquals(Map.of(NAME, "build"),
                    BuildTimeProperties.check(
                            Map.of(NAME, RuntimeOverride.REJECT),
                            Map.of(NAME, "build"), name -> "runtime", false));
        }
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
        assertMessageContains(exception.getMessage(), "'runtime'", "'build'");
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
        assertMessageContains(exception.getMessage(),
                "cannot be set at runtime");
        assertThrows(IllegalStateException.class,
                () -> check(RuntimeOverride.FORBID, null, "runtime"));
    }

    @Test
    void check_forbid_noRuntimeValue_buildValueIsUsed() {
        assertEquals(Map.of(NAME, "build"),
                check(RuntimeOverride.FORBID, "build", null));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = { "system, param, lower, system",
            "null, param, lower, param", "null, null, lower, lower",
            "null, null, null, null" })
    void getRuntimeValue_systemPropertyThenParameterThenLowerCaseParameter(
            String systemProperty, String parameter, String lowerCaseParameter,
            String expected) {
        Map<String, String> parameters = new HashMap<>();
        parameters.put(NAME, parameter);
        parameters.put(NAME.toLowerCase(Locale.ENGLISH), lowerCaseParameter);

        assertEquals(expected, BuildTimeProperties
                .getRuntimeValue(systemProperty, parameters::get, NAME));
    }

    private static void assertMessageContains(String message, String... parts) {
        assertTrue(message.contains("'" + NAME + "'"), message);
        for (String part : parts) {
            assertTrue(message.contains(part), message);
        }
    }

    private static Map<String, String> check(RuntimeOverride override,
            String buildValue, String runtimeValue) {
        Map<String, String> buildInfo = buildValue == null ? Map.of()
                : Map.of(NAME, buildValue);
        return BuildTimeProperties.check(Map.of(NAME, override), buildInfo,
                name -> NAME.equals(name) ? runtimeValue : null, true);
    }
}
