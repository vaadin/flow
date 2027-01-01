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
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.helpers.NOPLogger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.server.frontend.scanner.CssData;

/**
 * Collect generated-flow-imports content for project to use to determine if a
 * development or production bundle has the imports the application uses, and if
 * an application's own bundle has imports it no longer uses.
 * <p>
 * Only used when checking if a bundle needs to be rebuilt.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 24.0
 */
public class GenerateMainImports extends AbstractUpdateImports {
    private JsonNode statsJson;
    private Map<File, List<String>> output;

    public GenerateMainImports(Options options, JsonNode statsJson) {
        super(options);
        this.statsJson = statsJson;
    }

    public List<String> getLines() {
        if (output == null) {
            return Collections.emptyList();
        }
        return merge(output);
    }

    @Override
    protected void writeOutput(Map<File, List<String>> outputFiles) {
        this.output = outputFiles;
    }

    @Override
    protected boolean addCssLines(Collection<String> lines, CssData cssData,
            int i) {
        super.addCssLines(lines, cssData, i);
        // CSS files in 'generated/jar-resources' are not generated at this
        // moment, so not let the application interrupt and continue with
        // checking the dev-bundle
        return true;
    }

    @Override
    protected Logger getLogger() {
        // Do not log file not found etc. for the generator.
        return NOPLogger.NOP_LOGGER;
    }

    @Override
    protected boolean inMemoryCollection() {
        return true;
    }

    @Override
    protected String getImportsNotFoundMessage() {
        return "";
    }

    @Override
    protected boolean importedFileExists(String importName) {
        if (super.importedFileExists(importName)) {
            return true;
        }
        // Accept import name change if import is in bundle.
        // Basically it means theme file import path like:
        // "@vaadin/accordion/theme/lumo/accordion.js" instead of
        // "@vaadin/accordion/src/accordion.js"
        return bundleHasImport(importName);
    }

    @Override
    boolean nodeModuleExists(String importedPath) {
        // node_modules is only installed when the bundle is built, so an
        // import that a frontend file makes into it is found in the bundle
        return super.nodeModuleExists(importedPath)
                || bundleHasImport(importedPath);
    }

    private boolean bundleHasImport(String importName) {
        ArrayNode statsBundle = statsJson.has("bundleImports")
                ? (ArrayNode) statsJson.get("bundleImports")
                : JacksonUtils.createArrayNode();
        importName = importName.replace("Frontend/", "./");

        for (int i = 0; i < statsBundle.size(); i++) {
            if (importName.equals(statsBundle.get(i).textValue()
                    .replace("Frontend/", "./"))) {
                return true;
            }
        }
        return false;
    }
}
