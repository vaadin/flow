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
import com.vaadin.flow.server.BuildTimeProperties.RuntimeRule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class BuildTimePropertiesTest {

    private static final String NAME = "someProperty";

    private static final String PRODUCTION_MODE = InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE;

    private static final String ADVICE = "Use the other property.";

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
                            Map.of(NAME,
                                    RuntimeRule.of(RuntimeOverride.REJECT)),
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
    void check_copyOnly_productionMode_differentRuntimeValue_throwsWithAdvice() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> checkCopyOnly(true, "strict", "off"));
        assertMessageContains(exception.getMessage(), "'off'", "'strict'",
                ADVICE);
    }

    @Test
    void check_copyOnly_productionMode_sameRuntimeValue_buildValueIsUsed() {
        assertEquals(Map.of(NAME, "strict", PRODUCTION_MODE, "true"),
                checkCopyOnly(true, "strict", " STRICT "));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "false, strict, 'in development mode'",
            "false, null, 'in development mode'",
            "true, null, 'without a value in the build'" })
    void check_copyOnly_noProductionBuildValue_runtimeValueIsIgnoredWithWarning(
            boolean productionMode, String buildValue, String reason) {
        Logger logger = mock(Logger.class);
        Map<String, String> result;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            result = checkCopyOnly(productionMode, buildValue, "off");
        }
        assertEquals(buildValue, result.get(NAME));
        verify(logger).warn(
                argThat((String format) -> format.contains("has no effect {}")),
                eq(NAME), eq("'off'"), eq(reason), eq(ADVICE));
        verifyNoMoreInteractions(logger);
    }

    @Test
    void check_copyOnly_notReporting_runtimeValueIsIgnoredWithoutReporting() {
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);

            assertEquals(Map.of(PRODUCTION_MODE, "false"),
                    BuildTimeProperties.check(copyOnlyRules(),
                            Map.of(PRODUCTION_MODE, "false"),
                            name -> NAME.equals(name) ? "off" : null, false));
        }
        verifyNoMoreInteractions(logger);
    }

    @Test
    void check_contentSecurityPolicy_differentRuntimeValue_namesOverride() {
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> BuildTimeProperties.check(Map.of(PRODUCTION_MODE, "true",
                        BuildTimeProperties.CONTENT_SECURITY_POLICY, "strict"),
                        name -> BuildTimeProperties.CONTENT_SECURITY_POLICY
                                .equals(name) ? "off" : null));
        assertTrue(exception.getMessage().contains(
                "'" + InitParameters.CONTENT_SECURITY_POLICY_OVERRIDE + "'"),
                exception.getMessage());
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

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            // Development mode ignores the build value
            "false, strict, null, OFF", "false, off, Strict, STRICT",
            // Without a build value, the override sets the mode
            "true, null, null, OFF", "true, null, warn, WARN",
            // Without an override, the build value is used
            "true, strict, null, STRICT", "true, WARN, null, WARN",
            // The override may repeat the build value
            "true, off, OFF, OFF", "true, strict, strict, STRICT",
            // A build with warn allows any mode
            "true, warn, off, OFF", "true, warn, strict, STRICT" })
    void getContentSecurityPolicyMode_allowedValues(boolean productionMode,
            String buildValue, String override,
            ContentSecurityPolicyMode expected) {
        assertEquals(expected, BuildTimeProperties.getContentSecurityPolicyMode(
                configuration(productionMode, buildValue, override)));
    }

    @ParameterizedTest
    @CsvSource({ "off, warn", "off, strict", "strict, off", "strict, warn" })
    void getContentSecurityPolicyMode_overrideNotAllowedByBuild_throws(
            String buildValue, String override) {
        AbstractConfiguration configuration = configuration(true, buildValue,
                override);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class, () -> BuildTimeProperties
                        .getContentSecurityPolicyMode(configuration));
        assertTrue(exception.getMessage().contains(
                "'" + InitParameters.CONTENT_SECURITY_POLICY_OVERRIDE + "'"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("'" + override + "'"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("'" + buildValue + "'"),
                exception.getMessage());
    }

    @Test
    void getContentSecurityPolicyMode_unknownBuildValue_throws() {
        AbstractConfiguration configuration = configuration(true, "stirct",
                null);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> BuildTimeProperties
                        .getContentSecurityPolicyMode(configuration));
        assertTrue(exception.getMessage().contains("'stirct'"),
                exception.getMessage());
        assertTrue(
                exception.getMessage().contains("'"
                        + BuildTimeProperties.CONTENT_SECURITY_POLICY + "'"),
                exception.getMessage());
    }

    private static AbstractConfiguration configuration(boolean productionMode,
            String buildValue, String override) {
        AbstractConfiguration configuration = mock(AbstractConfiguration.class);
        when(configuration.isProductionMode()).thenReturn(productionMode);
        when(configuration.getStringProperty(
                BuildTimeProperties.CONTENT_SECURITY_POLICY, null))
                .thenReturn(buildValue);
        when(configuration.getStringProperty(
                InitParameters.CONTENT_SECURITY_POLICY_OVERRIDE, null))
                .thenReturn(override);
        return configuration;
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
        return BuildTimeProperties.check(Map.of(NAME, RuntimeRule.of(override)),
                buildInfo, name -> NAME.equals(name) ? runtimeValue : null,
                true);
    }

    private static Map<String, String> checkCopyOnly(boolean productionMode,
            String buildValue, String runtimeValue) {
        Map<String, String> buildInfo = new HashMap<>();
        buildInfo.put(PRODUCTION_MODE, String.valueOf(productionMode));
        if (buildValue != null) {
            buildInfo.put(NAME, buildValue);
        }
        return BuildTimeProperties.check(copyOnlyRules(), buildInfo,
                name -> NAME.equals(name) ? runtimeValue : null, true);
    }

    private static Map<String, RuntimeRule> copyOnlyRules() {
        return Map.of(NAME, new RuntimeRule(RuntimeOverride.COPY_ONLY, ADVICE),
                PRODUCTION_MODE, RuntimeRule.of(RuntimeOverride.IGNORE));
    }
}
