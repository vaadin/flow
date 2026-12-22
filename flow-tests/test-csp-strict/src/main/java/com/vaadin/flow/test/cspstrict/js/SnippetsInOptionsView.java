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

import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.Route;

/**
 * Configures a JavaScript library the way Charts does: with one options object
 * that also holds callbacks. The callbacks are declared snippets put into a
 * JSON tree, a JSON array and a record, and the browser calls each of them as a
 * function from the bundle, so it compiles nothing.
 */
@Route("snippets-in-options")
public class SnippetsInOptionsView extends Div {

    @JsFunctionParameterNames("value")
    public interface Formatter extends JsSnippet {
    }

    @JsDefinition
    public interface FormatterJs extends JsSnippets {

        @JsExpression("return $0 + value;")
        Formatter prefixed(String prefix);
    }

    @JsDefinition
    interface LibraryJs extends JsInvokers {

        @JsExpression("""
                this.textContent = [
                  $0.tooltip.formatter(5),
                  $0.columns[1](6),
                  $1.label.formatter(7)
                ].join(' ');""")
        void render(JsonNode options, Map<String, Object> moreOptions);
    }

    public record Label(String text, Formatter formatter) {
    }

    public SnippetsInOptionsView() {
        Span result = new Span("waiting");
        result.setId("result");
        add(result);

        FormatterJs formatters = JsSnippets.of(FormatterJs.class);
        ObjectNode options = JacksonUtils.createObjectNode();
        options.putObject("tooltip").putPOJO("formatter",
                formatters.prefixed("tooltip:"));
        options.putArray("columns").add("name")
                .addPOJO(formatters.prefixed("column:"));
        Map<String, Object> moreOptions = Map.of("label",
                new Label("Sales", formatters.prefixed("label:")));

        result.getElement().executeJs(LibraryJs.class).render(options,
                moreOptions);
    }
}
