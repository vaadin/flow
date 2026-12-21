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
import java.util.function.Function;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/**
 * Names of the properties that configure how the application is built, and the
 * rules for build-time properties that the runtime must not change.
 * <p>
 * Only the Flow build tools read the properties named by the constants of this
 * class, and only while they build the application. Setting them at runtime has
 * no effect. Runtime configuration parameters are in {@link InitParameters}.
 * <p>
 * Some {@link InitParameters} are decided by the build, which writes them to
 * the build info file, and the runtime must use the value from the build.
 * {@link #check(Map, Function)} handles a runtime value of such a property.
 * {@link RuntimeOverride} lists the rules.
 * <p>
 * Only add name constants here for properties that the runtime never reads.
 * {@link RuntimeParameterNames} leaves these names out, so integrations such as
 * Spring do not read them from their own configuration. Names that both the
 * build tools and the runtime read, such as {@code node.version}, stay in
 * {@link InitParameters}.
 * <p>
 * Only add names here that the runtime never reads.
 * {@link RuntimeParameterNames} leaves these names out, so integrations such as
 * Spring do not read them from their own configuration. Names that both the
 * build tools and the runtime read, such as {@code node.version}, stay in
 * {@link InitParameters}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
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
     * What happens when a build-time property that the runtime must not change
     * is also set at runtime.
     * <p>
     * A runtime value can come from a system property, a servlet or context
     * parameter, or the configuration of an integration such as Spring.
     */
    public enum RuntimeOverride {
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
         * Any runtime value stops the startup, also when there is no build
         * value or when it is the same as the build value. Use it for a
         * property whose runtime value most likely comes from an outdated
         * configuration.
         */
        FORBID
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

    private static final Map<String, RuntimeOverride> RUNTIME_OVERRIDES = Map
            .of(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE,
                    RuntimeOverride.IGNORE);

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
    public static boolean isDecidedByBuild(String name) {
        return RUNTIME_OVERRIDES.containsKey(name);
    }

    /**
     * Gets the build values of the properties that the runtime must not change.
     *
     * @param buildInfoParameters
     *            the configuration parameters read from the build info file,
     *            not {@code null}
     * @return the build values, not {@code null}
     */
    public static BuildValues getBuildValues(
            Map<String, String> buildInfoParameters) {
        Map<String, String> values = new HashMap<>();
        RUNTIME_OVERRIDES.keySet().forEach(name -> {
            String value = buildInfoParameters.get(name);
            if (value != null) {
                values.put(name, value);
            }
        });
        return new BuildValues(values);
    }

    /**
     * Checks the runtime values of the properties that the runtime must not
     * change against their build values, and gets the value to use for each of
     * them.
     * <p>
     * The value to use is the build value when there is one, and the runtime
     * value otherwise. A property with neither value is not in the result. Two
     * values are the same when they differ only in case or surrounding white
     * space. An empty value is the same as {@code true}, like a boolean system
     * property given without a value.
     *
     * @param buildValues
     *            the build values by property name, not {@code null}
     * @param runtimeValues
     *            returns the value set at runtime for a property name, or
     *            {@code null} when it is not set, not {@code null}
     * @return the value to use by property name, not {@code null}
     * @throws IllegalStateException
     *             if a runtime value is not allowed, see
     *             {@link RuntimeOverride}
     */
    public static Map<String, String> check(Map<String, String> buildValues,
            Function<String, @Nullable String> runtimeValues) {
        return check(RUNTIME_OVERRIDES, buildValues, runtimeValues);
    }

    static Map<String, String> check(
            Map<String, RuntimeOverride> runtimeOverrides,
            Map<String, String> buildValues,
            Function<String, @Nullable String> runtimeValues) {
        Map<String, String> result = new HashMap<>();
        runtimeOverrides.forEach((name, override) -> {
            String buildValue = buildValues.get(name);
            String runtimeValue = runtimeValues.apply(name);
            if (runtimeValue == null) {
                if (buildValue != null) {
                    result.put(name, buildValue);
                }
                return;
            }
            if (override == RuntimeOverride.FORBID) {
                throw new IllegalStateException(String.format(
                        "The '%s' property cannot be set at runtime. "
                                + "Set it in the build configuration instead, "
                                + "and remove it from the runtime configuration.",
                        name));
            }
            if (buildValue == null) {
                result.put(name, runtimeValue);
                return;
            }
            if (!isSameValue(buildValue, runtimeValue)) {
                String message = String.format(
                        "The '%s' property is set to '%s' at runtime, "
                                + "but the application was built with '%s'. "
                                + "Set it in the build configuration instead, "
                                + "and remove it from the runtime configuration.",
                        name, runtimeValue, buildValue);
                if (override == RuntimeOverride.REJECT) {
                    throw new IllegalStateException(message);
                }
                LoggerFactory.getLogger(BuildTimeProperties.class)
                        .error("{} The runtime value is ignored.", message);
            }
            result.put(name, buildValue);
        });
        return result;
    }

    private static boolean isSameValue(String buildValue, String runtimeValue) {
        return normalize(buildValue).equals(normalize(runtimeValue));
    }

    private static String normalize(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? "true" : trimmed.toLowerCase(Locale.ENGLISH);
    }
}
