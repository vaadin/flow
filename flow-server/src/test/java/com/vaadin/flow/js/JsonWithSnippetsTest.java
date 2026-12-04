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
package com.vaadin.flow.js;

import org.apache.commons.lang3.SerializationUtils;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.POJONode;

import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.JacksonUtils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonWithSnippetsTest {

    @JsDefinition
    interface LabelSnippets extends JsSnippets {
        @JsExpression("return $0 + value;")
        @JsFunctionParameterNames("value")
        JsFunction prefixed(String prefix);
    }

    private final JsSnippet eventClass = new JsSnippet() {
    };
    private final JsSnippet sourceSuccess = new JsSnippet() {
    };

    @Test
    void extract_snippetsInObjectsAndArrays_replacedByNullAndListedWithTheirPaths() {
        ObjectNode options = JacksonUtils.createObjectNode();
        options.put("initialView", "dayGridMonth");
        options.putPOJO("eventClassNames", eventClass);
        ObjectNode source = options.putArray("eventSources").addObject();
        source.put("url", "/events");
        source.putPOJO("success", sourceSuccess);
        options.putArray("callbacks").add(1).addPOJO(eventClass);
        options.putPOJO("locale", "fi");

        JsonWithSnippets split = JsonWithSnippets.extract(options);

        assertEquals("""
                {"initialView":"dayGridMonth","eventClassNames":null,\
                "eventSources":[{"url":"/events","success":null}],\
                "callbacks":[1,null],"locale":"fi"}""",
                split.getJson().toString());
        assertEquals("""
                [["eventClassNames"],["eventSources",0,"success"],\
                ["callbacks",1]]""", split.getSnippetPaths().toString());
        assertArrayEquals(
                new JsSnippet[] { eventClass, sourceSuccess, eventClass },
                split.getSnippets());
        assertInstanceOf(POJONode.class, split.getJson().get("locale"),
                "a value that is not a snippet stays in the JSON");
        assertInstanceOf(POJONode.class, options.get("eventClassNames"),
                "the given JSON is not changed");
    }

    @Test
    void extract_valueThatIsItselfASnippet_throws() {
        JsonNode snippet = JacksonUtils.getMapper().getNodeFactory()
                .pojoNode(eventClass);

        assertThrows(IllegalArgumentException.class,
                () -> JsonWithSnippets.extract(snippet));
    }

    @Test
    void restore_afterSerialization_answersWithTheSnippetsBackInPlace() {
        LabelSnippets labels = JsSnippets.of(LabelSnippets.class);
        ObjectNode options = JacksonUtils.createObjectNode();
        options.put("title", "Sales");
        options.putPOJO("format", labels.prefixed("Total: "));
        options.putArray("series").addObject().putArray("formats").add("short")
                .addPOJO(labels.prefixed("Item: "));

        JsonWithSnippets copy = SerializationUtils
                .roundtrip(JsonWithSnippets.extract(options));

        assertEquals(options, copy.restore());
        assertTrue(copy.getJson().get("format").isNull(),
                "the split JSON keeps its placeholders");
    }
}
