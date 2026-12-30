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
package com.vaadin.flow.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.AbstractConfiguration;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.VaadinService;

/**
 * Utility class for bundle operations.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.1
 */
public final class BundleUtils {

    /**
     * The key of the stats.json entry that lists the identifiers of the
     * functions the bundle registers for JavaScript definitions, event data and
     * event filters.
     * 
     * @since 25.4
     */
    public static final String JS_DEFINITION_FUNCTION_IDS_STATS_KEY = "jsDefinitionFunctionIds";

    /**
     * The classes that {@link #checkJsFunctionsBundled(Class, Supplier)} has
     * checked, so that each is reported once rather than on every use.
     */
    private static final Set<String> checkedJsFunctionDeclarers = ConcurrentHashMap
            .newKeySet();

    /**
     * The function identifiers listed in {@link #cachedStatsJson}, read from it
     * once.
     */
    private static final AtomicReference<@Nullable BundledJsFunctionIds> cachedJsFunctionIds = new AtomicReference<>();

    /**
     * What the bundle of each application in development mode registers, read
     * once per configuration, as it is looked up for every call that is sent.
     * An application that restarts, and may have rebuilt its bundle, gets a new
     * configuration. Weak, so that a stopped application is not kept.
     */
    private static final Map<AbstractConfiguration, DevBundleJsFunctionIds> devBundleJsFunctionIds = Collections
            .synchronizedMap(new WeakHashMap<>());

    private static final String MISSING_JS_FUNCTIONS_MESSAGE = "{} declares"
            + " JavaScript that was not included when creating the production"
            + " bundle, so using it fails. Check that a class the application"
            + " uses refers to {} and that it is not used only through"
            + " reflection. If needed add a @Uses({}.class) to a class that"
            + " the application uses.";

    private BundleUtils() {
        // Util methods only
    }

    /**
     * Cached stats.json content to avoid repeated file I/O and parsing.
     * Volatile ensures visibility across threads. The stats.json is a classpath
     * resource that cannot change at runtime, making it safe to cache
     * indefinitely.
     */
    private static volatile ObjectNode cachedStatsJson = null;

    /**
     * Loads stats.json from the classpath (from the production bundle) and
     * returns the "bundleImports" part of it.
     *
     * @return the bundle imports as a set
     */
    public static Set<String> loadBundleImports() {
        JsonNode statsJson = loadStatsJson();
        if (!statsJson.has("bundleImports")) {
            return null;
        }

        Set<String> bundledImports = new HashSet<>();
        JsonNode bundleImports = statsJson.get("bundleImports");
        for (int i = 0; i < bundleImports.size(); i++) {
            String jsImport = bundleImports.get(i).textValue();
            bundledImports.add(jsImport);
            bundledImports.add(jsImport.replace("/theme/lumo/", "/src/"));
            bundledImports.add(jsImport.replace("/theme/material/", "/src/"));
            bundledImports.add(jsImport.replaceFirst(
                    "^Frontend/generated/jar-resources/theme/(lumo|material)/",
                    "./src/"));
            bundledImports.add(jsImport
                    .replaceFirst("^Frontend/generated/jar-resources/", "./"));
            bundledImports.add(jsImport
                    .replaceFirst("^Frontend/generated/jar-resources/", ""));
            bundledImports.add(jsImport.replaceFirst("^Frontend/", "./"));
            bundledImports.add(jsImport.replaceFirst("^Frontend/", ""));
        }
        return Collections.unmodifiableSet(bundledImports);
    }

    /**
     * Loads stats.json from the classpath (from the production bundle). The
     * result is cached after first load since stats.json is immutable at
     * runtime.
     *
     * @return the stats json as a json object
     */
    static ObjectNode loadStatsJson() {
        ObjectNode cached = cachedStatsJson;
        if (cached != null) {
            return cached;
        }

        try (InputStream stats = BundleUtils.class.getClassLoader()
                .getResourceAsStream("META-INF/VAADIN/config/stats.json")) {
            if (stats == null) {
                cached = JacksonUtils.createObjectNode();
            } else {
                try {
                    cached = JacksonUtils
                            .readTree(StringUtil.toUTF8String(stats));
                } catch (IOException e) {
                    getLogger().warn(
                            "Unable to parse META-INF/VAADIN/config/stats.json",
                            e);
                    cached = JacksonUtils.createObjectNode();
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        cachedStatsJson = cached;
        return cached;
    }

    /**
     * Gets the id for a chunk defined by the given class.
     *
     * @param componentClass
     *            the class
     * @return an identifier for the component class that does not reveal the
     *         name of the component class
     */
    public static String getChunkId(Class<? extends Component> componentClass) {
        return getChunkId(componentClass.getName());
    }

    /**
     * Gets the id for a chunk defined by the given class.
     *
     * @param className
     *            the name of the class
     * @return an identifier for the component class that does not reveal the
     *         name of the component class
     */
    public static String getChunkId(String className) {
        return StringUtil.getHash(className, StandardCharsets.UTF_8);
    }

    /**
     * Calculates a hash for bundle JavaScript chunk containing given string
     * lines.
     *
     * @param chunkLines
     *            content of the chunk, collection of string lines
     * @return chunk's hash
     */
    public static String getChunkHash(List<String> chunkLines) {
        List<String> sortedChunkLines = new ArrayList<>(chunkLines);
        Collections.sort(sortedChunkLines);
        return StringUtil.getHash(String.join(";", sortedChunkLines),
                StandardCharsets.UTF_8);
    }

    /**
     * Returns whether the application uses pre-compiled production bundle or a
     * custom bundle.
     *
     * @return <code>true</code> in case of pre-compiled bundle,
     *         <code>false</code> otherwise
     */
    public static boolean isPreCompiledProductionBundle() {
        JsonNode stats = loadStatsJson();
        return stats.has("pre-compiled");
    }

    /**
     * Logs an error when the production bundle does not carry a function that
     * the given class declares JavaScript for, the way a missing
     * {@code @JsModule} of a component is reported. The browser can not run
     * such a function, and in production mode it does not log why, so the
     * server says which class is missing and how to get it into the bundle.
     * <p>
     * Checks a class once, and only in production mode with a bundle whose
     * stats list the functions it registers.
     * <p>
     * Calls that a {@code @JsStringFallback} interface stands in for are not
     * checked: the build always keeps those interfaces in the bundle, as they
     * are found by the string an add-on sends rather than through a class
     * reference, so naming them in {@code @Uses} would not help.
     *
     * @param declaringType
     *            the JavaScript definition or event type that declares the
     *            functions, not <code>null</code>
     * @param functionIds
     *            the identifiers of the functions that the class declares,
     *            asked for only when the class is checked, not
     *            <code>null</code>
     * @since 25.4
     */
    public static void checkJsFunctionsBundled(Class<?> declaringType,
            Supplier<Collection<String>> functionIds) {
        if (!isProductionMode()
                || !checkedJsFunctionDeclarers.add(declaringType.getName())
                || !lacksJsFunctions(declaringType, functionIds)) {
            return;
        }
        String name = declaringType.getSimpleName();
        getLogger().error(MISSING_JS_FUNCTIONS_MESSAGE, declaringType.getName(),
                name, name);
    }

    /**
     * Checks that the production bundle carries the functions that the given
     * class declares JavaScript for, as the Content Security Policy mode
     * requires.
     * <p>
     * With the mode {@link ContentSecurityPolicyMode#WARN WARN} or
     * {@link ContentSecurityPolicyMode#STRICT STRICT}, the browser may not
     * compile a string, so a missing function throws, as
     * {@link #requireJsFunctionsBundled(Class, Supplier)} does. With the mode
     * {@link ContentSecurityPolicyMode#OFF OFF}, a missing function is logged
     * once, as {@link #checkJsFunctionsBundled(Class, Supplier)} does, unless
     * the JavaScript can run without the bundle. The server then sends it as a
     * string instead.
     * <p>
     * Checks only in production mode with a bundle whose stats list the
     * functions it registers.
     *
     * @param declaringType
     *            the JavaScript definition or event type that declares the
     *            functions, not <code>null</code>
     * @param functionIds
     *            the identifiers of the functions that the class declares,
     *            asked for only when the class is checked, not
     *            <code>null</code>
     * @param runsWithoutBundle
     *            whether the JavaScript of the class can be sent as a string
     *            when the bundle lacks it
     * @throws IllegalStateException
     *             with the mode {@link ContentSecurityPolicyMode#WARN WARN} or
     *             {@link ContentSecurityPolicyMode#STRICT STRICT}, if the
     *             bundle lacks a function that the class declares
     * @since 25.5
     */
    public static void verifyJsFunctionsBundled(Class<?> declaringType,
            Supplier<Collection<String>> functionIds,
            boolean runsWithoutBundle) {
        DeploymentConfiguration configuration = getCurrentConfiguration();
        if (configuration == null || !configuration.isProductionMode()) {
            return;
        }
        if (configuration
                .getContentSecurityPolicyMode() != ContentSecurityPolicyMode.OFF) {
            requireJsFunctionsBundled(declaringType, functionIds);
        } else if (!runsWithoutBundle) {
            checkJsFunctionsBundled(declaringType, functionIds);
        }
    }

    /**
     * Throws when the production bundle does not carry a function that the
     * given class declares JavaScript for. The message says which class is
     * missing and how to get it into the bundle, as the error that
     * {@link #checkJsFunctionsBundled(Class, Supplier)} logs does.
     * <p>
     * Checks only in production mode with a bundle whose stats list the
     * functions it registers. Throws every time it is called for a class that
     * the bundle lacks.
     *
     * @param declaringType
     *            the JavaScript definition that declares the functions, not
     *            <code>null</code>
     * @param functionIds
     *            the identifiers of the functions that the class declares,
     *            asked for only the first time the class is checked, not
     *            <code>null</code>
     * @throws IllegalStateException
     *             if the bundle lacks a function that the class declares
     * @since 25.5
     */
    public static void requireJsFunctionsBundled(Class<?> declaringType,
            Supplier<Collection<String>> functionIds) {
        if (isProductionMode()
                && lacksJsFunctions(declaringType, functionIds)) {
            throw missingJsFunctions(declaringType);
        }
    }

    /**
     * Throws when the production bundle lacks the function with the given
     * identifier, with the message of
     * {@link #requireJsFunctionsBundled(Class, Supplier)}.
     * <p>
     * Checks only in production mode with a bundle whose stats list the
     * functions it registers.
     *
     * @param declaringType
     *            the JavaScript definition that declares the function, not
     *            <code>null</code>
     * @param functionId
     *            the identifier of the function, not <code>null</code>
     * @throws IllegalStateException
     *             if the bundle lacks the function
     * @since 25.5
     */
    public static void requireJsFunctionBundled(Class<?> declaringType,
            String functionId) {
        if (isProductionMode() && lacksJsFunction(functionId)) {
            throw missingJsFunctions(declaringType);
        }
    }

    private static IllegalStateException missingJsFunctions(
            Class<?> declaringType) {
        String name = declaringType.getSimpleName();
        return new IllegalStateException(MessageFormatter
                .arrayFormat(MISSING_JS_FUNCTIONS_MESSAGE,
                        new Object[] { declaringType.getName(), name, name })
                .getMessage());
    }

    private static boolean isProductionMode() {
        DeploymentConfiguration configuration = getCurrentConfiguration();
        return configuration != null && configuration.isProductionMode();
    }

    private static @Nullable DeploymentConfiguration getCurrentConfiguration() {
        VaadinService service = VaadinService.getCurrent();
        // A service mocked for a test may have no configuration
        return service == null ? null : service.getDeploymentConfiguration();
    }

    /**
     * Checks whether the production bundle is known to lack a function that the
     * given class declares. When the stats do not list the functions, such as
     * for a bundle built by an older version, no function can be told missing,
     * so this is <code>false</code>. The answer is kept per class for as long
     * as the stats stay the same.
     */
    private static boolean lacksJsFunctions(Class<?> declaringType,
            Supplier<Collection<String>> functionIds) {
        BundledJsFunctionIds bundled = loadBundledJsFunctionIds();
        Set<String> ids = bundled.ids();
        if (ids == null) {
            return false;
        }
        return !bundled.declarers().computeIfAbsent(declaringType.getName(),
                key -> ids.containsAll(functionIds.get()));
    }

    /**
     * Checks whether the production bundle is known to lack the function with
     * the given identifier, which the client looks up the JavaScript of a
     * {@code @JsDefinition} call by.
     * <p>
     * When the stats do not list the functions the bundle registers, such as
     * for a bundle built by an older version, no function can be told missing,
     * so this is <code>false</code>.
     *
     * @param functionId
     *            the identifier of the function, not <code>null</code>
     * @return <code>true</code> if the stats list the functions the bundle
     *         registers and the function is not among them, <code>false</code>
     *         otherwise
     * @since 25.5
     */
    public static boolean lacksJsFunction(String functionId) {
        Set<String> bundledIds = loadBundledJsFunctionIds().ids();
        return bundledIds != null && !bundledIds.contains(functionId);
    }

    /**
     * Checks whether the bundle that the browser runs is known to lack the
     * function with the given identifier, as {@link #lacksJsFunction(String)}
     * does for the production bundle. That is the production bundle in
     * production mode and the development bundle in development mode without
     * the development server. With the development server, the browser gets
     * every function from it, so no function is missing.
     *
     * @param functionId
     *            the identifier of the function, not <code>null</code>
     * @param configuration
     *            the configuration of the application, not <code>null</code>
     * @return <code>true</code> if the stats of the bundle list the functions
     *         it registers and the function is not among them,
     *         <code>false</code> otherwise
     * @since 25.5
     */
    public static boolean lacksJsFunction(String functionId,
            AbstractConfiguration configuration) {
        if (configuration.isProductionMode()) {
            return lacksJsFunction(functionId);
        }
        DevBundleJsFunctionIds cached = devBundleJsFunctionIds
                .get(configuration);
        if (cached == null) {
            cached = loadDevBundleJsFunctionIds(configuration);
            devBundleJsFunctionIds.put(configuration, cached);
        }
        Set<String> bundledIds = cached.ids();
        return bundledIds != null && !bundledIds.contains(functionId);
    }

    /**
     * Reads which functions the browser gets from the development bundle of the
     * given application. Stats that can not be read are logged once, and then
     * no function is told missing.
     */
    private static DevBundleJsFunctionIds loadDevBundleJsFunctionIds(
            AbstractConfiguration configuration) {
        if (configuration.getMode() != Mode.DEVELOPMENT_BUNDLE) {
            // The development server serves every function
            return new DevBundleJsFunctionIds(null);
        }
        try {
            URL stats = DevBundleUtils.findBundleFile(
                    configuration.getProjectFolder(),
                    configuration.getBuildFolder(), "config/stats.json");
            if (stats == null) {
                return new DevBundleJsFunctionIds(null);
            }
            return new DevBundleJsFunctionIds(readJsFunctionIds(
                    JacksonUtils.readTree(FileIOUtils.urlToString(stats))));
        } catch (IOException | RuntimeException e) {
            // Invalid JSON or another root than an object throws an unchecked
            // exception
            getLogger().warn(
                    "Could not read the stats of the development bundle, so JavaScript that it lacks is not sent as a string",
                    e);
            return new DevBundleJsFunctionIds(null);
        }
    }

    /**
     * The functions a development bundle registers, or <code>null</code> when
     * no function can be told missing.
     */
    private record DevBundleJsFunctionIds(@Nullable Set<String> ids) {
    }

    /**
     * Gets the identifiers of the functions that the production bundle
     * registers, which are <code>null</code> when its stats do not list them.
     * They are kept for as long as {@link #loadStatsJson()} answers with the
     * same stats, as they are looked up for every call that is sent.
     */
    private static BundledJsFunctionIds loadBundledJsFunctionIds() {
        ObjectNode stats = loadStatsJson();
        BundledJsFunctionIds cached = cachedJsFunctionIds.get();
        if (cached != null && cached.stats() == stats) {
            return cached;
        }
        BundledJsFunctionIds loaded = new BundledJsFunctionIds(stats,
                readJsFunctionIds(stats), new ConcurrentHashMap<>());
        cachedJsFunctionIds.set(loaded);
        return loaded;
    }

    private static @Nullable Set<String> readJsFunctionIds(JsonNode stats) {
        JsonNode bundled = stats.get(JS_DEFINITION_FUNCTION_IDS_STATS_KEY);
        if (bundled == null || !bundled.isArray()) {
            return null;
        }
        Set<String> collected = new HashSet<>();
        bundled.forEach(id -> collected.add(id.asString()));
        return Collections.unmodifiableSet(collected);
    }

    /**
     * The function identifiers that the stats list, and for each class checked
     * against them whether the bundle registers all of its functions.
     */
    private record BundledJsFunctionIds(ObjectNode stats,
            @Nullable Set<String> ids, Map<String, Boolean> declarers) {
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(BundleUtils.class);
    }

}
