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
package com.vaadin.flow.eagerbootstrap;

import java.util.UUID;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.BrowserTab;

/**
 * Shows the token stored in the browser tab when the button is clicked. The
 * view itself is built before the browser has reported its window name, so the
 * token is only read on a later request.
 */
@Route("browser-tab")
public class BrowserTabView extends Div {

    public BrowserTabView() {
        Div token = new Div();
        token.setId("token");
        NativeButton show = new NativeButton("Show token", event -> {
            BrowserTab tab = BrowserTab.getCurrentOrThrow();
            String value = tab.getAttribute(String.class);
            if (value == null) {
                value = UUID.randomUUID().toString();
                tab.setAttribute(String.class, value);
            }
            token.setText(value);
        });
        show.setId("show");
        add(show, token);
    }
}
