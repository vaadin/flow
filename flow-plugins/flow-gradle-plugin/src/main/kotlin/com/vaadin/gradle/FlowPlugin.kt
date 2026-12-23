/**
 *    Copyright 2000-2026 Vaadin Ltd.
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

import com.vaadin.flow.plugin.base.BuildFrontendUtil
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.tasks.bundling.Jar
import org.gradle.util.GradleVersion

/**
 * The main class of the Vaadin Gradle Plugin.
 * @author mavi@vaadin.com
 */
public class FlowPlugin : Plugin<Project> {
    public companion object {
        public const val GRADLE_MINIMUM_SUPPORTED_VERSION: String = "8.14"
    }

    override fun apply(project: Project) {
        verifyGradleVersion()

        // we need Java Plugin conventions so that we can ensure the order of tasks
        project.pluginManager.apply(JavaPlugin::class.java)
        var extensionName = "vaadin"
        if (project.extensions.findByName(extensionName) != null) {
            // fixes https://github.com/vaadin/vaadin-gradle-plugin/issues/26
            extensionName = "vaadinPlatform"
        }
        project.extensions.create(extensionName, VaadinFlowPluginExtension::class.java)
        val config = PluginEffectiveConfiguration.get(project)

        project.tasks.apply {
            register("vaadinClean", VaadinCleanTask::class.java) {
                it.configure(config)
            }
            register("vaadinPrepareFrontend", VaadinPrepareFrontendTask::class.java) {
                it.configure(config)
            }
            register("vaadinBuildFrontend", VaadinBuildFrontendTask::class.java) {
                it.configure(config)
            }
            register("vaadinConvertPolymer", VaadinConvertPolymerTask::class.java) {
                it.configure(project, config)
            }
        }

        project.afterEvaluate {

            // auto-activate tasks: https://github.com/vaadin/vaadin-gradle-plugin/issues/48
            if (config.productionMode.get()) {
                // In production mode, vaadinBuildFrontend is self-contained
                // and performs its own frontend preparation, so there is no
                // need for vaadinPrepareFrontend to run beforehand.
                val buildFrontendTask = project.tasks.getByName("vaadinBuildFrontend")
                val buildAdapter = GradlePluginAdapter(buildFrontendTask, config, false)
                val vaadinServletResourcesDirectory =
                    buildAdapter.servletResourceOutputDirectory()
                val vaadinBuildFrontendOutputDirectory =
                    vaadinServletResourcesDirectory.parentFile?.parentFile

                if (vaadinBuildFrontendOutputDirectory != null) {
                    // Expose the production bundle (a task-owned tree laid out
                    // as META-INF/VAADIN/...) as an extra output directory of
                    // the source set. Through standard Gradle wiring this puts
                    // it on the runtime classpath - so in-place runners (e.g.
                    // gretty serving during a production build) find the bundle
                    // and the production flow-build-info.json - and packages it
                    // into every application archive (WEB-INF/classes for War,
                    // the archive root for a plain or Spring Boot executable
                    // jar), while archives that don't consume the source set
                    // output (sources/javadoc jars) stay frontend-free. builtBy
                    // wires every consumer to vaadinBuildFrontend, so no
                    // explicit task dependency is needed. The bundle stays out
                    // of build/resources/main, so vaadinBuildFrontend keeps its
                    // own declared output and remains build-cache correct.
                    project.getSourceSet(config.sourceSetName.get()).output.dir(
                        mapOf("builtBy" to buildFrontendTask),
                        vaadinBuildFrontendOutputDirectory
                    )
                }
            } else {
                // Add a new source-set folder for generated stuff, by default
                // `vaadin-generated`, so that the IDE picks it up and the
                // application can be run in place, e.g. in IntelliJ with Tomcat.
                // Development mode only: the flow-build-info.json that
                // vaadinPrepareFrontend writes there always has
                // productionMode=false, while in production vaadinBuildFrontend
                // generates the whole META-INF/VAADIN tree into its own output
                // directory. Copying the development token through
                // processResources as well would add a second, conflicting
                // META-INF/VAADIN/config/flow-build-info.json to the archive.
                it.getSourceSet(config.sourceSetName.get()).resources.srcDirs(
                    config.resourceOutputDirectory
                )

                // In development mode, vaadinPrepareFrontend is not
                // auto-triggered by default. Since Vaadin 25, the dev
                // server handles frontend preparation at runtime, so
                // running the task during every IDE-triggered build is
                // unnecessary and can interfere with the running Vite
                // dev server.
                // However, if alwaysExecutePrepareFrontend is set,
                // restore the old behavior and chain the task to
                // processResources.
                if (config.alwaysExecutePrepareFrontend.get()) {
                    project.tasks
                        .getByPath(config.processResourcesTaskName.get())
                        .dependsOn("vaadinPrepareFrontend")
                }
            }

            // vaadinPrepareFrontend is not part of the build by default, but
            // when a project invokes it explicitly its outputs are consumed by
            // these tasks: processResources reads the generated resources
            // folder, and vaadinBuildFrontend reads package.json and the lock
            // files. Declare the ordering - not a dependency, which would make
            // the task execute on every build - so that Gradle does not report
            // an implicit dependency validation problem.
            project.tasks.getByPath(config.processResourcesTaskName.get())
                .mustRunAfter("vaadinPrepareFrontend")
            project.tasks.getByName("vaadinBuildFrontend")
                .mustRunAfter("vaadinPrepareFrontend")

            val toolsService = project.gradle.sharedServices.registerIfAbsent(
                "vaadinTools",
                FrontendToolService::class.java
            ) {
                it.parameters.getToolsSettings().set(config.toolsSettings)
            }

            // make sure all dependent projects have finished building their jars, otherwise
            // the Vaadin classpath scanning will not work properly. See
            // https://github.com/vaadin/vaadin-gradle-plugin/issues/38
            // for more details.
            project.tasks.getByName("vaadinPrepareFrontend").dependsOn(
                project.configurations.getByName(config.dependencyScope.get()).jars
            ).usesService(toolsService)

            if (config.alwaysExecutePrepareFrontend.get()) {
                project.tasks.getByName("vaadinPrepareFrontend")
                    .doNotTrackState("State tracking is disabled. Use the 'alwaysExecutePrepareFrontend' plugin setting to enable the feature")
            }

            // In production mode, vaadinBuildFrontend performs frontend
            // preparation itself and needs dependent project jars to be
            // built for classpath scanning to work properly.
            val buildFrontendTask = project.tasks.getByName("vaadinBuildFrontend")
            buildFrontendTask.dependsOn(
                project.configurations.getByName(config.dependencyScope.get()).jars
            ).usesService(toolsService)
            if (config.alwaysExecuteBuildFrontend.get()) {
                buildFrontendTask
                    .doNotTrackState("State tracking is disabled. Use the 'alwaysExecuteBuildFrontend' plugin setting to enable the feature")
            }

            // Register a build service that restores the production token
            // file before builds and cleans it up when the build finishes.
            // The service is looked up by @ServiceReference on the task.
            if (config.productionMode.get()) {
                val buildAdapter = GradlePluginAdapter(buildFrontendTask, config, false)
                val cachedBuildInfoFile = java.io.File(
                    config.projectBuildDir.get(),
                    VaadinBuildFrontendTask.CACHED_BUILD_INFO_FILE
                )
                val tokenService = project.gradle.sharedServices.registerIfAbsent(
                    "vaadinBuildFrontendToken",
                    BuildFrontendTokenService::class.java
                ) {
                    it.parameters.getTokenFilePath().set(
                        BuildFrontendUtil.getTokenFile(buildAdapter).absolutePath
                    )
                    it.parameters.getCachedTokenFilePath().set(
                        cachedBuildInfoFile.absolutePath
                    )
                }
                // The token is restored only in doFirst, after Gradle has
                // fingerprinted the archive inputs, so its content is declared
                // as an input here. Otherwise a change that only affects the
                // build info leaves the archive UP-TO-DATE, or restores an
                // older one FROM-CACHE. A value input, not a file input, so
                // archives that don't package the bundle (e.g. sourcesJar)
                // need no dependency on vaadinBuildFrontend.
                val buildInfoContent = project.providers
                    .fileContents(project.layout.projectDirectory.file(
                        cachedBuildInfoFile.absolutePath))
                    .asText
                    .orElse("")
                // Ensure close() fires after vaadinBuildFrontend and
                // all Jar/War packaging tasks have completed.
                buildFrontendTask.usesService(tokenService)
                project.tasks.withType(Jar::class.java) { task: Jar ->
                    task.usesService(tokenService)
                    task.inputs.property("vaadinBuildInfo", buildInfoContent)
                    // Restore the production token before packaging in
                    // case it was deleted by a previous build's cleanup.
                    // Capture the service provider rather than the Project so
                    // the action stays compatible with the configuration cache.
                    task.doFirst {
                        tokenService.get().ensureToken()
                    }
                }
            }
        }
    }

    private fun verifyGradleVersion() {
        val currentVersion = GradleVersion.current();
        val supportedVersion =
            GradleVersion.version(GRADLE_MINIMUM_SUPPORTED_VERSION)
        if (currentVersion < supportedVersion) {
            throw GradleException(
                "Vaadin plugin requires Gradle ${GRADLE_MINIMUM_SUPPORTED_VERSION} or later. "
                        + "The current version is ${currentVersion.version}."
            )
        }
    }
}
