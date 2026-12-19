/**
 *    Copyright 2000-2026 Vaadin Ltd
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.vaadin.flow.gradle

import com.vaadin.experimental.FeatureFlags
import com.vaadin.flow.plugin.base.BuildFrontendUtil
import com.vaadin.flow.server.Constants
import com.vaadin.flow.server.frontend.BundleValidationUtil
import com.vaadin.flow.server.frontend.FrontendBuildUtils
import com.vaadin.flow.server.frontend.NodeTasks
import com.vaadin.flow.server.frontend.Options
import com.vaadin.flow.server.frontend.TaskCleanFrontendFiles
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner.FrontendDependenciesScannerFactory
import com.vaadin.flow.internal.FrontendUtils
import com.vaadin.flow.server.InitParameters
import com.vaadin.pro.licensechecker.LicenseChecker
import com.vaadin.pro.licensechecker.MissingLicenseKeyException
import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.Jar

/**
 * Task that builds the frontend bundle.
 *
 * It performs the following actions when creating a package:
 * * Update [Constants.PACKAGE_JSON] file with the [com.vaadin.flow.component.dependency.NpmPackage]
 * annotations defined in the classpath,
 * * Copy resource files used by flow from `.jar` files to the `node_modules`
 * folder
 * * Install dependencies by running `npm install`
 * * Update the [FrontendUtils.IMPORTS_NAME] file imports with the
 * [com.vaadin.flow.component.dependency.JsModule] [com.vaadin.flow.theme.Theme] and [com.vaadin.flow.component.dependency.JavaScript] annotations defined in
 * the classpath,
 * * Update [FrontendUtils.VITE_CONFIG] file.
 *
 * Uses Gradle incremental builds feature, i.e. Gradle skips this task if
 * all the inputs (config parameters, classpath, frontend sources) and outputs
 * (production bundle) are up-to-date and have the same values as for previous
 * build.
 */
@CacheableTask
public abstract class VaadinBuildFrontendTask : DefaultTask() {

    public companion object {
        public const val CACHED_BUILD_INFO_FILE: String = "cached-flow-build-info.json"
    }

    @get:Internal
    internal abstract val adapter: Property<GradlePluginAdapter>

    @ServiceReference("vaadinBuildFrontendToken")
    internal abstract fun getTokenService(): Property<BuildFrontendTokenService>

    @ServiceReference
    internal abstract fun getSvc(): Property<FrontendToolService>

    /**
     * The project's own compiled classes. Tracked with [Classpath] for
     * content-based change detection, since project classes are small and
     * change frequently.
     */
    @get:Classpath
    internal abstract val projectClassesDirs: ConfigurableFileCollection

    /**
     * User-written frontend source files, excluding the `generated/`
     * subdirectory and `index.html`. The `generated/` directory is
     * excluded because it is modified by this task's action. `index.html`
     * is excluded because the task creates it when missing; it is tracked
     * as an output instead so that user edits to it also invalidate the
     * up-to-date check (Gradle tracks output file content).
     */
    @get:InputFiles
    @get:Optional
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    internal abstract val frontendSourceFiles: ConfigurableFileCollection

    /**
     * The artifacts of other projects in the same build that this project
     * depends on. Tracked with [Classpath] for content-based change
     * detection: they are few, and they are usually rebuilt with the same
     * file name, so a change to their bytecode alone (e.g. the JavaScript of
     * a `@JsDefinition` interface) must still invalidate the bundle.
     *
     * A jar that differs on every build, e.g. because its manifest carries a
     * build timestamp, therefore reruns this task every time. Such attributes
     * can be left out of the comparison with Gradle's runtime classpath
     * normalization:
     * `normalization { runtimeClasspath { metaInf { ignoreAttribute("Build-Time") } } }`.
     */
    @get:Classpath
    internal abstract val projectDependencyFiles: ConfigurableFileCollection

    @get:Internal
    internal abstract val dependencyJarFiles: ConfigurableFileCollection

    /**
     * A lightweight fingerprint of the dependency JARs on the classpath
     * that do not come from other projects in the same build.
     * Using a fingerprint (name + size) instead of
     * [Classpath] content hashing avoids reading hundreds of JAR files
     * into memory, which can cause OOM on large projects (e.g. Spring Boot
     * with 200+ transitive dependencies).
     */
    @get:Input
    internal abstract val dependencyJarFingerprint: Property<String>

    /**
     * Defines an object containing all the scalar/config inputs of this task.
     */
    @get:Nested
    internal val inputProperties = adapter.zip(getSvc()) { adp, svc ->
        BuildFrontendInputProperties(adp, svc)
    }

    /**
     * Defines an object containing all the outputs of this task.
     */
    @get:Nested
    internal val outputProperties =
        adapter.map { BuildFrontendOutputProperties(it) }

    init {
        group = "Vaadin"
        description = "Builds the frontend bundle with vite"

        // Maven's task run in the LifecyclePhase.PROCESS_CLASSES phase

        // We need access to the produced classes and resources, to analyze
        // e.g. @CssImport annotations and to pick up frontend resources served
        // from the classpath (META-INF/resources/frontend). Ordering is
        // established granularly in configure(): after compilation via the
        // @Classpath `projectClassesDirs` input, and after resource processing
        // via an explicit dependency on the processResources task. We avoid
        // depending on the `classes` lifecycle task because, in production
        // mode, the bundle produced by this task is registered as an extra
        // `main` source set output directory (so it reaches the runtime
        // classpath and application archives), which makes `classes` depend on
        // this task - depending back on `classes` would form a cycle.

        // Make sure to run this task before the `war`/`jar` tasks, so that
        // vite bundle will end up packaged in the war/jar archive. The inclusion
        // rule itself is configured in the VaadinPlugin class.
        project.tasks.withType(Jar::class.java) { task: Jar ->
            task.mustRunAfter("vaadinBuildFrontend")
        }
    }

    internal fun configure(config: PluginEffectiveConfiguration) {
        adapter.set(GradlePluginAdapter(this, config, false))

        // vaadinBuildFrontend builds the optimized production bundle and
        // writes a flow-build-info.json token with productionMode=true; it
        // is only meaningful for production builds. Skip it in development
        // mode so that an explicit dependency on the task (e.g.
        // jar.dependsOn('vaadinBuildFrontend')) cannot overwrite the
        // development token and make the running application behave as in
        // production, and so the build does not fail because the
        // production-only token build service is not registered (the
        // service is registered by FlowPlugin only in production mode).
        val productionMode = config.productionMode
        onlyIf("Vaadin production mode is enabled") { productionMode.get() }

        // Frontend scanning reads resources served from the classpath (e.g.
        // META-INF/resources/frontend), so this task must run after the source
        // set resources have been processed. Compilation ordering is covered
        // by the @Classpath projectClassesDirs input. Depending on the
        // processResources task directly (rather than the `classes` lifecycle
        // task) avoids the production-mode dependency cycle described in the
        // constructor.
        dependsOn(config.processResourcesTaskName)

        // Track user-written frontend source files, excluding the
        // generated/ subdirectory (modified by this task) and index.html
        // (may be created by this task when missing; tracked as an output
        // in BuildFrontendOutputProperties instead).
        frontendSourceFiles.from(
            config.effectiveFrontendDirectory.map { frontendDir ->
                project.fileTree(frontendDir) {
                    it.exclude("generated/**")
                    it.exclude(FrontendUtils.INDEX_HTML)
                }
            }
        )

        // Set up classpath for incremental build tracking.
        // Project classes are tracked with @Classpath (content-based) since
        // they are small and change frequently.
        val sourceSetName = config.sourceSetName.get()
        projectClassesDirs.from(
            project.getSourceSet(sourceSetName).output.classesDirs
        )

        // Artifacts of other projects in the same build are tracked by
        // content, since they keep their file name when rebuilt. All other
        // dependency JARs are tracked with a lightweight fingerprint
        // (name + size) to avoid the memory cost of content-hashing
        // hundreds of JARs on large classpaths.
        val dependencyConfiguration =
            project.configurations.getByName(config.dependencyScope.get())
        projectDependencyFiles.from(
            dependencyConfiguration.incoming.artifactView {
                it.componentFilter { id -> id is ProjectComponentIdentifier }
            }.files
        )
        dependencyJarFiles.from(
            dependencyConfiguration.incoming.artifactView {
                it.componentFilter { id -> id !is ProjectComponentIdentifier }
            }.files.filter {
                it.name.endsWith(".jar", true)
            }
        )
        dependencyJarFingerprint.set(dependencyJarFiles.elements.map { jars ->
            jars.map { it.asFile }
                .sortedBy { it.name }
                .joinToString("\n") { "${it.name}:${it.length()}" }
        })
        doFirst {
            // Make sure the service is initialized, so its close method will be called at the end of the build.
            getTokenService().get()
        }
    }

    @TaskAction
    public fun vaadinBuildFrontend() {
        try {
            val config = adapter.get().config
            logger.info("Running the vaadinBuildFrontend task with effective configuration $config")
            // Propagate build info to the token file so that runNodeUpdater
            // and the frontend build have the configuration they need.
            BuildFrontendUtil.propagateBuildInfo(adapter.get())


            val options = Options(null, adapter.get().classFinder, config.npmFolder.get())
                .withFrontendDirectory(BuildFrontendUtil.getFrontendDirectory(adapter.get()))
                .withFrontendGeneratedFolder(config.generatedTsFolder.get())
            val cleanTask = TaskCleanFrontendFiles(options)

            val reactEnabled: Boolean = adapter.get().isReactEnabled()
                    && FrontendUtils.isReactRouterRequired(
                BuildFrontendUtil.getFrontendDirectory(adapter.get())
            )
            val featureFlags: FeatureFlags = FeatureFlags(
                adapter.get().createLookup(adapter.get().getClassFinder())
            )
            if (adapter.get().javaResourceFolder() != null) {
                featureFlags.setPropertiesLocation(adapter.get().javaResourceFolder())
            }
            val frontendDependencies: FrontendDependenciesScanner = FrontendDependenciesScannerFactory()
                .createScanner(
                    !adapter.get().optimizeBundle(),  adapter.get().getClassFinder(),
                    adapter.get().generateEmbeddableWebComponents(), featureFlags,
                    reactEnabled, true
                )

            // A dev server starting meanwhile would regenerate the frontend files
            // for development mode while the bundle is built from them
            NodeTasks.acquireProjectLock(config.npmFolder.get()).use {
                BuildFrontendUtil.runNodeUpdater(adapter.get(), frontendDependencies)

                if (adapter.get().generateBundle() && BundleValidationUtil.needsBundleBuild
                        (adapter.get().servletResourceOutputDirectory())) {
                    BuildFrontendUtil.runFrontendBuild(adapter.get())
                    if (cleanFrontendFiles()) {
                        cleanTask.execute()
                    }
                }
            }
            LicenseChecker.setStrictOffline(true)
            val (licenseRequired: Boolean, commercialBannerRequired: Boolean) = try {
                Pair(
                    BuildFrontendUtil.validateLicenses(
                        adapter.get(),
                        frontendDependencies
                    ), false
                )
            } catch (e: MissingLicenseKeyException) {
                logger.info(e.message)
                Pair(true, true)
            }

            BuildFrontendUtil.updateBuildFile(adapter.get(), licenseRequired, commercialBannerRequired
            )

            // Cache the production token file and delete the original so
            // that IDE runs default to development mode.  Jar/War tasks
            // restore the token from the cached copy in their doFirst
            // action (via BuildFrontendTokenService.ensureToken()).
            val tokenFile = BuildFrontendUtil.getTokenFile(adapter.get())
            val cachedTokenFile = outputProperties.get().getCachedBuildInfoFile()
            cachedTokenFile.parentFile.mkdirs()
            if (tokenFile.exists()) {
                tokenFile.copyTo(cachedTokenFile, overwrite = true)
                tokenFile.delete()
            }
        } finally {
            adapter.get().closeClassFinder()
        }
    }


    /**
     * Define if frontend files generated by bundle build should be cleaned or
     * not.
     *
     * The targeted frontend files are files that do not exist when
     * build-frontend target is executed.
     *
     * Extending mojo can override this method to return false so that any
     * frontend files created for the bundle build are not removed.
     *
     * @return `true` to remove created files, `false` to keep the files
     */
    protected open fun cleanFrontendFiles(): Boolean {
        if (FrontendBuildUtils.isHillaUsed(BuildFrontendUtil.getFrontendDirectory(adapter.get()),
                        adapter.get().classFinder)) {
            /*
             * Override this to not clean generated frontend files after the
             * build. For Hilla, the generated files can still be useful for
             * developers after the build. For example, a developer can use
             * {@code vite.generated.ts} to run tests with vitest in CI.
             */
            return false
        }
        return adapter.get().config.cleanFrontendFiles.get()
    }
}
