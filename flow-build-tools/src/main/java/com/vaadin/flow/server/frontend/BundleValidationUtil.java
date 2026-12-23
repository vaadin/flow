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
package com.vaadin.flow.server.frontend;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.WebComponentExporter;
import com.vaadin.flow.component.WebComponentExporterFactory;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.DevBundleUtils;
import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.FrontendVersion;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.StringUtil;
import com.vaadin.flow.internal.UsageStatistics;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.LoadDependenciesOnStartup;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.PwaConfiguration;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;
import com.vaadin.flow.server.webcomponent.WebComponentExporterTagExtractor;
import com.vaadin.flow.server.webcomponent.WebComponentExporterUtils;

import static com.vaadin.flow.server.Constants.DEV_BUNDLE_JAR_PATH;

/**
 * Bundle handling methods.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 24.1
 */
public final class BundleValidationUtil {

    private static final String FRONTEND_HASHES_STATS_KEY = "frontendHashes";

    static final String JS_DEFINITION_NAMES_STATS_KEY = "jsDefinitionNames";

    private static final String PWA_OFFLINE_PATH_STATS_KEY = "pwaOfflinePath";

    private static final String PWA_OFFLINE_ENABLED_STATS_KEY = "pwaOfflineEnabled";

    /**
     * The offline path assumed for a bundle whose stats.json predates
     * {@code pwaOfflinePath}. It is the value the platform default bundle is
     * built with, so applications that leave
     * {@link com.vaadin.flow.server.PWA#offlinePath()} at its default keep
     * reusing that bundle instead of building their own.
     */
    private static final String DEFAULT_PWA_OFFLINE_PATH = "'.'";

    private static final List<String> SERVICE_WORKER_FILES = List.of(
            FrontendUtils.SERVICE_WORKER_SRC,
            FrontendUtils.SERVICE_WORKER_SRC_JS);

    /**
     * Checks if an application needs a new frontend bundle.
     *
     * @param options
     *            Flow plugin options
     * @param frontendDependencies
     *            frontend dependencies scanner to lookup for frontend imports
     * @param mode
     *            Vaadin application mode
     * @return true if a new frontend bundle is needed, false otherwise
     * @since 24.4
     */
    public static boolean needsBuild(Options options,
            FrontendDependenciesScanner frontendDependencies, Mode mode) {
        getLogger().info("Checking if a {} mode bundle build is needed", mode);
        try {
            boolean needsBuild;
            if (mode.isProduction()) {
                if (options.isForceProductionBuild() || FrontendBuildUtils
                        .isHillaUsed(options.getFrontendDirectory(),
                                options.getClassFinder())) {
                    if (options.isForceProductionBuild()) {
                        UsageStatistics.markAsUsed("flow/prod-build-requested",
                                null);
                    }
                    getLogger().info("Frontend build requested.");
                    saveResultInFile(true, options);
                    return true;
                } else {
                    needsBuild = needsBuildProdBundle(options,
                            frontendDependencies);
                    saveResultInFile(needsBuild, options);
                }
            } else if (Mode.DEVELOPMENT_BUNDLE == mode) {
                needsBuild = needsBuildDevBundle(options, frontendDependencies);
            } else if (Mode.DEVELOPMENT_FRONTEND_LIVERELOAD == mode) {
                return false;
            } else {
                throw new IllegalArgumentException("Unexpected mode");
            }

            if (needsBuild) {
                getLogger().info("A {} mode bundle build is needed", mode);
            } else {
                getLogger().info("A {} mode bundle build is not needed", mode);
            }
            return needsBuild;
        } catch (Exception e) {
            getLogger().error(String.format(
                    "Error when checking if a %s bundle build " + "is needed",
                    mode), e);
            return true;
        }
    }

    private static boolean needsBuildDevBundle(Options options,
            FrontendDependenciesScanner frontendDependencies)
            throws IOException {
        File npmFolder = options.getNpmFolder();
        File compressedDevBundle = new File(npmFolder,
                Constants.DEV_BUNDLE_COMPRESSED_FILE_LOCATION);
        if (!DevBundleUtils
                .getDevBundleFolder(npmFolder, options.getBuildDirectoryName())
                .exists() && !compressedDevBundle.exists()
                && !hasJarBundle(DEV_BUNDLE_JAR_PATH,
                        options.getClassFinder())) {
            getLogger().info("No dev-bundle found.");
            return true;
        }

        if (!DevBundleUtils
                .getDevBundleFolder(npmFolder, options.getBuildDirectoryName())
                .exists() && compressedDevBundle.exists()) {
            DevBundleUtils.unpackBundle(npmFolder,
                    new File(
                            new File(npmFolder,
                                    options.getBuildDirectoryName()),
                            Constants.DEV_BUNDLE_LOCATION));

        }

        if (options.isSkipDevBundle()) {
            // if skip dev bundle defined and we have a dev bundle,
            // cancel all checks and trust existing bundle
            getLogger()
                    .info("Skip dev bundle requested. Using existing bundle.");
            return false;
        }

        if (!DevBundleUtils
                .getDevBundleFolder(npmFolder, options.getBuildDirectoryName())
                .exists() && !options.isReactEnabled()) {
            // Using default dev bundle in a Jar.
            // Default dev bundle is packaged with react router only. With react
            // disabled, let's rebuild bundle to get vaadin router instead.
            getLogger().info("Bundle build required for non default router.");
            return true;
        }

        String statsJsonContent = DevBundleUtils.findBundleStatsJson(npmFolder,
                options.getBuildDirectoryName());

        if (statsJsonContent == null) {
            // without stats.json in bundle we can not say if it is up-to-date
            getLogger().info(
                    "No bundle's stats.json found for dev-bundle validation.");
            return true;
        }

        return needsBuildInternal(options, frontendDependencies,
                statsJsonContent, DevBundleUtils.getDevBundleFolder(npmFolder,
                        options.getBuildDirectoryName()).exists());
    }

    private static boolean needsBuildProdBundle(Options options,
            FrontendDependenciesScanner frontendDependencies)
            throws IOException {

        if (!options.isReactEnabled() && !ProdBundleUtils
                .getProdBundle(options.getNpmFolder()).exists()) {
            // Using default prod bundle in a Jar.
            // Default prod bundle is packaged with react router only. With
            // react disabled, let's rebuild bundle to get vaadin router
            // instead.
            getLogger().info("Bundle build required for non default router.");
            return true;
        }
        String statsJsonContent = ProdBundleUtils.findBundleStatsJson(
                options.getNpmFolder(), options.getClassFinder());

        if (!options.getClassFinder()
                .getAnnotatedClasses(LoadDependenciesOnStartup.class)
                .isEmpty()) {
            getLogger()
                    .info("Custom eager routes defined. Require bundle build.");
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-bundle-custom-loading", null);
            return true;
        }

        if (statsJsonContent == null) {
            // without stats.json in bundle we can not say if it is up-to-date
            getLogger().info(
                    "No bundle's stats.json found for production-bundle validation.");
            return true;
        }

        return needsBuildInternal(options, frontendDependencies,
                statsJsonContent,
                ProdBundleUtils.getProdBundle(options.getNpmFolder()).exists());
    }

    /**
     * Checks if the bundle described by the given stats.json needs a rebuild.
     *
     * @param applicationBundle
     *            {@code true} if the bundle belongs to the application,
     *            {@code false} if it is a default bundle from a jar. A default
     *            bundle carries more imports than an application uses on
     *            purpose, so only an application bundle is rebuilt when it has
     *            imports that the application no longer uses.
     */
    private static boolean needsBuildInternal(Options options,
            FrontendDependenciesScanner frontendDependencies,
            String statsJsonContent, boolean applicationBundle)
            throws IOException {

        JsonNode packageJson = getPackageJson(options, frontendDependencies);
        JsonNode statsJson = JacksonUtils.readTree(statsJsonContent);

        // Get scanned @NpmPackage annotations
        final Map<String, String> npmPackages = frontendDependencies
                .getPackages();

        if (!BundleValidationUtil.hashAndBundleModulesEqual(statsJson,
                packageJson, npmPackages)) {
            UsageStatistics.markAsUsed("flow/rebundle-reason-missing-package",
                    null);
            // Hash in the project doesn't match the bundle hash or NpmPackages
            // are found missing in bundle.
            return true;
        }

        // In dev mode index html is served from frontend folder, not from
        // dev-bundle, so rebuild is not required for custom content.
        if (options.isProductionMode() && BundleValidationUtil
                .hasCustomIndexHtml(options, statsJson)) {
            UsageStatistics.markAsUsed("flow/rebundle-reason-custom-index-html",
                    null);
            return true;
        }
        // index.html hash has already been checked, if needed.
        // removing it from hashes map to prevent other unnecessary checks
        ((ObjectNode) statsJson.get(FRONTEND_HASHES_STATS_KEY))
                .remove(FrontendUtils.INDEX_HTML);

        if (isCommercialBannerConditionChanged(options, statsJson)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-commercial-banner-condition-changed",
                    null);
            return true;
        }
        // commercial banner file hash has already been checked, if needed.
        // removing it from hashes map to prevent other unnecessary checks
        ((ObjectNode) statsJson.get(FRONTEND_HASHES_STATS_KEY)).remove(
                FrontendUtils.GENERATED + FrontendUtils.COMMERCIAL_BANNER_JS);

        if (jsDefinitionsChanged(options, statsJson)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-changed-js-definitions", null);
            return true;
        }
        // JavaScript definition file hash has already been checked
        // removing it from hashes map to prevent other unnecessary checks
        ((ObjectNode) statsJson.get(FRONTEND_HASHES_STATS_KEY))
                .remove(FrontendUtils.GENERATED
                        + FrontendUtils.JS_DEFINITIONS_FILE_NAME);

        if (customServiceWorkerChanged(options, statsJson,
                frontendDependencies)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-changed-service-worker", null);
            return true;
        }
        // service worker hashes have already been checked, if needed.
        // removing them from hashes map to prevent other unnecessary checks
        ((ObjectNode) statsJson.get(FRONTEND_HASHES_STATS_KEY))
                .remove(SERVICE_WORKER_FILES);

        Set<String> frontendImports = collectFrontendImports(statsJson,
                options);
        if (!frontendImportsFound(statsJson, options, frontendImports)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-missing-frontend-import", null);
            return true;
        }

        if (applicationBundle
                && bundleHasUnusedImports(statsJson, frontendImports)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-unused-frontend-import", null);
            return true;
        }

        if (templateSourceMissingFromBundle(options)) {
            UsageStatistics.markAsUsed("flow/rebundle-reason-missing-template",
                    null);
            return true;
        }

        if (ThemeValidationUtil.themeConfigurationChanged(options, statsJson,
                frontendDependencies)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-changed-theme-config", null);
            return true;
        }

        if (ThemeValidationUtil.themeShadowDOMStylesheetsChanged(options,
                statsJson, frontendDependencies)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-changed-shadow-DOM-stylesheets",
                    null);
            return true;
        }

        if (pwaConfigurationChanged(options, statsJson, frontendDependencies)) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-changed-pwa-config", null);
            return true;
        }

        if (BundleValidationUtil.exportedWebComponents(statsJson,
                options.getClassFinder())) {
            UsageStatistics.markAsUsed(
                    "flow/rebundle-reason-added-exported-component", null);
            return true;
        }

        return false;
    }

    /**
     * Checks that the bundle contains the template sources that cannot be
     * copied into it without building it.
     * <p>
     * A template whose {@code @JsModule} points into an npm package is only
     * available in {@code node_modules}, which npm install creates as part of a
     * bundle build, so such a template can only come from the bundle when the
     * bundle is reused. A template that lives in the project or in an add-on
     * jar is always available and is copied on every build.
     *
     * @param options
     *            the task options
     * @return {@code true} if the bundle is missing a template source
     */
    private static boolean templateSourceMissingFromBundle(Options options)
            throws IOException {
        Map<String, String> templates;
        try {
            templates = TaskCopyTemplateFiles
                    .getTemplateJsModules(options.getClassFinder());
        } catch (ExecutionFailedException e) {
            getLogger().warn(
                    "Failed to scan the template classes, so a bundle build is required.",
                    e);
            return true;
        }

        for (Map.Entry<String, String> template : templates.entrySet()) {
            String path = template.getKey().replaceFirst("^\\./", "");
            if (templateSourceAvailableInProject(options, path)) {
                continue;
            }
            if (!bundleHasFile(options, Constants.TEMPLATE_DIRECTORY + path)) {
                getLogger().info(
                        "The bundle is missing the template source '{}' used by '{}'.",
                        template.getKey(), template.getValue());
                return true;
            }
        }
        return false;
    }

    /**
     * Checks if the template source is available whether or not the bundle is
     * built, which is the case for a template in the frontend folder and for
     * one packaged in an add-on jar.
     *
     * @param options
     *            the task options
     * @param path
     *            the {@code @JsModule} value without a leading {@code ./}
     * @return {@code true} if the source does not depend on npm install
     */
    private static boolean templateSourceAvailableInProject(Options options,
            String path) {
        if (new File(options.getFrontendDirectory(), path).exists()) {
            return true;
        }
        return FrontendBuildUtils.getJarResource(path,
                options.getClassFinder()) != null;
    }

    private static boolean bundleHasFile(Options options, String filename)
            throws IOException {
        if (options.isProductionMode()) {
            return ProdBundleUtils.hasBundleFile(options.getNpmFolder(),
                    options.getClassFinder(), filename);
        }
        return DevBundleUtils.findBundleFile(options.getNpmFolder(),
                options.getBuildDirectoryName(), filename) != null;
    }

    /**
     * Check if jar bundle exists on given path.
     *
     * @param jarPath
     *            JAR path where bunlde to check is located
     * @param finder
     *            the class finder to use for locating resources
     * @return {@code true} if bundle stats.json is found
     */
    public static boolean hasJarBundle(String jarPath, ClassFinder finder) {
        final URL resource = finder.getResource(jarPath + "config/stats.json");
        return resource != null;
    }

    /**
     * Get the package.json file from disk if available else generate in memory.
     * <p>
     * For the loaded file update versions as per in memory to get correct
     * application versions.
     *
     * @param options
     *            the task options
     * @param frontendDependencies
     *            frontend dependency scanner
     * @return package.json content as JsonNode
     * @since 24.4
     */
    public static JsonNode getPackageJson(Options options,
            FrontendDependenciesScanner frontendDependencies) {
        File packageJsonFile = new File(options.getNpmFolder(), "package.json");

        if (packageJsonFile.exists()) {
            try {
                final ObjectNode packageJson = JacksonUtils
                        .readTree(Files.readString(packageJsonFile.toPath()));
                cleanOldPlatformDependencies(packageJson);
                return getDefaultPackageJson(options, frontendDependencies,
                        packageJson);
            } catch (IOException e) {
                getLogger().warn("Failed to read package.json", e);
            }
        } else {
            return getDefaultPackageJson(options, frontendDependencies, null);
        }
        return null;
    }

    public static JsonNode getDefaultPackageJson(Options options,
            FrontendDependenciesScanner frontendDependencies,
            ObjectNode packageJson) {
        NodeUpdater nodeUpdater = new NodeUpdater(options) {
            @Override
            public void execute() {
            }
        };
        try {
            if (packageJson == null) {
                packageJson = nodeUpdater.getPackageJson();
            }
            nodeUpdater.addVaadinDefaultsToJson(packageJson);
            nodeUpdater.updateDefaultDependencies(packageJson);

            final Map<String, String> applicationDependencies = frontendDependencies
                    .getPackages();

            Map<String, String> filteredApplicationDependencies = new ExclusionFilter(
                    options,
                    options.isReactEnabled() && FrontendBuildUtils
                            .isReactModuleAvailable(options),
                    options.isNpmExcludeWebComponents())
                    .exclude(applicationDependencies);

            // Add application dependencies
            for (Map.Entry<String, String> dep : filteredApplicationDependencies
                    .entrySet()) {
                nodeUpdater.addDependency(packageJson, NodeUpdater.DEPENDENCIES,
                        dep.getKey(), dep.getValue());
            }

            final Map<String, String> pnpmOverrides = options.isEnablePnpm()
                    ? new PnpmWorkspaceFile(options.getNpmFolder())
                            .getOverrides()
                    : Map.of();
            final String hash = TaskUpdatePackages
                    .generatePackageJsonHash(packageJson, pnpmOverrides);
            ((ObjectNode) packageJson.get(NodeUpdater.VAADIN_DEP_KEY))
                    .put(NodeUpdater.HASH_KEY, hash);

            final JsonNode pinnedNpmDependencies = nodeUpdater
                    .getPinnedNpmDependencies();
            for (String key : JacksonUtils.getKeys(pinnedNpmDependencies)) {
                // need to double check that not overriding a scanned
                // dependency since add-ons should be able to downgrade
                // version through exclusion
                if (!filteredApplicationDependencies.containsKey(key)) {
                    TaskUpdatePackages.pinNpmDependency(packageJson,
                            pinnedNpmDependencies, key);
                }
            }

            return packageJson;
        } catch (IOException e) {
            getLogger().warn("Failed to generate package.json", e);
        }
        return null;
    }

    /**
     * Removes Vaadin managed dependencies found under "vaadin:dependencies"
     * from "dependencies" block if the package name and version match. Needed
     * for cases when Vaadin provided dependencies are not a part of the
     * platform anymore, so these dependencies are not treated as a developer
     * provided dependencies and, thus, a new bundle generation is not triggered
     * erroneously.
     * <p>
     * Examples: polymer iron-list dependencies or Vaadin web components with a
     * deprecated "vaadin-" prefix that are not a part of platform 24.0 anymore.
     *
     * @param packageJson
     *            content of the package.json content red from a file
     */
    private static void cleanOldPlatformDependencies(JsonNode packageJson) {
        if (packageJson == null
                || !hasFrameworkDependencyObjects(packageJson)) {
            return;
        }

        ObjectNode dependencies = (ObjectNode) packageJson
                .get(NodeUpdater.DEPENDENCIES);
        JsonNode vaadinDependencies = packageJson
                .get(NodeUpdater.VAADIN_DEP_KEY).get(NodeUpdater.DEPENDENCIES);

        for (String vaadinDependency : JacksonUtils
                .getKeys(vaadinDependencies)) {
            String version = vaadinDependencies.get(vaadinDependency)
                    .asString();
            if (dependencies.has(vaadinDependency) && version
                    .equals(dependencies.get(vaadinDependency).asString())) {
                dependencies.remove(vaadinDependency);
                getLogger().debug(
                        "Old Vaadin provided dependency '{}':'{}' has been removed from package.json",
                        vaadinDependency, version);
            }
        }
    }

    /**
     * Verify that package hash versions are equal and that all project
     * npmPackages are in bundle.
     *
     *
     * @param statsJson
     *            devBundle statsJson
     * @param packageJson
     *            packageJson
     * @param npmPackages
     *            npm packages map
     * @return {@code true} if up to date
     * @since 24.7
     */
    public static boolean hashAndBundleModulesEqual(JsonNode statsJson,
            JsonNode packageJson, Map<String, String> npmPackages) {

        String packageJsonHash = BundleValidationUtil
                .getPackageJsonHash(packageJson);
        String bundlePackageJsonHash = BundleValidationUtil
                .getStatsHash(statsJson);

        if (packageJsonHash == null || packageJsonHash.isEmpty()) {
            getLogger().error(
                    "No hash found for 'package.json' even though one should always be generated!");
            return false;
        }

        JsonNode bundleModules = statsJson.get("packageJsonDependencies");

        if (bundleModules == null) {
            getLogger().error(
                    "Bundle did not contain package json dependencies to validate.\n"
                            + "Rebuild of bundle needed.");
            return false;
        }

        // Check that bundle modules contains all package dependencies
        if (packageJsonHash.equals(bundlePackageJsonHash)) {
            if (!dependenciesContainsAllPackages(npmPackages, bundleModules)) {
                return false;
            }
        }

        JsonNode dependencies = packageJson.get("dependencies");

        List<String> dependenciesList = JacksonUtils.getKeys(dependencies)
                .stream()
                // skip checking flow-frontend as it was used in previous
                // versions as an alias for ./target/flow-frontend
                .filter(pkg -> !"@vaadin/flow-frontend".equals(pkg)).toList();

        List<String> missingFromBundle = dependenciesList.stream()
                .filter(pkg -> !bundleModules.has(pkg)).toList();

        if (!missingFromBundle.isEmpty()) {
            for (String dependency : missingFromBundle) {
                getLogger().info("Dependency " + dependency
                        + " is missing from the bundle");
            }
            return false;
        }

        // We know here that all dependencies exist
        missingFromBundle = dependenciesList.stream()
                .filter(pkg -> !versionAccepted(
                        dependencies.get(pkg).asString(),
                        bundleModules.get(pkg).asString()))
                .toList();

        if (!missingFromBundle.isEmpty()) {
            for (String pkg : missingFromBundle) {
                getLogger().info(
                        "Dependency {}:{} has the wrong version {} in the bundle",
                        pkg, dependencies.get(pkg).asString(),
                        bundleModules.get(pkg).asString());
            }
            return false;
        }

        return true;
    }

    private static boolean versionAccepted(String expected, String actual) {
        FrontendVersion expectedVersion;
        try {
            expectedVersion = new FrontendVersion(expected);
        } catch (NumberFormatException ex) {
            expectedVersion = null;
        }
        FrontendVersion actualVersion;
        try {
            actualVersion = new FrontendVersion(actual);
        } catch (NumberFormatException ex) {
            actualVersion = null;
        }

        if (expectedVersion == null && actualVersion == null) {
            return Objects.equals(expected, actual);
        } else if (expectedVersion == null || actualVersion == null) {
            // expected or actual version is referencing a local package
            // while the other one is a parsable version
            getLogger().debug(
                    "Version '{}' cannot be parsed and compared to '{}'",
                    expectedVersion == null ? expected : actual,
                    expectedVersion == null ? actual : expected);
            return false;
        }

        if (expected.startsWith("~")) {
            boolean correctRange = expectedVersion
                    .getMajorVersion() == actualVersion.getMajorVersion()
                    && expectedVersion.getMinorVersion() == actualVersion
                            .getMinorVersion();
            // Installed version may be newer than the package version.
            return (expectedVersion.isEqualTo(actualVersion)
                    || expectedVersion.isOlderThan(actualVersion))
                    && correctRange;
        } else if (expected.startsWith("^")) {
            boolean correctRange = expectedVersion
                    .getMajorVersion() == actualVersion.getMajorVersion();
            // Installed version may be newer than the package version.
            return (expectedVersion.isEqualTo(actualVersion)
                    || expectedVersion.isOlderThan(actualVersion))
                    && correctRange;
        }
        return expectedVersion.isEqualTo(actualVersion);
    }

    /**
     * Check that all npmPackages are in the given dependency object.
     *
     * @param npmPackages
     *            {@code @NpmPackage} key-value map
     * @param dependencies
     *            json object containing dependencies to check against
     * @return {@code false} if all packages are found
     */
    private static boolean dependenciesContainsAllPackages(
            Map<String, String> npmPackages, JsonNode dependencies) {
        final List<String> collect = npmPackages.keySet().stream()
                .filter(pkg -> !(dependencies.has(pkg)
                        && versionAccepted(dependencies.get(pkg).asString(),
                                npmPackages.get(pkg))))
                .toList();
        if (!collect.isEmpty()) {
            collect.forEach(dependency -> getLogger().info("Dependency "
                    + dependency + " is missing from the bundle"));
            return false;
        }
        return true;
    }

    public static boolean exportedWebComponents(JsonNode statsJson,
            ClassFinder finder) {
        try {
            Set<Class<?>> exporterRelatedClasses = new HashSet<>();
            finder.getSubTypesOf(WebComponentExporter.class.getName())
                    .forEach(exporterRelatedClasses::add);
            finder.getSubTypesOf(WebComponentExporterFactory.class.getName())
                    .forEach(exporterRelatedClasses::add);

            Set<String> webComponents = WebComponentExporterUtils
                    .getFactories(exporterRelatedClasses).stream()
                    .map(BundleValidationUtil::getTag)
                    .collect(Collectors.toSet());

            ArrayNode webComponentsInStats = (ArrayNode) statsJson
                    .get("webComponents");

            if (webComponentsInStats == null) {
                if (!webComponents.isEmpty()) {
                    getLogger().info(
                            "Found embedded web components not yet included "
                                    + "into the bundle: {}",
                            String.join(", ", webComponents));
                    return true;
                }
                return false;
            } else {
                for (int index = 0; index < webComponentsInStats
                        .size(); index++) {
                    String webComponentInStats = webComponentsInStats.get(index)
                            .asString();
                    webComponents.remove(webComponentInStats);
                }
            }

            if (!webComponents.isEmpty()) {
                getLogger().info(
                        "Found newly added embedded web components not "
                                + "yet included into the bundle: {}",
                        String.join(", ", webComponents));
                return true;
            }

            return false;

        } catch (ClassNotFoundException e) {
            getLogger()
                    .error("Unable to locate embedded web component classes.");
            return false;
        }
    }

    private static String getTag(
            WebComponentExporterFactory<? extends Component> factory) {
        WebComponentExporterTagExtractor exporterTagExtractor = new WebComponentExporterTagExtractor();
        return exporterTagExtractor.apply(factory);
    }

    /**
     * Gets the path that a generated import line imports: the first string in
     * it. One in single quotes is written as it is, and one in double quotes is
     * an import of a JavaScript definition module, written with escapes.
     *
     * @param line
     *            an import line of the generated imports, not <code>null</code>
     * @return the imported path, not <code>null</code>
     */
    static String findImportedPath(String line) {
        int single = line.indexOf('\'');
        int dbl = line.indexOf('"');
        if (dbl >= 0 && (single < 0 || dbl < single)) {
            return TaskGenerateJsDefinitions.unquote(line, dbl);
        }
        return line.substring(single + 1, line.lastIndexOf('\''));
    }

    public static boolean frontendImportsFound(JsonNode statsJson,
            Options options) throws IOException {
        return frontendImportsFound(statsJson, options,
                collectFrontendImports(statsJson, options));
    }

    /**
     * Collects the paths that the generated imports of the application import,
     * in the form the bundle records them in its {@code bundleImports}.
     */
    private static Set<String> collectFrontendImports(JsonNode statsJson,
            Options options) {
        final GenerateMainImports generateMainImports = new GenerateMainImports(
                options, statsJson);
        generateMainImports.run();
        return generateMainImports.getLines().stream()
                .filter(line -> line.startsWith("import"))
                .map(BundleValidationUtil::findImportedPath)
                .map(importString -> importString.contains("?")
                        ? importString.substring(0,
                                importString.lastIndexOf("?"))
                        : importString)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Checks if the bundle has imports that the generated imports of the
     * application no longer have, such as a removed {@code @JsModule}. Their
     * code would still be loaded and run if the bundle were used. Modules that
     * Flow generates into {@code generated/flow/} are left out, as some of
     * them, such as the web component modules, are generated after this check.
     */
    private static boolean bundleHasUnusedImports(JsonNode statsJson,
            Set<String> frontendImports) {
        if (!statsJson.has("bundleImports")) {
            return false;
        }
        Set<String> used = frontendImports.stream()
                .map(BundleValidationUtil::normalizeFrontendAlias)
                .collect(Collectors.toSet());
        String generatedFlowFolder = normalizeFrontendAlias(
                FrontendUtils.FRONTEND_GENERATED_FLOW_IMPORT_PATH);
        List<String> unused = new ArrayList<>();
        for (JsonNode bundleImport : statsJson.get("bundleImports")) {
            String importString = normalizeFrontendAlias(
                    bundleImport.asString());
            if (!importString.startsWith(generatedFlowFolder)
                    && !used.contains(importString)) {
                unused.add(bundleImport.asString());
            }
        }
        if (unused.isEmpty()) {
            return false;
        }
        logChangedFiles(unused,
                "Detected frontend imports in the bundle that are no longer used:");
        return true;
    }

    private static boolean frontendImportsFound(JsonNode statsJson,
            Options options, Set<String> uniqueImports) throws IOException {
        ArrayNode statsBundle = statsJson.has("bundleImports")
                ? (ArrayNode) statsJson.get("bundleImports")
                : JacksonUtils.createArrayNode();
        final List<String> missingFromBundle = uniqueImports.stream().filter(
                importString -> !arrayContainsString(statsBundle, importString))
                .toList();

        if (!missingFromBundle.isEmpty()) {
            for (String dependency : missingFromBundle) {
                getLogger().info("Frontend import " + dependency
                        + " is missing from the bundle");
            }
            return false;
        }

        String resourcePath = "generated/jar-resources/";
        final List<String> jarImports = uniqueImports.stream()
                .filter(importString -> importString.contains(resourcePath))
                .map(importString -> importString
                        .substring(importString.indexOf(resourcePath)
                                + resourcePath.length()))
                .toList();

        final List<String> projectImports = uniqueImports.stream()
                .filter(importString -> importString
                        .startsWith(FrontendUtils.FRONTEND_FOLDER_ALIAS)
                        && !importString.contains(resourcePath))
                .map(importString -> importString.substring(
                        FrontendUtils.FRONTEND_FOLDER_ALIAS.length()))
                .toList();

        final JsonNode frontendHashes = statsJson
                .get(FRONTEND_HASHES_STATS_KEY);
        List<String> faultyContent = new ArrayList<>();

        for (String jarImport : jarImports) {
            final String jarResourceString = FrontendBuildUtils
                    .getJarResourceString(jarImport, options.getClassFinder());
            if (jarResourceString == null) {
                getLogger().info("No file found for '{}'", jarImport);
                return false;
            }
            compareFrontendHashes(frontendHashes, faultyContent, jarImport,
                    jarResourceString);
        }

        for (String projectImport : projectImports) {
            File frontendFile = new File(options.getFrontendDirectory(),
                    projectImport);
            String hashKey = projectImport;
            if (!frontendFile.exists()) {
                // Imported without its extension, as the module of a
                // JavaScript definition can be, which the bundler finds
                String found = FrontendModuleResolver.findFrontendFolderFile(
                        options.getFrontendDirectory(), projectImport);
                if (found == null) {
                    getLogger().info("No file found for '{}'", projectImport);
                    return false;
                }
                // The bundle hashes it under the name of the file, and a file
                // it does not hash counts as changed, as for any import
                frontendFile = new File(options.getFrontendDirectory(), found);
                hashKey = found;
            }
            if (!frontendFile.isDirectory()) {
                String frontendFileContent = Files
                        .readString(frontendFile.toPath());
                compareFrontendHashes(frontendHashes, faultyContent, hashKey,
                        frontendFileContent);
            }
        }

        if (!faultyContent.isEmpty()) {
            logChangedFiles(faultyContent,
                    "Detected changed content for frontend files:");
            return false;
        }

        if (indexFileAddedOrDeleted(options, frontendHashes)) {
            return false;
        }

        Map<String, String> remainingImports = getRemainingImports(jarImports,
                projectImports, frontendHashes);

        if (importedFrontendFilesChanged(options.getFrontendDirectory(),
                remainingImports)) {
            return false;
        }

        return true;
    }

    private static boolean hasCustomIndexHtml(Options options,
            JsonNode statsJson) throws IOException {
        File indexHtml = new File(options.getFrontendDirectory(),
                FrontendUtils.INDEX_HTML);
        if (indexHtml.exists()) {
            final JsonNode frontendHashes = statsJson
                    .get(FRONTEND_HASHES_STATS_KEY);
            String frontendFileContent = Files.readString(indexHtml.toPath());
            List<String> faultyContent = new ArrayList<>();
            String frontendFileContentHash = compareFrontendHashes(
                    frontendHashes, faultyContent, FrontendUtils.INDEX_HTML,
                    frontendFileContent);
            if (!faultyContent.isEmpty()) {
                logChangedFiles(faultyContent,
                        "Detected changed content for frontend files:");
                logOldIndexHtmlWarning(frontendFileContentHash);
                return true;
            }
        }
        return false;
    }

    private static void logOldIndexHtmlWarning(String frontendFileContentHash) {
        // Detecting and warning about old default index.html content based on
        // hash calculated for older index.html contents (23.x,24.x).
        if (List.of(
                "49a6fa3fd70a6c36f32cd5389611b54611413fd6f8c430745bd3e0dd8c5a86c9",
                "9134a82f3ebcc72d303b78b843ba17b973fb5a7f5cfcd8868566a4d234cc7782",
                "c939e4dd2e34a02be02d8682215130119a8666ee3ed2f8f78de527464bffcfaf",
                "fa38cdf6d106b713195d7c56537443f8fa282607e4636a8e6c1da56f675135b1",
                "59ab33ffe4cdd1aa96ee4e03da8d99248ca89b9ea70d84cf2016787f29687472")
                .contains(frontendFileContentHash)) {
            getLogger().warn(
                    "index.html matches the old Vaadin default. Update it to the latest by removing old and rebuild.");
        }
    }

    private static boolean indexFileAddedOrDeleted(Options options,
            JsonNode frontendHashes) {
        Collection<String> indexFiles = Arrays.asList(FrontendUtils.INDEX_TS,
                FrontendUtils.INDEX_JS, FrontendUtils.INDEX_TSX);
        for (String indexFile : indexFiles) {
            File file = new File(options.getFrontendDirectory(), indexFile);
            if (file.exists() && !frontendHashes.has(indexFile)) {
                getLogger().info("Detected added {} file", indexFile);
                return true;
            } else if (!file.exists() && frontendHashes.has(indexFile)) {
                getLogger().info("Detected deleted {} file", indexFile);
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether the bundle's service worker still matches the PWA
     * configuration of the application.
     * <p>
     * Two parts of {@code @PWA} are compiled into the bundle and can only be
     * changed by building a new one:
     * {@link com.vaadin.flow.server.PWA#offline()} decides whether a service
     * worker is built at all, and
     * {@link com.vaadin.flow.server.PWA#offlinePath()} is baked into it as the
     * {@code OFFLINE_PATH} constant.
     */
    private static boolean pwaConfigurationChanged(Options options,
            JsonNode statsJson,
            FrontendDependenciesScanner frontendDependencies) {
        PwaConfiguration pwaConfiguration = frontendDependencies
                .getPwaConfiguration();
        if (pwaConfiguration == null || !pwaConfiguration.isOfflineEnabled()) {
            // Without offline support the application unregisters the service
            // worker instead of loading it, so a bundle that carries one is
            // merely unused, never stale.
            return false;
        }
        // A bundle whose stats.json predates this key does not say whether it
        // was built with offline support, so it is assumed to have been: the
        // platform default bundle, which is what most applications validate
        // against, ships a service worker, and rebuilding every PWA
        // application against it would cost more than the rare stale local
        // bundle the assumption lets through.
        boolean bundleHasServiceWorker = statsJson
                .path(PWA_OFFLINE_ENABLED_STATS_KEY).booleanValue(true);
        if (!bundleHasServiceWorker) {
            getLogger().info(
                    "The bundle was built without offline support, so it has no service worker to serve.");
            return true;
        }
        String offlinePath = TaskUpdateSettingsFile
                .getOfflinePath(pwaConfiguration, options.getNpmFolder());
        JsonNode statsOfflinePath = statsJson.get(PWA_OFFLINE_PATH_STATS_KEY);
        String bundleOfflinePath = statsOfflinePath == null
                ? DEFAULT_PWA_OFFLINE_PATH
                : statsOfflinePath.asString();
        if (!offlinePath.equals(bundleOfflinePath)) {
            getLogger().info(
                    "The bundle's service worker uses offline path {}, but the application asks for {}.",
                    bundleOfflinePath, offlinePath);
            return true;
        }
        return false;
    }

    /**
     * Checks whether the service worker in the frontend folder differs from the
     * one the bundle was built with.
     * <p>
     * A {@code sw.ts} or {@code sw.js} in the frontend folder replaces the
     * default service worker. It is built separately from the application's
     * modules, so none of the import checks look at it, and adding, changing or
     * removing it only reaches the application through a new bundle. Only that
     * file is compared, not the modules it imports.
     */
    private static boolean customServiceWorkerChanged(Options options,
            JsonNode statsJson,
            FrontendDependenciesScanner frontendDependencies)
            throws IOException {
        PwaConfiguration pwaConfiguration = frontendDependencies
                .getPwaConfiguration();
        if (pwaConfiguration == null || !pwaConfiguration.isOfflineEnabled()) {
            // Without offline support no service worker is built, so the
            // bundle does not depend on its source.
            return false;
        }
        JsonNode frontendHashes = statsJson.get(FRONTEND_HASHES_STATS_KEY);
        List<String> faultyContent = new ArrayList<>();
        for (String serviceWorkerFile : SERVICE_WORKER_FILES) {
            File serviceWorker = new File(options.getFrontendDirectory(),
                    serviceWorkerFile);
            if (serviceWorker.exists()) {
                compareFrontendHashes(frontendHashes, faultyContent,
                        serviceWorkerFile,
                        Files.readString(serviceWorker.toPath()));
            } else if (frontendHashes.has(serviceWorkerFile)) {
                getLogger().info("Detected deleted {} file", serviceWorkerFile);
                return true;
            }
        }
        if (!faultyContent.isEmpty()) {
            logChangedFiles(faultyContent,
                    "Detected changed content for frontend files:");
            return true;
        }
        return false;
    }

    private static boolean isCommercialBannerConditionChanged(Options options,
            JsonNode statsJson) throws IOException {
        final JsonNode frontendHashes = statsJson
                .get(FRONTEND_HASHES_STATS_KEY);
        boolean commercialBannerRequested = options.isCommercialBannerEnabled();
        String commercialBannerPath = FrontendUtils.GENERATED
                + FrontendUtils.COMMERCIAL_BANNER_JS;
        boolean hasCommercialBannerHash = frontendHashes
                .has(commercialBannerPath);
        if (!commercialBannerRequested && hasCommercialBannerHash) {
            getLogger().info(
                    "Detected commercial banner file but commercial banner is not enabled");
            return true;
        }
        if (!options.isProductionMode() && hasCommercialBannerHash) {
            getLogger().info(
                    "Detected commercial banner file but commercial banner is not applied in development bundle");
            return true;
        }
        if (commercialBannerRequested && options.isProductionMode()) {
            if (!hasCommercialBannerHash) {
                getLogger().info("Detected missing commercial banner file");
                return true;
            }

            List<String> faultyContent = new ArrayList<>();
            compareFrontendHashes(frontendHashes, faultyContent,
                    commercialBannerPath,
                    new TaskGenerateCommercialBanner(options).getFileContent());
            if (!faultyContent.isEmpty()) {
                getLogger().info(
                        "Detected changed content for commercial banner file");
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether the bundle lacks JavaScript that the {@code @JsDefinition}
     * interfaces, the {@code @EventData} values and the {@code @DomEvent}
     * filters of the application declare.
     * <p>
     * The functions are generated into the bundle, so a declaration that
     * changed, a definition, an event data value or a filter that was added and
     * a bundle built before any of them existed all mean that the bundle does
     * not contain what a call would look up, which shows up at runtime as a
     * call that cannot be run.
     * <p>
     * When the stats of the bundle list the identifiers of the functions it
     * registers, the bundle is accepted if it registers every function the
     * application needs. A bundle that carries more, such as one built with
     * more definitions or before one was removed, is still accepted. Outside
     * production mode, each of those functions also has to be registered under
     * a name that the application gives it, so that a message about a call does
     * not name a definition or method that was renamed. A bundle whose stats
     * list the identifiers but no names is rebuilt there. A bundle whose stats
     * do not list the identifiers is accepted only if it was built from the
     * same generated file.
     * <p>
     * In development mode with the Content Security Policy mode off, see
     * {@link Options#isUnbundledJsDefinitionsAllowed()}, a bundle that lacks a
     * function is still accepted when the server can send its JavaScript as a
     * string instead, see
     * {@link TaskGenerateJsDefinitions.Rendered#requiringBundle()}.
     */
    private static boolean jsDefinitionsChanged(Options options,
            JsonNode statsJson) {
        JsonNode frontendHashes = statsJson.get(FRONTEND_HASHES_STATS_KEY);
        String jsDefinitionsPath = FrontendUtils.GENERATED
                + FrontendUtils.JS_DEFINITIONS_FILE_NAME;
        TaskGenerateJsDefinitions.Rendered rendered = new TaskGenerateJsDefinitions(
                options).render();
        if (definitionImportsChanged(options, frontendHashes,
                rendered.imports())) {
            return true;
        }

        JsonNode bundledIds = statsJson
                .get(BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY);
        if (bundledIds != null && bundledIds.isArray()) {
            // A bundle that registers a function under every identifier the
            // application needs carries its JavaScript, as the identifier is a
            // hash of it. One built with more definitions than the application
            // has, such as the pre-compiled bundle, still serves it.
            Set<String> bundled = new HashSet<>(
                    JacksonUtils.stream((ArrayNode) bundledIds)
                            .map(JsonNode::asString).toList());
            // JavaScript that the server sends as a string when the bundle
            // lacks it does not need a new development bundle
            boolean unbundledAllowed = !options.isProductionMode()
                    && options.isUnbundledJsDefinitionsAllowed();
            Set<String> missingFrom = new TreeSet<>();
            Set<String> sentAsStrings = new TreeSet<>();
            rendered.functionIds().forEach((id, declaredBy) -> {
                if (bundled.contains(id)) {
                    return;
                }
                if (unbundledAllowed
                        && !rendered.requiringBundle().contains(id)) {
                    sentAsStrings.add(declaredBy);
                } else {
                    missingFrom.add(declaredBy);
                }
            });
            if (!sentAsStrings.isEmpty()) {
                getLogger().info(
                        "The bundle does not carry JavaScript declared by {}, which is sent to the browser as a string, as the Content Security Policy mode is off",
                        String.join(", ", sentAsStrings));
            }
            if (!missingFrom.isEmpty()) {
                getLogger().info(
                        "Detected JavaScript that the bundle does not carry, declared by: {}",
                        String.join(", ", missingFrom));
                return true;
            }
            // The identifier leaves out what a development bundle names a
            // function by in a message about a call, so a renamed definition
            // would otherwise keep its old name there. A function that more
            // than one class declares may be named after any of them, as which
            // one the bundle names depends on what it was built with.
            JsonNode bundledNames = statsJson
                    .get(JS_DEFINITION_NAMES_STATS_KEY);
            Set<String> renamedIn = new TreeSet<>();
            rendered.names().forEach((id, names) -> {
                if (!bundled.contains(id)) {
                    // Sent as a string, so the bundle names nothing
                    return;
                }
                JsonNode bundledName = bundledNames == null ? null
                        : bundledNames.get(id);
                if (bundledName == null
                        || !names.contains(bundledName.asString())) {
                    renamedIn.add(rendered.functionIds().get(id));
                }
            });
            if (!renamedIn.isEmpty()) {
                getLogger().info(
                        "Detected JavaScript that the bundle names differently, declared by: {}",
                        String.join(", ", renamedIn));
                return true;
            }
            return false;
        }

        // A bundle built before its stats listed the functions it registers
        // is compared by the whole file
        List<String> faultyContent = new ArrayList<>();
        compareFrontendHashes(frontendHashes, faultyContent, jsDefinitionsPath,
                rendered.content());
        if (!faultyContent.isEmpty()) {
            // Either the declarations changed, or the bundle was built before
            // they existed and carries none of their JavaScript
            getLogger().info(
                    "Detected JavaScript declared by the JavaScript definitions, event data or event filters that the bundle does not carry");
            return true;
        }
        return false;
    }

    /**
     * Checks whether a frontend file that a JavaScript definition imports, of
     * the project or of a jar, is not what the bundle was built with. The files
     * are hashed in the stats under the same keys as the imports of the
     * application. They stay in the hashes, as a file can also be one of those
     * imports, which are checked later. An npm package is not hashed, as for
     * those imports, and neither is a file the stats have no hash for under the
     * path it is imported by.
     */
    private static boolean definitionImportsChanged(Options options,
            JsonNode frontendHashes, List<String> imports) {
        String resourcePath = "generated/jar-resources/";
        List<String> faultyContent = new ArrayList<>();
        for (String importPath : imports) {
            if (!importPath.startsWith(FrontendUtils.FRONTEND_FOLDER_ALIAS)) {
                continue;
            }
            String path = importPath;
            boolean inJar = path.contains(resourcePath);
            String key = inJar
                    ? path.substring(
                            path.indexOf(resourcePath) + resourcePath.length())
                    : path.substring(
                            FrontendUtils.FRONTEND_FOLDER_ALIAS.length());
            if (!frontendHashes.has(key)) {
                // A file the bundle hashes under another name, such as one
                // imported without its extension, or does not hash at all.
                // Whether the bundle carries the import at all is told by the
                // identifiers of the functions, which hash the imports.
                continue;
            }
            String content = inJar
                    ? FrontendBuildUtils.getJarResourceString(key,
                            options.getClassFinder())
                    : readFrontendFile(
                            new File(options.getFrontendDirectory(), key));
            if (content == null) {
                getLogger().info("No file found for '{}'", key);
                return true;
            }
            compareFrontendHashes(frontendHashes, faultyContent, key, content);
        }
        if (!faultyContent.isEmpty()) {
            logChangedFiles(faultyContent,
                    "Detected changed content for frontend files that JavaScript definitions import:");
            return true;
        }
        return false;
    }

    private static String readFrontendFile(File file) {
        try {
            return file.isFile() ? Files.readString(file.toPath()) : null;
        } catch (IOException e) {
            getLogger().debug("Could not read {}", file, e);
            return null;
        }
    }

    private static Map<String, String> getRemainingImports(
            List<String> jarImports, List<String> projectImports,
            JsonNode frontendHashes) {
        Map<String, String> remainingImportEntries = new HashMap<>();
        List<String> remainingKeys = JacksonUtils.getKeys(frontendHashes);

        remainingKeys.removeAll(jarImports);
        remainingKeys.removeAll(projectImports);

        if (!remainingKeys.isEmpty()) {
            for (String key : remainingKeys) {
                remainingImportEntries.put(key,
                        frontendHashes.get(key).asString());
            }
            return remainingImportEntries;
        }

        return Collections.emptyMap();
    }

    /**
     * Checks for possible changes in TS/JS files in frontend folder which are
     * referenced from other TS/JS files with 'import {foo} from 'Frontend/bar'.
     *
     * @param frontendDirectory
     *            folder with frontend resources in the project
     * @param remainingImports
     *            frontend resource imports listed in the bundle, but not found
     *            with class scanner.
     * @return true if changes detected, false otherwise
     * @throws IOException
     *             if exception is thrown while reading files content
     */
    private static boolean importedFrontendFilesChanged(File frontendDirectory,
            Map<String, String> remainingImports) throws IOException {
        if (!remainingImports.isEmpty()) {
            List<String> changed = new ArrayList<>();
            for (Map.Entry<String, String> importEntry : remainingImports
                    .entrySet()) {
                String filePath = importEntry.getKey();
                String expectedHash = importEntry.getValue();
                File frontendFile = new File(frontendDirectory, filePath);
                if (frontendFile.exists()) {
                    final String hash = calculateHash(
                            Files.readString(frontendFile.toPath()));
                    if (!expectedHash.equals(hash)) {
                        changed.add(filePath);
                    }
                }
            }
            if (!changed.isEmpty()) {
                logChangedFiles(changed, "Detected changed frontend files:");
                return true;
            }
        }
        return false;
    }

    private static String compareFrontendHashes(JsonNode frontendHashes,
            List<String> faultyContent, String frontendFilePath,
            String frontendFileContent) {
        final String contentHash = calculateHash(frontendFileContent);
        if (frontendHashes.has(frontendFilePath) && !frontendHashes
                .get(frontendFilePath).asString().equals(contentHash)) {
            faultyContent.add(frontendFilePath);
        } else if (!frontendHashes.has(frontendFilePath)) {
            getLogger().info("No hash info for '{}'", frontendFilePath);
            faultyContent.add(frontendFilePath);
        }
        return contentHash;
    }

    public static String calculateHash(String fileContent) {
        String content = fileContent.replaceAll("\\r\\n", "\n");
        return StringUtil.getHash(content, StandardCharsets.UTF_8);
    }

    private static boolean arrayContainsString(ArrayNode array, String string) {
        string = normalizeFrontendAlias(string);
        for (int i = 0; i < array.size(); i++) {
            if (string
                    .equals(normalizeFrontendAlias(array.get(i).asString()))) {
                return true;
            }
        }
        return false;
    }

    // The bundle may record an import of the frontend folder with the alias
    // or as a relative path
    private static String normalizeFrontendAlias(String importString) {
        return importString.replace(FrontendUtils.FRONTEND_FOLDER_ALIAS, "./");
    }

    public static String getStatsHash(JsonNode statsJson) {
        if (statsJson.has("packageJsonHash")) {
            return statsJson.get("packageJsonHash").asString();
        }

        return null;
    }

    public static String getPackageJsonHash(JsonNode packageJson) {
        if (packageJson != null && packageJson.has("vaadin")
                && packageJson.get("vaadin").has("hash")) {
            return packageJson.get("vaadin").get("hash").asString();
        }

        return null;
    }

    private static boolean hasFrameworkDependencyObjects(JsonNode packageJson) {
        return packageJson.has(NodeUpdater.VAADIN_DEP_KEY)
                && packageJson.get(NodeUpdater.VAADIN_DEP_KEY)
                        .has(NodeUpdater.DEPENDENCIES)
                && packageJson.has(NodeUpdater.DEPENDENCIES);
    }

    public static void logChangedFiles(List<String> frontendFiles,
            String message) {
        if (message == null || message.isEmpty()) {
            throw new IllegalArgumentException(
                    "Changed files message cannot be empty");
        }
        if (message.contains("{}")) {
            throw new IllegalArgumentException(
                    "Changed files message shouldn't include '{}' placeholder");
        }
        message += "\n{}";
        StringBuilder handledFiles = new StringBuilder();
        for (String file : frontendFiles) {
            handledFiles.append(" - ").append(file).append("\n");
        }
        getLogger().info(message, handledFiles);
    }

    public static URL getProdBundleResource(String filename,
            ClassFinder finder) {
        return finder.getResource(Constants.PROD_BUNDLE_JAR_PATH + filename);
    }

    /**
     * Checks if a new production bundle is needed by restoring re-bundle
     * checker result flag from a temporal file.
     *
     * @param resourceOutputFolder
     *            output directory for generated non-served resources
     * @return true if a new bundle is needed, false otherwise
     */
    public static boolean needsBundleBuild(File resourceOutputFolder) {
        final File needsBuildFile = new File(resourceOutputFolder,
                Constants.NEEDS_BUNDLE_BUILD_FILE);
        if (!needsBuildFile.exists()) {
            getLogger().error("Require bundle build due to missing '{}' file.",
                    Constants.NEEDS_BUNDLE_BUILD_FILE);
            return true;
        }
        try {
            String content = Files.readString(needsBuildFile.toPath());
            return Boolean.parseBoolean(content);
        } catch (IOException e) {
            getLogger().error(
                    "Failed to read re-bundle checker result from file", e);
            return true;
        } finally {
            FileIOUtils.deleteQuietly(needsBuildFile);
        }
    }

    private static void saveResultInFile(boolean needsBundle, Options options)
            throws IOException {
        File needsBuildFile = new File(options.getResourceOutputDirectory(),
                Constants.NEEDS_BUNDLE_BUILD_FILE);
        File targetDir = needsBuildFile.getParentFile();
        if (!targetDir.exists()) {
            targetDir.mkdirs();
        }
        Files.writeString(needsBuildFile.toPath(),
                Boolean.toString(needsBundle));
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(BundleValidationUtil.class);
    }
}
