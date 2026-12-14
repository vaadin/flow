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
package com.vaadin.flow.quarkus.it;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.component.html.testbench.SpanElement;
import com.vaadin.flow.quarkus.it.javascript.ModuleInvokersView;
import com.vaadin.flow.test.AbstractChromeIT;

@QuarkusIntegrationTest
class ModuleInvokersIT extends AbstractChromeIT {

    @Override
    protected String getTestPath() {
        return "/module-invokers";
    }

    @Test
    void callExportWithoutExpression_moduleIsThis() {
        assertResult(ModuleInvokersView.GREET_ID, "Hello, module");
    }

    @Test
    void callExpressionWithNamespaceImport_bothModulesUsed() {
        assertResult(ModuleInvokersView.SHOUT_ID, "LOUD!");
    }

    @Test
    void callInheritedMethod_importOfDeclaringInterfaceUsed() {
        assertResult(ModuleInvokersView.JOIN_ID, "a+b");
    }

    @Test
    void callJsInvokersWithNamedImports_exportsUsed() {
        assertResult(ModuleInvokersView.NAMED_IMPORTS_ID, "NAMED!");
    }

    private void assertResult(String buttonId, String expected) {
        open();

        $(NativeButtonElement.class).id(buttonId).click();

        SpanElement result = $(SpanElement.class)
                .id(ModuleInvokersView.RESULT_ID);
        waitUntil(driver -> expected.equals(result.getText()));
    }
}
