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
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.router.Route;

/**
 * The only view that reaches {@link OtherViewConnectorJs}, so an optimized
 * production build collects the definition from this route, while
 * {@link DeclaredJsModuleView} calls it without reaching it.
 */
@Route("declared-js-module-other")
public class DeclaredJsModuleOtherView extends Div {

    @JsDefinition
    @JsDefinitionImport(from = "./js-definition-other-view-connector.js")
    public interface OtherViewConnectorJs extends JsModuleInvokers {
        void initLazy(Element element);
    }

    public DeclaredJsModuleOtherView() {
        addAttachListener(event -> event.getUI().getPage()
                .executeModuleJs(OtherViewConnectorJs.class)
                .initLazy(getElement()));
    }
}
