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

/**
 * Names of the properties that configure how the Maven and Gradle plugins build
 * the application.
 * <p>
 * Pass them as {@code -D} system properties to the build. The Maven plugin also
 * has a parameter with a different name for each of them. They have no effect
 * when set at runtime. Runtime configuration parameters are in
 * {@link InitParameters}.
 *
 * @author Vaadin Ltd
 */
public final class BuildTimeProperties {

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
     * <p>
     * The build plugins read it with the {@code vaadin.} prefix.
     */
    public static final String COMMERCIAL_WITH_BANNER = "commercialWithBanner";

    /**
     * Property name for cleaning the generated frontend files after the
     * frontend build.
     */
    public static final String CLEAN_BUILD_FRONTEND_FILES = "vaadin.clean.build.frontend.files";

    private BuildTimeProperties() {
        // Only constants
    }
}
