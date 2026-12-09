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
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.router.Route;

/**
 * Sets up a connector on an element through {@link JsModuleInvokers} and uses
 * it from the next call of the same response: when the view is shown, which
 * loads the module, and later, when it is loaded. The elements are already in
 * the page when the calls run, so the client runs the calls one after the
 * other, and the second one only finds the connector if the first one did not
 * wait for its module. Also calls a definition that only a view not shown
 * reaches, whose module is not loaded before that call. Also sets up a
 * connector with an initializer that calls a module no call has loaded yet.
 */
@Route("declared-js-module")
public class DeclaredJsModuleView extends Div {

    @JsDefinition
    @JsDefinitionImport(from = "./js-definition-connector.js")
    interface ConnectorJs extends JsModuleInvokers {
        void initLazy(Element element);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./js-definition-initializer-connector.js")
    interface InitializerConnectorJs extends JsModuleInvokers {
        void initLazy(Element element);
    }

    @JsDefinition
    interface ConnectedJs extends JsInvokers {
        @JsExpression("this.$connector.setStatus($0)")
        void setStatus(String status);
    }

    public DeclaredJsModuleView() {
        addAttachListener(event -> connect(event.getUI().getElement(),
                "connected on attach"));

        Span later = new Span("waiting");
        later.setId("later");
        NativeButton connect = new NativeButton("Connect",
                event -> connect(later.getElement(), "connected later"));
        connect.setId("connect");
        Span otherView = new Span("waiting");
        otherView.setId("other-view");
        NativeButton connectOtherView = new NativeButton("Connect other view",
                event -> connectOtherView(otherView.getElement()));
        connectOtherView.setId("connect-other-view");
        NativeButton connectWithInitializer = new NativeButton(
                "Connect with initializer", event -> add(createInitialized()));
        connectWithInitializer.setId("connect-initializer");
        add(connect, later, connectOtherView, otherView,
                connectWithInitializer);
    }

    private Span createInitialized() {
        Span initialized = new Span("waiting");
        initialized.setId("initialized");
        Element element = initialized.getElement();
        element.executeJs(ConnectedJs.class)
                .setStatus("connected by initializer");
        element.addJsInitializer(InitializerConnectorJs.class,
                InitializerConnectorJs::initLazy);
        return initialized;
    }

    // Through reflection, so that the build reaches the definition only from
    // the other view, which has not been shown
    private void connectOtherView(Element element) {
        try {
            Class<?> definition = Class.forName(DeclaredJsModuleView.class
                    .getPackageName()
                    + ".DeclaredJsModuleOtherView$OtherViewConnectorJs");
            Object connector = getUI().orElseThrow().getPage().executeModuleJs(
                    definition.asSubclass(JsModuleInvokers.class));
            definition.getMethod("initLazy", Element.class).invoke(connector,
                    element);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        element.executeJs(ConnectedJs.class).setStatus("connected");
    }

    private void connect(Element element, String status) {
        getUI().orElseThrow().getPage().executeModuleJs(ConnectorJs.class)
                .initLazy(element);
        element.executeJs(ConnectedJs.class).setStatus(status);
    }
}
