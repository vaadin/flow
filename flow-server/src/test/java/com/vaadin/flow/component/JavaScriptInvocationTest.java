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
package com.vaadin.flow.component;

import java.util.List;

import org.apache.commons.lang3.SerializationUtils;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.component.internal.UIInternals.JavaScriptInvocation;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.internal.JsFunctions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JavaScriptInvocationTest {
    @Test
    void testSerializable() {
        JavaScriptInvocation invocation = new UIInternals.JavaScriptInvocation(
                "expression", "string", JacksonUtils.writeValue("jsonString"));

        JavaScriptInvocation deserialized = SerializationUtils
                .deserialize(SerializationUtils.serialize(invocation));

        assertNotSame(invocation, deserialized);

        assertEquals("expression", deserialized.getExpression());
        assertEquals(2, deserialized.getParameters().size());
        assertEquals("string", deserialized.getParameters().get(0));
        assertEquals("jsonString",
                ((JsonNode) deserialized.getParameters().get(1)).asString());
    }

    @Test
    void contextWithoutParameters_throws() {
        JsCall call = new JsCall(TestJs.class, "reset", List.of());
        JsFunction context = JsFunctions.elementProperty("$connector");
        String expression = call.getExpression();

        // Without the element to resolve the context from, the invocation
        // could not be sent
        assertThrows(IllegalArgumentException.class,
                () -> new JavaScriptInvocation(call, context, expression));
    }

    @JsDefinition
    interface TestJs extends JsInvokers {
        @JsExpression("this.reset()")
        void reset();
    }
}
