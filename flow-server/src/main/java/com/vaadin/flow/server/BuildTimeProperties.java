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
 * Names of the properties that configure how the application is built.
 * <p>
 * Only the Flow build tools read these properties, and only while they build
 * the application. Setting them at runtime has no effect. Runtime configuration
 * parameters are in {@link InitParameters}.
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
 * @since 25.5
 */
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

    private BuildTimeProperties() {
        // Only constants
    }
}
