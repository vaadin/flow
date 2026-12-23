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

import java.io.Serializable;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/**
 * Names of the properties that configure how the application is built, and the
 * rules for build-time properties that the runtime must not change.
 * <p>
 * The Flow build tools read the properties named by the constants of this class
 * while they build the application. Runtime configuration parameters are in
 * {@link InitParameters}.
 * <p>
 * Some properties are decided by the build, which writes them to the build info
 * file, and the runtime must use the value from the build: the
 * {@link InitParameters#SERVLET_PARAMETER_PRODUCTION_MODE} parameter and the
 * {@link #CONTENT_SECURITY_POLICY} build setting. {@link #check(Map, Function)}
 * handles a runtime value of such a property.
 * <p>
 * Only add name constants here for properties that the runtime never reads from
 * its own configuration: properties that only the build tools read, and build
 * settings that the runtime only reads from the build info file, such as
 * {@link #CONTENT_SECURITY_POLICY}. {@link RuntimeParameterNames} leaves the
 * names of this class out, so integrations such as Spring do not read them from
 * their own configuration. Names that both the build tools and the runtime
 * read, such as {@code node.version}, stay in {@link InitParameters}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 25.5
 */
@NullMarked
public final class BuildTimeProperties implements Serializable {

    /**
     * Property name for enabling a CI build for npm or pnpm. The install then
     * uses the existing lock file without updating it.
     */
    public static final String CI_BUILD = "vaadin.ci.build";

    /**
     * Property name for skipping the rebuild of the development bundle.
     */
    public static final String SKIP_DEV_BUNDLE_REBUILD = "vaadin.skip.dev.bundle";

    /**
     * Property name for forcing a build of the production bundle, even when a
     * default production bundle could be used.
     */
    public static final String FORCE_PRODUCTION_BUILD = "vaadin.force.production.build";

    /**
     * Property name for building the application with a commercial banner,
     * shown when commercial components are used without a valid license key.
     * The system property name is this value with the {@code vaadin.} prefix.
     */
    public static final String COMMERCIAL_WITH_BANNER = "commercialWithBanner";

    /**
     * Property name for cleaning the generated frontend files after the
     * frontend build.
     */
    public static final String CLEAN_BUILD_FRONTEND_FILES = "vaadin.clean.build.frontend.files";

    /**
     * Name of the build setting for the Content Security Policy mode of the
     * application: {@code off} (the default), {@code warn} or {@code strict},
     * see {@link ContentSecurityPolicyMode}. The system property name for the
     * Maven and Gradle builds is this value with the {@code vaadin.} prefix.
     * The production build writes the mode to the build info file, and the
     * application runs with it in production mode.
     * <p>
     * The runtime does not use a value from its own configuration. In
     * production mode, a value that differs from the build value stops the
     * startup. In development mode, or without a build value, the value is
     * ignored and a warning is logged.
     * {@link InitParameters#CONTENT_SECURITY_POLICY_OVERRIDE} changes the mode
     * at runtime.
     */
    public static final String CONTENT_SECURITY_POLICY = "contentSecurityPolicy";

    /**
     * What happens when a build-time property that the runtime must not change
     * is also set at runtime.
     * <p>
     * A runtime value can come from a system property, a servlet or context
     * parameter, or the configuration of an integration such as Spring.
     */
    enum RuntimeOverride {
        /**
         * A runtime value that differs from the build value is ignored: the
         * build value is used, and an error is logged. Without a build value,
         * the runtime value is used.
         */
        IGNORE,
        /**
         * A runtime value that differs from the build value stops the startup.
         * Without a build value, the runtime value is used.
         */
        REJECT,
        /**
         * The runtime value is never used: it can only be a copy of the build
         * value. In production mode, a runtime value that differs from the
         * build value stops the startup. In development mode, or without a
         * build value, the runtime value is ignored and a warning is logged.
         */
        COPY_ONLY
    }

    /**
     * The rule for a build-time property that the runtime must not change.
     *
     * @param override
     *            what happens to a runtime value, not {@code null}
     * @param advice
     *            what to do instead of setting the property at runtime, used in
     *            the messages, not {@code null}
     */
    // The nested type has no @NullMarked of its own: the analysis reports
    // every nested type of a @NullMarked class as redundantly annotated
    @SuppressWarnings("java:S6665")
    record RuntimeRule(RuntimeOverride override,
            String advice) implements Serializable {

        /**
         * Creates a rule whose messages advise to set the property in the build
         * configuration.
         */
        static RuntimeRule of(RuntimeOverride override) {
            return new RuntimeRule(override, DEFAULT_ADVICE);
        }
    }

    /**
     * The build values of the build-time properties that the runtime must not
     * change, as read from the build info file of the application. Stored as a
     * {@link VaadinContext} attribute, so that each servlet can compare its own
     * runtime values with them.
     *
     * @param values
     *            the build values by property name, not {@code null}
     */
    public record BuildValues(
            Map<String, String> values) implements Serializable {

        /**
         * Creates the build values.
         *
         * @param values
         *            the build values by property name, not {@code null}
         */
        public BuildValues {
            values = Map.copyOf(values);
        }
    }

    private static final String DEFAULT_ADVICE = "Set it in the build "
            + "configuration instead, and remove it from the runtime configuration.";

    // The rules compare values as booleans or enum constants, see check()
    private static final Map<String, RuntimeRule> RUNTIME_RULES = Map.of(
            InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE,
            RuntimeRule.of(RuntimeOverride.IGNORE), CONTENT_SECURITY_POLICY,
            new RuntimeRule(RuntimeOverride.COPY_ONLY,
                    "Set the Content Security Policy mode with the '"
                            + CONTENT_SECURITY_POLICY
                            + "' setting of the Vaadin Maven or Gradle plugin, "
                            + "or the 'vaadin.build.content-security-policy' "
                            + "property of a Quarkus build. To change the mode "
                            + "at runtime, use '"
                            + InitParameters.CONTENT_SECURITY_POLICY_OVERRIDE
                            + "'. Remove '" + CONTENT_SECURITY_POLICY
                            + "' from the runtime configuration."));

    private BuildTimeProperties() {
        // Only static members
    }

    /**
     * Checks whether the runtime must not change the given property, because
     * the build decides its value.
     *
     * @param name
     *            the property name, without the {@code vaadin.} prefix
     * @return {@code true} if the build decides the value of the property
     */
    static boolean isDecidedByBuild(String name) {
        return RUNTIME_RULES.containsKey(name);
    }

    /**
     * Gets the names of the properties whose value the build decides.
     *
     * @return the property names, without the {@code vaadin.} prefix, not
     *         {@code null}
     */
    static Set<String> getNamesDecidedByBuild() {
        return RUNTIME_RULES.keySet();
    }

    /**
     * Gets the build values of the properties that the runtime must not change.
     *
     * @param buildInfo
     *            the configuration parameters read from the build info file,
     *            not {@code null}
     * @return the build values, not {@code null}
     */
    public static BuildValues getBuildValues(Map<String, String> buildInfo) {
        Map<String, String> values = new HashMap<>();
        RUNTIME_RULES.keySet().forEach(name -> {
            String value = buildInfo.get(name);
            if (value != null) {
                values.put(name, value);
            }
        });
        return new BuildValues(values);
    }

    /**
     * Gets the value set at runtime for a property: the system property if it
     * is set, else the parameter with the given name, else the parameter with
     * the name in lower case.
     *
     * @param systemProperty
     *            the value of the system property, or {@code null} if it is not
     *            set
     * @param parameters
     *            returns the value of a parameter, or {@code null} if it is not
     *            set, not {@code null}
     * @param name
     *            the property name, not {@code null}
     * @return the value set at runtime, or {@code null} if it is not set
     */
    public static @Nullable String getRuntimeValue(
            @Nullable String systemProperty,
            Function<String, @Nullable String> parameters, String name) {
        if (systemProperty != null) {
            return systemProperty;
        }
        String value = parameters.apply(name);
        return value != null ? value
                : parameters.apply(name.toLowerCase(Locale.ENGLISH));
    }

    /**
     * Checks the runtime values of the properties that the runtime must not
     * change against their build values, and gets the value to use for each of
     * them.
     * <p>
     * The value to use is the build value when there is one. Without a build
     * value, it is the runtime value, except for
     * {@link #CONTENT_SECURITY_POLICY}, whose runtime value is never used. A
     * property without a value to use is not in the result. Depending on the
     * property, a runtime value that differs from the build value is logged as
     * an error and the build value is used, or the startup stops. For
     * {@link #CONTENT_SECURITY_POLICY}, the startup stops only in production
     * mode; in development mode, or without a build value, a runtime value is
     * logged as a warning.
     * <p>
     * The properties have boolean or enum values. So two values are the same
     * when they differ only in case or surrounding white space, and an empty
     * value is the same as {@code true}, like a boolean system property given
     * without a value.
     *
     * @param buildInfo
     *            the configuration parameters read from the build info file,
     *            not {@code null}
     * @param runtimeValues
     *            returns the value set at runtime for a property name, or
     *            {@code null} when it is not set, not {@code null}
     * @return the value to use by property name, not {@code null}
     * @throws IllegalStateException
     *             if a runtime value is not allowed for the property
     */
    public static Map<String, String> check(Map<String, String> buildInfo,
            Function<String, @Nullable String> runtimeValues) {
        return check(RUNTIME_RULES, buildInfo, runtimeValues, true);
    }

    /**
     * Gets the value to use for each property that the runtime must not change,
     * like {@link #check(Map, Function)}, but without logging or throwing when
     * a runtime value is not allowed. Use it for a configuration that is only
     * inspected. The configuration that is used is checked separately with
     * {@link #check(Map, Function)}.
     *
     * @param buildInfo
     *            the configuration parameters read from the build info file,
     *            not {@code null}
     * @param runtimeValues
     *            returns the value set at runtime for a property name, or
     *            {@code null} when it is not set, not {@code null}
     * @return the value to use by property name, not {@code null}
     */
    static Map<String, String> resolve(Map<String, String> buildInfo,
            Function<String, @Nullable String> runtimeValues) {
        return check(RUNTIME_RULES, buildInfo, runtimeValues, false);
    }

    static Map<String, String> check(Map<String, RuntimeRule> rules,
            Map<String, String> buildInfo,
            Function<String, @Nullable String> runtimeValues, boolean report) {
        boolean productionMode = isProductionMode(buildInfo, runtimeValues);
        Map<String, String> result = new HashMap<>();
        rules.forEach((name, rule) -> {
            String buildValue = buildInfo.get(name);
            String runtimeValue = runtimeValues.apply(name);
            String advice = rule.advice();
            if (runtimeValue == null) {
                if (buildValue != null) {
                    result.put(name, buildValue);
                }
                return;
            }
            if (rule.override() == RuntimeOverride.COPY_ONLY
                    && (buildValue == null || !productionMode)) {
                if (report) {
                    LoggerFactory.getLogger(BuildTimeProperties.class).warn(
                            "The '{}' property is set to {} at runtime, which "
                                    + "has no effect {}. {}",
                            name, describe(runtimeValue),
                            productionMode ? "without a value in the build"
                                    : "in development mode",
                            advice);
                }
                if (buildValue != null) {
                    result.put(name, buildValue);
                }
                return;
            }
            if (buildValue == null) {
                result.put(name, runtimeValue);
                return;
            }
            if (report && !isSameValue(buildValue, runtimeValue)) {
                String message = String.format(
                        "The '%s' property is set to %s at runtime, "
                                + "but the application was built with '%s'. %s",
                        name, describe(runtimeValue), buildValue, advice);
                if (rule.override() == RuntimeOverride.IGNORE) {
                    LoggerFactory.getLogger(BuildTimeProperties.class)
                            .error("{} The runtime value is ignored.", message);
                } else {
                    throw new IllegalStateException(message);
                }
            }
            result.put(name, buildValue);
        });
        return result;
    }

    private static boolean isProductionMode(Map<String, String> buildInfo,
            Function<String, @Nullable String> runtimeValues) {
        String name = InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE;
        String value = buildInfo.get(name);
        if (value == null) {
            value = runtimeValues.apply(name);
        }
        return value != null && normalize(value).equals("true");
    }

    /**
     * Gets the Content Security Policy mode that the application runs with.
     * <p>
     * In production mode, the mode is the one the application was built with,
     * see {@link #CONTENT_SECURITY_POLICY}. The
     * {@link InitParameters#CONTENT_SECURITY_POLICY_OVERRIDE} property can
     * change it at runtime, as far as the build mode allows:
     * <ul>
     * <li>built with {@code off}: only {@code off}</li>
     * <li>built with {@code warn}: any mode</li>
     * <li>built with {@code strict}: only {@code strict}</li>
     * </ul>
     * Without a build value, the override sets the mode. Development mode
     * ignores the build value. Without an override, the mode is the build value
     * in production mode, and {@code off} otherwise.
     *
     * @param configuration
     *            the configuration to read the values from, not {@code null}
     * @return the Content Security Policy mode, not {@code null}
     * @throws IllegalArgumentException
     *             if a value is not a Content Security Policy mode
     * @throws IllegalStateException
     *             if the build value does not allow the override
     */
    public static ContentSecurityPolicyMode getContentSecurityPolicyMode(
            AbstractConfiguration configuration) {
        ContentSecurityPolicyMode override = readMode(configuration,
                InitParameters.CONTENT_SECURITY_POLICY_OVERRIDE);
        ContentSecurityPolicyMode built = configuration.isProductionMode()
                ? readMode(configuration, CONTENT_SECURITY_POLICY)
                : null;
        if (built == null) {
            return override != null ? override : ContentSecurityPolicyMode.OFF;
        }
        if (override == null || override == built
                || built == ContentSecurityPolicyMode.WARN) {
            return override != null ? override : built;
        }
        throw new IllegalStateException(String.format(
                "The '%s' property is '%s', but the application was built "
                        + "with the Content Security Policy mode '%s', "
                        + "which allows only '%s' at runtime. "
                        + "Build the application with the mode 'warn' to "
                        + "choose the mode at runtime, or remove the property.",
                InitParameters.CONTENT_SECURITY_POLICY_OVERRIDE,
                toValue(override), toValue(built), toValue(built)));
    }

    private static @Nullable ContentSecurityPolicyMode readMode(
            AbstractConfiguration configuration, String name) {
        String value = configuration.getStringProperty(name, null);
        return value == null ? null
                : DefaultDeploymentConfiguration.parseEnum(
                        ContentSecurityPolicyMode.class, name, value);
    }

    private static String toValue(ContentSecurityPolicyMode mode) {
        return mode.name().toLowerCase(Locale.ENGLISH);
    }

    private static String describe(String runtimeValue) {
        if (runtimeValue.isBlank()) {
            return "an empty value, which means 'true',";
        }
        return "'" + runtimeValue + "'";
    }

    private static boolean isSameValue(String buildValue, String runtimeValue) {
        return normalize(buildValue).equals(normalize(runtimeValue));
    }

    private static String normalize(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? "true" : trimmed.toLowerCase(Locale.ENGLISH);
    }
}
