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
package com.vaadin.flow.plugin.base;

import java.io.File;
import java.util.function.Consumer;

import com.vaadin.flow.server.ContentSecurityPolicyMode;

/**
 * Gives access to plugin-specific implementations and configurations.
 *
 */
public interface PluginAdapterBuild extends PluginAdapterBase {

    /**
     * Defines the project frontend directory from where resources should be
     * copied from for use with webpack.
     *
     * @return {@link File}
     */

    File frontendResourcesDirectory();

    /**
     * Whether to generate a bundle from the project frontend sources or not.
     *
     * @return boolean
     */

    boolean generateBundle();

    /**
     * Whether to generate embeddable web components from WebComponentExporter
     * inheritors.
     *
     * @return boolean
     */

    boolean generateEmbeddableWebComponents();

    /**
     * Whether to use byte code scanner strategy to discover frontend
     * components.
     *
     * @return boolean
     */
    boolean optimizeBundle();

    /**
     * Whether to run <code>npm install</code> after updating dependencies.
     *
     * @return boolean
     */
    boolean runNpmInstall();

    /**
     * Setting this to true will run {@code npm ci} instead of
     * {@code npm install} when using npm.
     *
     * If using pnpm or bun, the installation will be run with
     * {@code --frozen-lockfile} parameter.
     *
     * This makes sure that the package lock file will not be overwritten.
     *
     * @return true if ci build should be enabled
     */
    boolean ciBuild();

    /**
     * Setting this to {@code true} will force a build of the production build
     * even if there is a default production bundle that could be used.
     *
     * Created production bundle optimization is defined by
     * {@link #optimizeBundle} parameter.
     *
     * @return {@code true} to force the production build
     */
    boolean forceProductionBuild();

    /**
     * Gets the Content Security Policy mode that the production build is for.
     * The build writes it to the build info file, and the application runs with
     * it in production mode.
     * <p>
     * With {@link ContentSecurityPolicyMode#OFF OFF}, JavaScript that the
     * server can send to the browser as a string, such as the functions of a
     * {@code @JsDefinition} interface, is no reason to build a production
     * bundle. With another mode, the bundle has all JavaScript that the
     * application uses.
     *
     * @return the Content Security Policy mode,
     *         {@link ContentSecurityPolicyMode#OFF OFF} by default
     */
    default ContentSecurityPolicyMode contentSecurityPolicy() {
        return ContentSecurityPolicyMode.OFF;
    }

    /**
     * Setting this to {@code false} will skip compression of the bundle.
     * {@code true} by default.
     *
     * @return {@code true} if the bundle should be compressed
     */
    boolean compressBundle();

    /**
     * Checks if the artifact defined by given coordinates is a dependency of
     * the project, present at runtime.
     * <p>
     *
     * If the dependency is missing or in invalid scope, the method produces a
     * message containing the necessary instructions to fix the project and
     * notifies the caller by invoking the provided message consumer, if
     * present.
     *
     * @param groupId
     *            dependency groupId, not {@literal null}.
     * @param artifactId
     *            dependency artifactId, not {@literal null}.
     * @param missingDependencyMessageConsumer
     *            a consumer for missing dependency message produced by the
     *            adapter.
     * @return {@literal true} if the given coordinates identify a project
     *         dependency present at runtime, otherwise {@literal false}.
     */
    boolean checkRuntimeDependency(String groupId, String artifactId,
            Consumer<String> missingDependencyMessageConsumer);

    /**
     * The resources output directory for META-INF/resources in the classes
     * output directory.
     *
     * @return the META-INF/resources directory, usually
     *         {output}/classes/META-INF/resources
     */
    File resourcesOutputDirectory();

    /**
     * Minimum age (in days) a frontend package version must have before npm,
     * pnpm or bun is allowed to install it, as a mitigation against malicious
     * packages briefly published to the registry. {@code 0} disables the check.
     * <p>
     * When {@code null}, the value configured for npm or pnpm itself
     * ({@code .npmrc} or {@code pnpm-workspace.yaml}) is used, defaulting to
     * one day if there is none. The configuration of bun cannot be read, so the
     * default always applies for it.
     *
     * @return the minimum allowed age in days, {@code 0} when disabled, or
     *         {@code null} when not configured
     */
    default Integer minimumFrontendPackageAgeDays() {
        return null;
    }
}
