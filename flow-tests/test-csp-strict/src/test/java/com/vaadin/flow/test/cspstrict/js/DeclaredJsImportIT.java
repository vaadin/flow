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
package com.vaadin.flow.test.cspstrict.js;

import org.junit.jupiter.api.Assertions;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.test.cspstrict.AbstractCspStrictIT;
import com.vaadin.testbench.BrowserTest;

public class DeclaredJsImportIT extends AbstractCspStrictIT {

    @Override
    protected String getTestPath() {
        return "/declared-js-import";
    }

    @BrowserTest
    public void importedModule_isLoadedWithTheView() {
        open();

        Assertions.assertEquals(Boolean.TRUE,
                executeScript("return window.jsDefinitionImportLoaded"),
                "the module should be loaded with the view that calls it");

        $(NativeButtonElement.class).id("run").click();

        waitUntil(ExpectedConditions.textToBe(By.id("status"),
                "DESCRIBED IMPORTED true from add-on"));
        assertNoCspViolations();
    }

    @BrowserTest
    public void snippet_callsTheExportOfTheModuleLoadedWithTheView() {
        open();

        $(NativeButtonElement.class).id("run-snippet").click();

        waitUntil(ExpectedConditions.textToBe(By.id("snippet-status"),
                "IMPORTED BY SNIPPET"));
        assertNoCspViolations();
    }

    @BrowserTest
    public void moduleDefinition_callsTheExportsOfTheModuleLoadedWithTheView() {
        open();

        Assertions.assertEquals(Boolean.TRUE,
                executeScript("return window.jsDefinitionModuleLoaded"),
                "the module should be loaded with the view that calls it");
        Assertions.assertNotEquals(Boolean.TRUE,
                executeScript("return window.jsDefinitionConnectorLoaded"),
                "the module of another view should not be loaded");

        $(NativeButtonElement.class).id("run-module").click();
        waitUntil(ExpectedConditions.textToBe(By.id("module-status"),
                "initialized by export"));

        $(NativeButtonElement.class).id("run-module-expression").click();
        waitUntil(ExpectedConditions.textToBe(By.id("module-status"),
                "initialized by expression from add-on"));
        assertNoCspViolations();
    }
}
