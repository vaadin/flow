/*
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.gradle

import com.vaadin.flow.plugin.base.BuildFrontendUtil
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Checks the Vaadin license for a production build.
 *
 * `vaadinBuildFrontend` depends on this task. The task has no outputs and is
 * not cached, so the license is checked on every production build, also when
 * `vaadinBuildFrontend` itself is up-to-date or restored from the build cache.
 * The task is skipped in development mode.
 */
@DisableCachingByDefault(because = "The license must be checked on every build")
public abstract class VaadinValidateLicenseTask : DefaultTask() {

    init {
        group = "Vaadin"
        description = "Checks the Vaadin license for a production build"
    }

    @get:Internal
    internal abstract val adapter: Property<GradlePluginAdapter>

    internal fun configure(config: PluginEffectiveConfiguration) {
        adapter.set(GradlePluginAdapter(this, config, false))
        // vaadinBuildFrontend is skipped in development mode, but Gradle
        // still runs its dependencies, e.g. with jar.dependsOn('vaadinBuildFrontend')
        val productionMode = config.productionMode
        onlyIf("Vaadin production mode is enabled") { productionMode.get() }
    }

    @TaskAction
    public fun validateLicense() {
        BuildFrontendUtil.validateProductionLicense()
    }
}
