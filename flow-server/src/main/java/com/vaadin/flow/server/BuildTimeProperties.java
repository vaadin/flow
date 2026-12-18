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

/**
 * Names of the properties that configure how the Maven and Gradle plugins build
 * the application.
 * <p>
 * Each constant names a {@code -D} system property for the build. The
 * documentation of each constant gives the exact property name, which plugins
 * read it, and the matching plugin parameter. The properties have no effect
 * when set at runtime. Runtime configuration parameters are in
 * {@link InitParameters}.
 *
 * @author Vaadin Ltd
 */
public final class BuildTimeProperties implements Serializable {

    /**
     * Property name for enabling a CI build for npm or pnpm. The install then
     * uses the existing lock file without updating it.
     * <p>
     * Read by the Maven and Gradle plugins. The plugin parameter is
     * {@code ciBuild}.
     */
    public static final String CI_BUILD = "vaadin.ci.build";

    /**
     * Property name for skipping the rebuild of the development bundle.
     * <p>
     * Read by the Maven plugin, where the parameter is
     * {@code skipDevBundleRebuild}. The Gradle plugin has only the
     * {@code skipDevBundleBuild} parameter and ignores this system property.
     */
    public static final String SKIP_DEV_BUNDLE_REBUILD = "vaadin.skip.dev.bundle";

    /**
     * Property name for forcing a build of the production bundle, even when a
     * default production bundle could be used.
     * <p>
     * Read by the Maven and Gradle plugins. The plugin parameter is
     * {@code forceProductionBuild}.
     */
    public static final String FORCE_PRODUCTION_BUILD = "vaadin.force.production.build";

    /**
     * Property name for building the application with a commercial banner,
     * shown when commercial components are used without a valid license key.
     * <p>
     * The Maven and Gradle plugins read the system property with the
     * {@code vaadin.} prefix, as {@code vaadin.commercialWithBanner}. The
     * plugin parameter is {@code commercialWithBanner}.
     */
    public static final String COMMERCIAL_WITH_BANNER = "commercialWithBanner";

    /**
     * Property name for cleaning the generated frontend files after the
     * frontend build.
     * <p>
     * Read by the Maven plugin, where the parameter is
     * {@code cleanFrontendFiles}. The Gradle plugin has only the
     * {@code cleanFrontendFiles} parameter and ignores this system property.
     */
    public static final String CLEAN_BUILD_FRONTEND_FILES = "vaadin.clean.build.frontend.files";

    private BuildTimeProperties() {
        // Only constants
    }
}
