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
package com.vaadin.viteapp.views.dynamicimport;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.Route;

/**
 * Loads a module of this jar's {@code META-INF/frontend} with a dynamic import
 * declared as an add-on declares it.
 */
@Route(DynamicImportView.ROUTE)
public class DynamicImportView extends Div {

    public static final String ROUTE = "dynamic-import";

    public static final String LOADED_ID = "addon-module-loaded";

    @JsDefinition
    public interface AddonModuleJs extends JsSnippets {
        @JsExpression("return import('./dynamic-import/addon-module.js');")
        JsFunction load();
    }

    public DynamicImportView() {
        setText("Dynamic import");
        addAttachListener(event -> event.getUI().getPage()
                .addDynamicImport(JsSnippets.of(AddonModuleJs.class).load()));
    }
}
