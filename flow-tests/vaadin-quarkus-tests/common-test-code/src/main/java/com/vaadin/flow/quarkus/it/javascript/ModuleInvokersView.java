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
package com.vaadin.flow.quarkus.it.javascript;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.router.Route;

/**
 * Calls what JavaScript modules export, through {@code Page.executeModuleJs}
 * and through a {@code JsInvokers} definition with named imports. The proxy
 * reads the imports of each interface, repeated ones included, through
 * reflection.
 */
@Route("module-invokers")
public class ModuleInvokersView extends Div {

    public static final String GREET_ID = "greet";
    public static final String SHOUT_ID = "shout";
    public static final String JOIN_ID = "join";
    public static final String NAMED_IMPORTS_ID = "named-imports";
    public static final String RESULT_ID = "result";

    /**
     * Only extended, so not annotated with {@code @JsDefinition}. Its import is
     * the module its own method runs on.
     */
    @JsDefinitionImport(from = "./module-invokers.js")
    public interface ModuleJoinJs extends JsModuleInvokers {

        // Runs this.join($0, $1)
        PendingJavaScriptResult join(String first, String second);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./module-invokers.js")
    @JsDefinitionImport(from = "./module-helpers.js", namespace = "helpers")
    public interface ModuleGreetingJs extends ModuleJoinJs {

        // Runs this.greet($0, $1)
        void greet(Element element, String name);

        @JsExpression("$0.textContent = helpers.upper($1) + this.default.suffix")
        void shout(Element element, String text);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./module-helpers.js", defaultExport = "exclaim", exports = "upper")
    public interface NamedImportsJs extends JsInvokers {

        @JsExpression("this.textContent = exclaim(upper($0))")
        void show(String text);
    }

    public ModuleInvokersView() {
        Span result = new Span();
        result.setId(RESULT_ID);

        NativeButton greet = new NativeButton("Greet",
                event -> module().greet(result.getElement(), "module"));
        greet.setId(GREET_ID);

        NativeButton shout = new NativeButton("Shout",
                event -> module().shout(result.getElement(), "loud"));
        shout.setId(SHOUT_ID);

        NativeButton join = new NativeButton("Join", event -> module()
                .join("a", "b").then(String.class, result::setText));
        join.setId(JOIN_ID);

        NativeButton namedImports = new NativeButton("Named imports",
                event -> result.getElement().executeJs(NamedImportsJs.class)
                        .show("named"));
        namedImports.setId(NAMED_IMPORTS_ID);

        add(greet, shout, join, namedImports, result);
    }

    private static ModuleGreetingJs module() {
        return UI.getCurrent().getPage()
                .executeModuleJs(ModuleGreetingJs.class);
    }
}
