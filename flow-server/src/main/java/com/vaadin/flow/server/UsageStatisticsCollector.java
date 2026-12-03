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
import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.ThemeUtils;
import com.vaadin.flow.internal.UsageStatistics;
import com.vaadin.flow.router.RouteData;
import com.vaadin.flow.router.internal.AbstractRouteRegistry;
import com.vaadin.flow.router.internal.RouteUtil;

/**
 * Collects the usage statistics of an application when it is started.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 */
class UsageStatisticsCollector implements Serializable {

    private static final String STATISTIC_KOTLIN = "kotlin";

    private static final String KOTLIN_METADATA_ANNOTATION = "kotlin.Metadata";

    private static final String STATISTIC_THEME_ANNOTATION = "flow/theme-annotation";

    private static final String STATISTIC_MODULE_PATH = "flow/module-path";

    private UsageStatisticsCollector() {
        // Only static methods here, no need to create an instance
    }

    /**
     * Collects the usage statistics of the given service.
     * <p>
     * Statistics are only gathered in development mode.
     *
     * @param service
     *            the service to collect the statistics of
     */
    static void collect(VaadinService service) {
        collect(service, VaadinService.class.getModule());
    }

    /**
     * Collects the usage statistics of the given service, with Flow loaded in
     * the given module.
     *
     * @param service
     *            the service to collect the statistics of
     * @param flowModule
     *            the module that Flow's classes are loaded in
     */
    static void collect(VaadinService service, Module flowModule) {
        DeploymentConfiguration configuration = service
                .getDeploymentConfiguration();
        if (configuration.isProductionMode()) {
            return;
        }
        List<RouteData> routeDataList = service.getRouteRegistry()
                .getRegisteredRoutes();
        if (!routeDataList.isEmpty()) {
            addRouterUsageStatistics();
        }
        addAutoLayoutUsageStatistics(service);
        addKotlinUsageStatistics(routeDataList);
        addFrontendToolUsageStatistics(configuration);
        addThemeAnnotationUsageStatistics(service);
        addContentSecurityPolicyModeUsageStatistics(configuration);
        addModulePathUsageStatistics(flowModule);
    }

    /**
     * Reports whether Flow runs from the module path, that is as a named JPMS
     * module, rather than from the class path, where it belongs to the unnamed
     * module.
     *
     * @param flowModule
     *            the module that Flow's classes are loaded in
     */
    private static void addModulePathUsageStatistics(Module flowModule) {
        if (flowModule.isNamed()) {
            UsageStatistics.markAsUsed(STATISTIC_MODULE_PATH, null);
        }
    }

    /**
     * Reports the configured {@link ContentSecurityPolicyMode} as a
     * {@code flow/csp-<mode>} entry, also when it is
     * {@link ContentSecurityPolicyMode#OFF}, so that the share of applications
     * using each mode can be measured.
     *
     * @param configuration
     *            the deployment configuration to read the mode from
     */
    private static void addContentSecurityPolicyModeUsageStatistics(
            DeploymentConfiguration configuration) {
        // A mocked configuration returns null instead of the default OFF
        ContentSecurityPolicyMode mode = Objects.requireNonNullElse(
                configuration.getContentSecurityPolicyMode(),
                ContentSecurityPolicyMode.OFF);
        UsageStatistics.markAsUsed(
                "flow/csp-" + mode.name().toLowerCase(Locale.ROOT), null);
    }

    /**
     * Reports usage of the deprecated {@code @Theme} annotation on the
     * application shell.
     * <p>
     * The theme name is not reported, as it is chosen by the application.
     *
     * @param service
     *            the service to collect the statistics of
     */
    private static void addThemeAnnotationUsageStatistics(
            VaadinService service) {
        if (ThemeUtils.getThemeAnnotation(service.getContext()).isPresent()) {
            UsageStatistics.markAsUsed(STATISTIC_THEME_ANNOTATION, null);
        }
    }

    private static void addFrontendToolUsageStatistics(
            DeploymentConfiguration configuration) {
        if (configuration.isPnpmEnabled()) {
            UsageStatistics.markAsUsed("flow/pnpm", null);
        }
        if (configuration.isBunEnabled()) {
            UsageStatistics.markAsUsed("flow/bun", null);
        }
    }

    private static void addRouterUsageStatistics() {
        if (UsageStatistics.getEntries().anyMatch(
                e -> Constants.STATISTIC_ROUTING_CLIENT.equals(e.getName()))) {
            UsageStatistics.removeEntry(Constants.STATISTIC_ROUTING_CLIENT);
            UsageStatistics.markAsUsed(Constants.STATISTIC_ROUTING_HYBRID,
                    Version.getFullVersion());
        } else if (UsageStatistics.getEntries()
                .noneMatch(e -> Constants.STATISTIC_FLOW_BOOTSTRAPHANDLER
                        .equals(e.getName()))) {
            UsageStatistics.markAsUsed(Constants.STATISTIC_ROUTING_SERVER,
                    Version.getFullVersion());
        }
        UsageStatistics.markAsUsed(Constants.STATISTIC_HAS_FLOW_ROUTE, null);
    }

    private static void addAutoLayoutUsageStatistics(VaadinService service) {
        if (service.getRouteRegistry() instanceof AbstractRouteRegistry registry
                && RouteUtil.hasAutoLayout(registry)) {
            UsageStatistics.markAsUsed(Constants.STATISTIC_HAS_AUTO_LAYOUT,
                    null);
            if (RouteUtil.hasClientRouteWithAutoLayout(
                    service.getDeploymentConfiguration())) {
                UsageStatistics.markAsUsed(
                        Constants.STATISTIC_HAS_CLIENT_ROUTE_WITH_AUTO_LAYOUT,
                        null);
            }
            if (RouteUtil.hasServerRouteWithAutoLayout(registry)) {
                UsageStatistics.markAsUsed(
                        Constants.STATISTIC_HAS_SERVER_ROUTE_WITH_AUTO_LAYOUT,
                        null);
            }
        }
    }

    /**
     * Reports Kotlin usage if any of the application's views is written in
     * Kotlin.
     * <p>
     * Kotlin on the classpath is not enough, as kotlin-stdlib is a common
     * transitive dependency of Java-only projects. Instead, the routing targets
     * and their layouts are checked for the annotation that the Kotlin compiler
     * adds to every class it compiles.
     *
     * @param routeDataList
     *            the routes registered for the application
     */
    private static void addKotlinUsageStatistics(
            List<RouteData> routeDataList) {
        routeDataList.stream()
                .flatMap(routeData -> Stream.concat(
                        Stream.of(routeData.getNavigationTarget()),
                        routeData.getParentLayouts().stream()))
                .map(UsageStatisticsCollector::getKotlinMetadata)
                .filter(Objects::nonNull).findFirst()
                .ifPresent(metadata -> UsageStatistics
                        .markAsUsed(STATISTIC_KOTLIN, getKotlinVersion(
                                metadata.annotationType().getClassLoader())));
    }

    /**
     * Gets the {@code kotlin.Metadata} annotation of the given class, if the
     * class was compiled by the Kotlin compiler.
     * <p>
     * The annotation is looked up by name, as Flow does not depend on
     * kotlin-stdlib.
     *
     * @param clazz
     *            the class to check
     * @return the Kotlin metadata annotation, or {@code null} if the class was
     *         not compiled from Kotlin
     */
    private static Annotation getKotlinMetadata(Class<?> clazz) {
        return Stream.of(clazz.getAnnotations())
                .filter(annotation -> KOTLIN_METADATA_ANNOTATION
                        .equals(annotation.annotationType().getName()))
                .findFirst().orElse(null);
    }

    /**
     * Resolves the version of kotlin-stdlib in use.
     *
     * @param kotlinClassLoader
     *            the class loader that provides the Kotlin classes
     * @return the Kotlin version, or {@code unknown} if it cannot be resolved
     */
    private static String getKotlinVersion(ClassLoader kotlinClassLoader) {
        try {
            Class<?> kotlinVersion = Class.forName("kotlin.KotlinVersion", true,
                    kotlinClassLoader);
            return kotlinVersion.getField("CURRENT").get(null).toString();
        } catch (Exception e) { // NOSONAR
            getLogger().debug("Cannot resolve the Kotlin version", e);
            return "unknown";
        }
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(UsageStatisticsCollector.class);
    }
}
