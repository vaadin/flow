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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.JsonWithSnippets;
import com.vaadin.flow.router.Route;

/**
 * Runs JavaScript on an element through a {@link JsInvokers} interface: the
 * expression is in the bundle, so the browser compiles nothing.
 */
@Route("declared-js")
public class DeclaredJsView extends Div {

    @JsDefinition
    interface StatusJs extends JsInvokers {

        @JsExpression("this.textContent = $0;")
        void setStatus(String status);

        @JsExpression(JsonWithSnippets.PUT_SNIPPETS
                + """
                        putSnippets($0, $1, $2);
                        this.textContent = $0.labels[0].format($0.title) + $0.suffix('');
                        """)
        void applyOptions(JsonNode options, ArrayNode snippetPaths,
                JsSnippet... snippets);
    }

    @JsDefinition
    interface LabelSnippets extends JsSnippets {

        @JsExpression("return $0 + value;")
        @JsFunctionParameterNames("value")
        JsFunction prefixed(String prefix);
    }

    public DeclaredJsView() {
        Span status = new Span("waiting");
        status.setId("status");
        add(status);
        status.getElement().executeJs(StatusJs.class)
                .setStatus("declared JavaScript ran");

        Span options = new Span("waiting");
        options.setId("options");
        add(options);
        LabelSnippets labels = JsSnippets.of(LabelSnippets.class);
        ObjectNode json = JsonNodeFactory.instance.objectNode();
        json.put("title", "options");
        json.putPOJO("suffix", labels.prefixed(", second function"));
        json.putArray("labels").addObject().putPOJO("format",
                labels.prefixed("function in "));
        JsonWithSnippets split = JsonWithSnippets.extract(json);
        options.getElement().executeJs(StatusJs.class).applyOptions(
                split.getJson(), split.getSnippetPaths(), split.getSnippets());
    }
}
