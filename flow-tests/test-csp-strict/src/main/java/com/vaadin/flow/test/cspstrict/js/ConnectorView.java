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
import com.vaadin.flow.js.JsConnectorModule;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.router.Route;

/**
 * Creates a connector of a module of the frontend folder with
 * {@link com.vaadin.flow.dom.Element#initializeConnector(Class)} and calls it,
 * also in the round trip that creates it. The element can be detached and
 * attached again in separate round trips, which gives it a new DOM node and a
 * new connector, and the connector can be initialized a second time under the
 * same name, which the browser refuses.
 */
@Route("connector")
public class ConnectorView extends Div {

    @JsDefinition
    @JsConnectorModule("./js-connector-class.js")
    public interface StatusConnectorJs extends JsInvokers {
        // Runs this.setStatus($0) on the connector
        void setStatus(String status);
    }

    public ConnectorView() {
        Span status = new Span("waiting");
        status.setId("status");
        StatusConnectorJs connector = status.getElement()
                .initializeConnector(StatusConnectorJs.class);
        connector.setStatus("created");

        NativeButton run = new NativeButton("Run",
                event -> connector.setStatus("clicked"));
        run.setId("run");
        NativeButton duplicate = new NativeButton("Initialize again",
                event -> status.getElement()
                        .initializeConnector(StatusConnectorJs.class)
                        .setStatus("duplicate"));
        duplicate.setId("duplicate");
        NativeButton detach = new NativeButton("Detach",
                event -> remove(status));
        detach.setId("detach");
        NativeButton attach = new NativeButton("Attach", event -> add(status));
        attach.setId("attach");
        add(run, duplicate, detach, attach, status);
    }
}
