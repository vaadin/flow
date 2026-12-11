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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
     * The function identifiers that a development bundle lists, by the URL of
     * its stats file.
     */
    private static final Map<String, DevBundleJsFunctionIds> devBundleJsFunctionIds = new ConcurrentHashMap<>();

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
        checkJsFunctionsBundled(declaringType, functionIds, false);
    }

    /**
     * Logs an error when the production bundle does not carry a function that
     * the given class declares JavaScript for, as
     * {@link #checkJsFunctionsBundled(Class, Supplier)} does, unless the
     * JavaScript can run without the bundle and the Content Security Policy
     * mode is {@link ContentSecurityPolicyMode#OFF OFF}. A missing function is
     * then sent as a string instead.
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
     */
    public static void checkJsFunctionsBundled(Class<?> declaringType,
            Supplier<Collection<String>> functionIds,
            boolean runsWithoutBundle) {
        VaadinService service = VaadinService.getCurrent();
        // A service mocked for a test may have no configuration
        DeploymentConfiguration configuration = service == null ? null
                : service.getDeploymentConfiguration();
        if (configuration == null || !configuration.isProductionMode()
                || (runsWithoutBundle && configuration
                        .getContentSecurityPolicyMode() == ContentSecurityPolicyMode.OFF)
                || !checkedJsFunctionDeclarers.add(declaringType.getName())) {
            return;
        }
        Set<String> bundledIds = loadBundledJsFunctionIds();
        if (bundledIds == null) {
            // Built before the stats listed the functions, so there is nothing
            // to tell a missing function by
            return;
        }
        if (!bundledIds.containsAll(functionIds.get())) {
            String name = declaringType.getSimpleName();
            getLogger().error("{} declares JavaScript that was not included"
                    + " when creating the production bundle, so using it"
                    + " fails in the browser. Check that a class the"
                    + " application uses refers to {} and that it is not used"
                    + " only through reflection. If needed add a @Uses({}.class)"
                    + " to a class that the application uses.",
                    declaringType.getName(), name, name);
        }
    }

    /**
     * Checks whether the bundle that the browser runs registers the function
     * with the given identifier, which the client looks up the JavaScript of a
     * {@code @JsDefinition} call by. That is the production bundle in
     * production mode and the development bundle in development mode without
     * the development server. With the development server, the browser gets
     * every function from it, so every function counts as registered.
     * <p>
     * A bundle whose stats do not list the functions it registers, such as one
     * built before they were listed, is taken to register every function.
     *
     * @param functionId
     *            the identifier of the function, not <code>null</code>
     * @param configuration
     *            the configuration of the application, not <code>null</code>
     * @return <code>true</code> if the bundle registers the function or does
     *         not list the functions it registers, <code>false</code> otherwise
     */
    public static boolean isJsFunctionBundled(String functionId,
            AbstractConfiguration configuration) {
        Set<String> bundledIds;
        if (configuration.isProductionMode()) {
            bundledIds = loadBundledJsFunctionIds();
        } else if (configuration.getMode() == Mode.DEVELOPMENT_BUNDLE) {
            bundledIds = loadDevBundleJsFunctionIds(configuration);
        } else {
            return true;
        }
        return bundledIds == null || bundledIds.contains(functionId);
    }

    /**
     * Gets the identifiers of the functions that the development bundle of the
     * given application registers, or <code>null</code> when its stats do not
     * list them or there is no development bundle.
     * <p>
     * The set is read again when the stats file of the bundle changes, such as
     * when an application that restarts in the same JVM rebuilds its bundle.
     * The stats of the default bundle in a jar do not change.
     */
    private static @Nullable Set<String> loadDevBundleJsFunctionIds(
            AbstractConfiguration configuration) {
        try {
            URL stats = DevBundleUtils.findBundleFile(
                    configuration.getProjectFolder(),
                    configuration.getBuildFolder(), "config/stats.json");
            if (stats == null) {
                return null;
            }
            long lastModified = "file".equals(stats.getProtocol())
                    ? new File(stats.toURI()).lastModified()
                    : 0;
            String key = stats.toExternalForm();
            DevBundleJsFunctionIds cached = devBundleJsFunctionIds.get(key);
            if (cached != null && cached.lastModified() == lastModified) {
                return cached.ids();
            }
            Set<String> ids = readJsFunctionIds(
                    JacksonUtils.readTree(FileIOUtils.urlToString(stats)));
            devBundleJsFunctionIds.put(key,
                    new DevBundleJsFunctionIds(lastModified, ids));
            return ids;
        } catch (IOException | URISyntaxException e) {
            // Not cached, so that the next call tries again
            getLogger().debug(
                    "Could not read the stats of the development bundle", e);
            return null;
        }
    }

    private record DevBundleJsFunctionIds(long lastModified,
            @Nullable Set<String> ids) {
    }

    /**
     * Gets the identifiers of the functions that the production bundle
     * registers, or <code>null</code> when its stats do not list them. The set
     * is kept for as long as {@link #loadStatsJson()} answers with the same
     * stats, as it is looked up for every call that is sent.
     */
    private static @Nullable Set<String> loadBundledJsFunctionIds() {
        ObjectNode stats = loadStatsJson();
        BundledJsFunctionIds cached = cachedJsFunctionIds.get();
        if (cached != null && cached.stats() == stats) {
            return cached.ids();
        }
        Set<String> ids = readJsFunctionIds(stats);
        cachedJsFunctionIds.set(new BundledJsFunctionIds(stats, ids));
        return ids;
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

    private record BundledJsFunctionIds(ObjectNode stats,
            @Nullable Set<String> ids) {
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(BundleUtils.class);
    }

}
