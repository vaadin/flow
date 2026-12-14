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
package com.vaadin.quarkus.deployment.vaadinplugin;

import java.nio.file.Path;
import java.util.Map;

import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.bootstrap.prebuild.CodeGenException;
import io.quarkus.bootstrap.workspace.WorkspaceModule;
import io.quarkus.deployment.CodeGenContext;
import io.quarkus.deployment.CodeGenProvider;
import io.smallrye.config.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Workaround to collect workspace info when it is not available at build time.
 * <p>
 * During a normal build, workspace information is available only if the
 * {@code quarkus.bootstrap.workspace-discovery} property is set to
 * {@code true}. This class gets executed during the code generation phase, so
 * it has access to the workspace details and can persist them to make them
 * available to subsequent build steps.
 */
public class WorkspaceInfoCollector implements CodeGenProvider {

    private static final Logger LOGGER = LoggerFactory
            .getLogger(WorkspaceInfoCollector.class);
    private WorkspaceModule module;

    @Override
    public String providerId() {
        return "vaadin-plugin-workspace-info";
    }

    @Override
    public String inputDirectory() {
        return "";
    }

    @Override
    public void init(ApplicationModel model, Map<String, String> properties) {
        module = model.getApplicationModule();
    }

    // CodeGenProvider passes a SmallRye Config in Quarkus 4 and a MicroProfile
    // Config in Quarkus 3. Each overload implements the method of one major,
    // so neither has @Override and one class works with both. The interface
    // method has a default, so WorkspaceInfoCollectorTest calls it through
    // the interface to catch a signature that no longer matches, and looks up
    // each overload by exact signature to catch a missing one.

    /**
     * Decides whether to collect the workspace information, as called by
     * Quarkus 4.
     *
     * @param sourceDir
     *            the source directory, not used
     * @param config
     *            the build configuration
     * @return {@code true} to collect the workspace information
     */
    // sourceDir is part of the CodeGenProvider signature.
    @SuppressWarnings("java:S1172")
    public boolean shouldRun(Path sourceDir, Config config) {
        return shouldRun(config);
    }

    /**
     * Decides whether to collect the workspace information, as called by
     * Quarkus 3.
     *
     * @param sourceDir
     *            the source directory, not used
     * @param config
     *            the build configuration
     * @return {@code true} to collect the workspace information
     */
    // Overrides only in Quarkus 3, so @Override would not compile in Quarkus 4.
    @SuppressWarnings({ "java:S1161", "java:S1172" })
    public boolean shouldRun(Path sourceDir,
            org.eclipse.microprofile.config.Config config) {
        return shouldRun(config);
    }

    private boolean shouldRun(org.eclipse.microprofile.config.Config config) {
        if (module == null) {
            LOGGER.debug(
                    "Workspace information for Vaadin embedded plugin not collected because module details are not available");
            return false;
        }
        if (!config.getOptionalValue("vaadin.build.enabled", Boolean.class)
                .orElse(true)) {
            LOGGER.info(
                    "Workspace information for Vaadin embedded plugin not collected because Vaadin embedded plugin is disabled");
            return false;
        }
        if (config.getOptionalValue("quarkus.bootstrap.workspace-discovery",
                Boolean.class).orElse(false)) {
            LOGGER.debug(
                    "Workspace information for Vaadin embedded plugin not collected because workspace information already available at build time");
            return false;
        }
        return true;
    }

    @Override
    public boolean trigger(CodeGenContext context) throws CodeGenException {
        if (module != null) {
            LOGGER.info("Collecting workspace information for Vaadin plugin");
            try {
                WorkspaceInfo.save(module, context.workDir());
            } catch (Exception e) {
                throw new CodeGenException(
                        "Failed to store workspace information for Vaadin plugin",
                        e);
            }
        }
        return false;
    }

}
