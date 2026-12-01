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

import java.net.MalformedURLException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;

class UpdateImportsWithFullCPScannerTest extends AbstractUpdateImportsTest {

    @Override
    protected FrontendDependenciesScanner getScanner(ClassFinder finder) {
        return new FrontendDependenciesScanner.FrontendDependenciesScannerFactory()
                .createScanner(true, finder, true, null, true, false);
    }

    @Test
    void assertFullSortOrder() throws MalformedURLException {
        List<String> expectedJsModuleImports = new ArrayList<>();
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-mixed-component.js';");
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-something-else.js';");
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-something-else';");
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-custom-themed-component.js';");
        expectedJsModuleImports.add("import 'Frontend/local-p3-template.js';");
        expectedJsModuleImports.add("import 'jsmodule/h.js';");
        expectedJsModuleImports.add("import 'jsmodule/g.js';");
        super.assertFullSortOrder(expectedJsModuleImports);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./connector.js")
    public interface ConnectorJs extends JsModuleInvokers {
        void initLazy(String id);
    }

    @Test
    void moduleDefinition_modulesRegisteredWhenTheApplicationLoads()
            throws Exception {
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./connector.js");
        updater = new UpdateImports(
                createOptions(getClassFinder(ConnectorJs.class, UI.class)));
        updater.run();

        List<String> mainLines = updater.getOutput()
                .get(FrontendUtils.getFlowGeneratedImports(frontendDirectory));
        assertOnce(
                "import * as $jsDefinitionModule_0 from \"Frontend/connector.js\";",
                mainLines);
        assertOnce(
                "window.Vaadin.Flow.jsDefinitionModules[\"Frontend/connector.js\"] = $jsDefinitionModule_0;",
                mainLines);
    }
}
