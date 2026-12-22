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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.SerializationUtils;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.util.RawValue;

import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.component.internal.UIInternals.JavaScriptInvocation;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.internal.JsFunctions;
import com.vaadin.flow.server.MockServletServiceSessionSetup;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaScriptInvocationTest {

    interface Formatter extends JsSnippet {
    }

    @JsDefinition
    interface FormatterJs extends JsSnippets {
        @JsExpression("return $0 + this.value;")
        Formatter prefixed(String prefix);

        @JsExpression("return $0.title + this.value;")
        Formatter titled(JsonNode options);
    }

    private static final FormatterJs FORMATTERS = JsSnippets
            .of(FormatterJs.class);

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

    @Test
    void serialize_callWithContext_contextAndElementKept() {
        JsCall call = new JsCall(TestJs.class, "reset", List.of());
        JsFunction context = JsFunctions.elementProperty("$connector");
        Element element = new Element("div");
        JavaScriptInvocation invocation = new JavaScriptInvocation(call,
                context, call.getExpression(), element);

        // A call with a context waits for its element to be attached, and
        // the session can be serialized meanwhile
        JavaScriptInvocation copy = SerializationUtils.roundtrip(invocation);

        assertNotNull(copy.getContext());
        assertEquals(JacksonCodec.encodeWithTypeInfo(context),
                JacksonCodec.encodeWithTypeInfo(copy.getContext()));
        assertEquals(call.getFunctionId(), copy.getJsCall().getFunctionId());
        Element elementCopy = (Element) copy.getParameters().get(0);
        assertEquals("div", elementCopy.getTag());
    }

    @JsDefinition
    interface TestJs extends JsInvokers {
        @JsExpression("this.reset()")
        void reset();
    }

    @Test
    void serialize_treeWithSnippets_sentTheSameAfterSerialization() {
        ObjectNode options = optionsWithFunctions();
        JavaScriptInvocation invocation = new JavaScriptInvocation(
                "this.setOptions($0)", "first", options);

        JavaScriptInvocation copy = SerializationUtils.roundtrip(invocation);

        assertEquals("first", copy.getParameters().get(0));
        JsonNode sent = JacksonCodec
                .encodeWithTypeInfo(copy.getParameters().get(1));
        assertEquals(JacksonCodec.encodeWithTypeInfo(options), sent);
        assertTrue(sent.get("tooltip").get("formatter").has("@v-fn"));
        assertTrue(sent.get("columns").get(1).has("@v-fn"));
        assertEquals(List.of("title", "tooltip", "columns", "@@user"),
                List.copyOf(sent.propertyNames()));
    }

    @Test
    void serialize_treeWithSnippets_treeOfCallerNotChanged() {
        ObjectNode options = optionsWithFunctions();
        String before = options.toString();
        JavaScriptInvocation invocation = new JavaScriptInvocation(
                "this.setOptions($0)", options);

        SerializationUtils.serialize(invocation);

        assertEquals(before, options.toString());
        assertSame(options, invocation.getParameters().get(0));
    }

    @Test
    void serialize_pojoNodeAsParameter_keptAcrossSerialization() {
        JsonNode pojo = JacksonUtils.getMapper().getNodeFactory()
                .pojoNode(FORMATTERS.prefixed("$"));
        JavaScriptInvocation invocation = new JavaScriptInvocation("f($0)",
                pojo);

        JavaScriptInvocation copy = SerializationUtils.roundtrip(invocation);

        assertEquals(JacksonCodec.encodeWithTypeInfo(pojo),
                JacksonCodec.encodeWithTypeInfo(copy.getParameters().get(0)));
    }

    @Test
    void serialize_rawValueNextToSnippet_rawValueSentAsBefore() {
        // A raw value is not serializable, so Jackson writes it as JSON text,
        // as it does without a snippet in the tree
        ObjectNode options = optionsWithFunctions();
        options.putRawValue("raw", new RawValue("{\"a\":1}"));
        JavaScriptInvocation invocation = new JavaScriptInvocation(
                "this.setOptions($0)", options);

        JavaScriptInvocation copy = SerializationUtils.roundtrip(invocation);

        assertEquals(JacksonCodec.encodeWithTypeInfo(options),
                JacksonCodec.encodeWithTypeInfo(copy.getParameters().get(0)));
    }

    public static class Row {
        public String getName() {
            return "row";
        }
    }

    @Test
    void serialize_beansNextToSnippet_beansWrittenAsJsonAsBefore() {
        // Only a snippet, element or component is kept as the Java object:
        // a serializable list can hold beans that Java serialization can
        // not write
        ObjectNode options = optionsWithFunctions();
        options.putPOJO("rows", new ArrayList<>(List.of(new Row())));
        JavaScriptInvocation invocation = new JavaScriptInvocation(
                "this.setOptions($0)", options);

        JavaScriptInvocation copy = SerializationUtils.roundtrip(invocation);

        JsonNode sent = JacksonCodec
                .encodeWithTypeInfo(copy.getParameters().get(0));
        assertEquals(JacksonCodec.encodeWithTypeInfo(options), sent);
        assertEquals("row", sent.get("rows").get(0).get("name").asString());
    }

    @Test
    void serialize_snippetWithTreeArgument_sentTheSameAfterSerialization() {
        // A snippet keeps the call that created it, so a tree given to the
        // snippet keeps its snippets too
        Formatter snippet = FORMATTERS.titled(optionsWithFunctions());
        JavaScriptInvocation invocation = new JavaScriptInvocation("f($0)",
                snippet);

        JavaScriptInvocation copy = SerializationUtils.roundtrip(invocation);

        JsonNode sent = JacksonCodec
                .encodeWithTypeInfo(copy.getParameters().get(0));
        assertEquals(JacksonCodec.encodeWithTypeInfo(snippet), sent);
        assertTrue(sent.get("@v-fn").get("captures").get(0).get("tooltip")
                .get("formatter").has("@v-fn"));
    }

    @Test
    void detachedElement_callWithSnippetsInTree_sentWithFunctionsAfterSessionSerialization() {
        ObjectNode options = optionsWithFunctions();
        Element element = new Element("div");
        element.callJsFunction("setOptions", options);

        // A call to a detached element waits in the session until the element
        // is attached
        Element copy = SerializationUtils.roundtrip(element);
        UI ui = new MockUI();
        ui.getElement().appendChild(copy);

        JsonNode sent = sentOptions(ui);
        assertEquals(JacksonCodec.encodeWithTypeInfo(options), sent);
        assertTrue(sent.get("tooltip").get("formatter").has("@v-fn"));
    }

    @Test
    void attachedElementInTree_callWaitingInUI_sentAsNodeAfterSerialization() {
        // A call waits in the UI until the next response, for example after
        // UI.access without push
        UI ui = new UI();
        Element target = new Element("span");
        ui.getElement().appendChild(target);
        ObjectNode options = JacksonUtils.createObjectNode();
        options.putPOJO("target", target);
        ui.getElement().callJsFunction("setOptions", options);

        UI copy = SerializationUtils.roundtrip(ui);

        JsonNode sent = sentOptions(copy);
        assertEquals(copy.getElement().getChild(0).getNode().getId(),
                sent.get("target").get("@v-node").intValue());
    }

    @Test
    void detachedElementInTree_callWaitingForAttach_sentAsNodeAfterSerialization() {
        // A call to a detached element waits until the element is attached,
        // also across requests
        UI ui = new UI();
        Element host = new Element("div");
        Element target = new Element("span");
        host.appendChild(target);
        ObjectNode options = JacksonUtils.createObjectNode();
        options.putPOJO("target", target);
        host.callJsFunction("setOptions", options);

        ArrayList<Element> copies = SerializationUtils
                .roundtrip(new ArrayList<>(List.of(ui.getElement(), host)));
        UI uiCopy = copies.get(0).getComponent().map(UI.class::cast)
                .orElseThrow();
        Element hostCopy = copies.get(1);
        uiCopy.getElement().appendChild(hostCopy);

        JsonNode sent = sentOptions(uiCopy);
        assertEquals(hostCopy.getChild(0).getNode().getId(),
                sent.get("target").get("@v-node").intValue());
    }

    private static JsonNode sentOptions(UI ui) {
        if (ui.getSession() == null) {
            // A deserialized UI gets its session back from the deserialized
            // session, which this test does not serialize
            ui.getInternals().setSession(
                    new MockServletServiceSessionSetup().getSession());
        }
        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();
        List<PendingJavaScriptInvocation> pending = ui.getInternals()
                .dumpPendingJavaScriptInvocations();
        assertEquals(1, pending.size());
        JavaScriptInvocation invocation = pending.get(0).getInvocation();
        ObjectNode options = (ObjectNode) invocation.getParameters().stream()
                .filter(ObjectNode.class::isInstance).findFirst().orElseThrow();
        assertDeclaredCallKept(invocation, options);
        return JacksonCodec.encodeWithTypeInfo(options);
    }

    // The client gets a declared call by its function, which the call of
    // declared JavaScript gives, so the call must be kept too, with the same
    // arguments as the parameters
    private static void assertDeclaredCallKept(JavaScriptInvocation invocation,
            ObjectNode options) {
        JsCall call = invocation.getJsCall();
        assertNotNull(call);
        assertEquals(Element.CallFunctionJs.class, call.definitionType());
        assertEquals("setOptions", call.arguments().get(0));
        Object[] functionArguments = (Object[]) call.arguments().get(1);
        assertEquals(options, functionArguments[0]);
    }

    @Test
    void serialize_treeWithSnippetsInMapListAndSet_sentTheSameAfterSerialization() {
        Map<String, Object> map = new HashMap<>();
        map.put("opts", optionsWithFunctions());
        List<Object> list = new ArrayList<>(List.of(optionsWithFunctions()));
        Set<Object> set = new HashSet<>(Set.of(optionsWithFunctions()));

        for (Object container : List.of(map, list, set)) {
            JavaScriptInvocation invocation = new JavaScriptInvocation(
                    "this.setOptions($0)", container);
            JsonNode before = JacksonCodec
                    .encodeWithTypeInfo(invocation.getParameters().get(0));

            JavaScriptInvocation copy = SerializationUtils
                    .roundtrip(invocation);

            assertEquals(before, JacksonCodec
                    .encodeWithTypeInfo(copy.getParameters().get(0)));
        }
    }

    @Test
    void serialize_functionCapturingMapWithTree_sentTheSameAfterSerialization() {
        JsFunction function = JsFunction.of("return $0;",
                Map.of("opts", optionsWithFunctions()));
        JavaScriptInvocation invocation = new JavaScriptInvocation(
                "this.setOptions($0)", function);
        JsonNode before = JacksonCodec
                .encodeWithTypeInfo(invocation.getParameters().get(0));

        JavaScriptInvocation copy = SerializationUtils.roundtrip(invocation);

        assertEquals(before,
                JacksonCodec.encodeWithTypeInfo(copy.getParameters().get(0)));
    }

    private static ObjectNode optionsWithFunctions() {
        ObjectNode options = JacksonUtils.createObjectNode();
        options.put("title", "Sales");
        options.putObject("tooltip").putPOJO("formatter",
                FORMATTERS.prefixed("$"));
        options.putArray("columns").add("a")
                .add(options.arrayNode().pojoNode(FORMATTERS.prefixed("#")));
        options.put("@user", 1);
        return options;
    }
}
