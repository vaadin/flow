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

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.Route;

/**
 * Runs JavaScript that calls functions exported by a module of the frontend
 * folder and by a frontend resource (copied by the build like the frontend
 * files of jars), both imported through {@link JsDefinitionImport}: the modules
 * are in chunks of the bundle that are loaded the first time the definition is
 * called. Also calls an export of a module, with the module as
 * <code>this</code>, through {@link JsModuleInvokers}, and passes a snippet
 * that calls an export to a call.
 */
@Route("declared-js-import")
public class DeclaredJsImportView extends Div {

    @JsDefinition
    @JsDefinitionImport(from = "./js-definition-import.js", defaultExport = "describe", exports = "shout")
    @JsDefinitionImport(from = "./js-definition-import.js", namespace = "module")
    @JsDefinitionImport(from = "./js-definition-import-addon.js", exports = "suffix")
    interface ImportingStatusJs extends JsInvokers {

        @JsExpression("this.textContent = suffix(shout(describe($0)) + ' ' + (module.shout === shout));")
        void setStatus(String status);

        // Hides an imported name. Only declared: a clash with the import
        // would stop the whole file of definitions from parsing.
        @JsExpression("const module = this; module.dataset.shadowed = 'true';")
        void markShadowed();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./js-definition-module.js")
    @JsDefinitionImport(from = "./js-definition-import-addon.js", exports = "suffix")
    interface ModuleJs extends JsModuleInvokers {

        // Runs this.initLazy($0, $1) on the module
        void initLazy(Element element, String text);

        @JsExpression("this.initLazy($0, suffix($1));")
        void initWithSuffix(Element element, String text);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./js-definition-import.js", exports = "shout")
    interface ShoutingJs extends JsSnippets {

        @JsExpression("return shout($0 + ' ' + text);")
        @JsFunctionParameterNames("text")
        JsFunction createShouter(String prefix);
    }

    @JsDefinition
    interface FormattedStatusJs extends JsInvokers {

        @JsExpression("this.textContent = $0('by snippet');")
        void setStatus(JsFunction format);
    }

    public DeclaredJsImportView() {
        Span status = new Span("waiting");
        status.setId("status");
        NativeButton run = new NativeButton("Run", event -> status.getElement()
                .executeJs(ImportingStatusJs.class).setStatus("imported"));
        run.setId("run");
        add(run, status);

        Span moduleStatus = new Span("waiting");
        moduleStatus.setId("module-status");
        NativeButton runModule = new NativeButton("Run module",
                event -> event.getSource().getUI().orElseThrow().getPage()
                        .executeModuleJs(ModuleJs.class)
                        .initLazy(moduleStatus.getElement(), "by export"));
        runModule.setId("run-module");
        NativeButton runModuleExpression = new NativeButton(
                "Run module expression",
                event -> event.getSource().getUI().orElseThrow().getPage()
                        .executeModuleJs(ModuleJs.class).initWithSuffix(
                                moduleStatus.getElement(), "by expression"));
        runModuleExpression.setId("run-module-expression");
        add(runModule, runModuleExpression, moduleStatus);

        Span snippetStatus = new Span("waiting");
        snippetStatus.setId("snippet-status");
        NativeButton runSnippet = new NativeButton("Run snippet",
                event -> snippetStatus.getElement()
                        .executeJs(FormattedStatusJs.class)
                        .setStatus(JsSnippets.of(ShoutingJs.class)
                                .createShouter("imported")));
        runSnippet.setId("run-snippet");
        add(runSnippet, snippetStatus);
    }
}
