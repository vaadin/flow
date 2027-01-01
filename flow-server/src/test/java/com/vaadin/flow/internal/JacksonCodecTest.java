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
package com.vaadin.flow.internal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonRawValue;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.io.SerializedString;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JacksonSerializable;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.jsontype.TypeSerializer;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NumericNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.type.TypeFactory;
import tools.jackson.databind.util.RawValue;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.ElementFactory;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.nodefeature.ElementChildrenList;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.internal.JsDefinitionProxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

class JacksonCodecTest {
    private static final List<Object> complexTypeValues = Arrays.asList(
            new Object(), new StateNode(), new Date(), new String[0],
            new ArrayList<>(), new HashSet<>(), new HashMap<>());

    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void encodeWithoutTypeInfo_supportedTypes() {
        assertJsonEquals(objectMapper.valueToTree(true),
                JacksonCodec.encodeWithoutTypeInfo(Boolean.TRUE));
        assertJsonEquals(objectMapper.valueToTree("string"),
                JacksonCodec.encodeWithoutTypeInfo("string"));
        assertJsonEquals(objectMapper.valueToTree(3.14),
                JacksonCodec.encodeWithoutTypeInfo(Double.valueOf(3.14)));
        assertJsonEquals(objectMapper.valueToTree(42),
                JacksonCodec.encodeWithoutTypeInfo(Integer.valueOf(42)));
        assertJsonEquals(objectMapper.nullNode(),
                JacksonCodec.encodeWithoutTypeInfo(null));
        ObjectNode json = objectMapper.createObjectNode();
        json.put("foo", "bar");
        assertJsonEquals(json, JacksonCodec.encodeWithoutTypeInfo(json));

        assertJsonEquals(objectMapper.nullNode(), objectMapper.nullNode());
        assertJsonEquals(objectMapper.valueToTree(false),
                objectMapper.valueToTree(false));
        assertJsonEquals(objectMapper.valueToTree(234),
                objectMapper.valueToTree(234));
        assertJsonEquals(objectMapper.valueToTree("string"),
                objectMapper.valueToTree("string"));
        assertJsonEquals(json, json);
        assertJsonEquals(objectMapper.createArrayNode(),
                objectMapper.createArrayNode());

        // Test specific complex types - handled via Jackson
        // serialization
        testComplexTypeSerialization();
    }

    @Test
    void encodeWithoutTypeInfo_unsupportedTypes() {
        List<Object> unsupported = new ArrayList<>(complexTypeValues);
        unsupported.add(ElementFactory.createDiv());

        for (Object value : unsupported) {
            boolean thrown = false;
            try {
                JacksonCodec.encodeWithoutTypeInfo(value);

            } catch (AssertionError expected) {
                thrown = true;
            }
            if (!thrown) {
                fail("Should throw for " + value.getClass());
            }
        }
    }

    @Test
    void encodeWithTypeInfo_basicTypes() {
        assertJsonEquals(objectMapper.valueToTree(true),
                JacksonCodec.encodeWithTypeInfo(Boolean.TRUE));
        assertJsonEquals(objectMapper.nullNode(),
                JacksonCodec.encodeWithTypeInfo(null));

        assertJsonEquals(objectMapper.valueToTree(234),
                JacksonCodec.encodeWithTypeInfo(objectMapper.valueToTree(234)));
        assertJsonEquals(objectMapper.valueToTree("string"), JacksonCodec
                .encodeWithTypeInfo(objectMapper.valueToTree("string")));
        assertJsonEquals(objectMapper.createObjectNode(), JacksonCodec
                .encodeWithTypeInfo(objectMapper.createObjectNode()));

        // Array is encoded directly (no wrapping needed)
        assertJsonEquals(objectMapper.createArrayNode(), JacksonCodec
                .encodeWithTypeInfo(objectMapper.createArrayNode()));
    }

    @Test
    void encodeWithTypeInfo_attachedElement() {
        Element element = ElementFactory.createDiv();

        StateTree tree = new StateTree(new UI().getInternals(),
                ElementChildrenList.class);
        tree.getRootNode().getFeature(ElementChildrenList.class).add(0,
                element.getNode());

        JsonNode json = JacksonCodec.encodeWithTypeInfo(element);

        // Verify @v-node format is used for element encoding
        ObjectNode expected = objectMapper.createObjectNode();
        expected.put("@v-node", element.getNode().getId());

        assertJsonEquals(expected, json);
    }

    @Test
    void encodeWithTypeInfo_jsonWithAtKeys_keysPrefixed() {
        ObjectNode json = objectMapper.createObjectNode();
        json.put("plain", 1);
        json.put("@", 2);
        json.put("@@x", 3);
        json.putObject("@v-node").put("id", 7);
        json.putObject("a").putArray("b").addObject().putObject("c")
                .put("@v-node", 8);

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(json);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.put("plain", 1);
        expected.put("@@", 2);
        expected.put("@@@x", 3);
        expected.putObject("@@v-node").put("id", 7);
        expected.putObject("a").putArray("b").addObject().putObject("c")
                .put("@@v-node", 8);
        assertJsonEquals(expected, encoded);
        // The given JSON is left as it was
        assertTrue(json.has("@v-node"));
        assertTrue(json.at("/a/b/0/c").has("@v-node"));
    }

    @Test
    void encodeWithTypeInfo_jsonWithoutAtKeys_copySharesNoObjectOrArray() {
        ObjectNode json = objectMapper.createObjectNode();
        json.putObject("nested").putArray("items").add(4);

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(json);
        json.put("added", 1);
        ((ObjectNode) json.get("nested")).put("added", 1);
        ((ArrayNode) json.get("nested").get("items")).add(5);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.putObject("nested").putArray("items").add(4);
        assertJsonEquals(expected, encoded);
    }

    @Test
    void encodeWithTypeInfo_mapWithAtKeysAndNodes_onlyUserKeysPrefixed() {
        Element element = ElementFactory.createDiv();
        StateTree tree = new StateTree(new UI().getInternals(),
                ElementChildrenList.class);
        tree.getRootNode().getFeature(ElementChildrenList.class).add(0,
                element.getNode());
        TestComponent component = new TestComponent();
        new UI().add(component);
        Map<String, Object> bean = new HashMap<>();
        bean.put("@v-node", 5);
        bean.put("element", element);
        bean.put("component", component);
        bean.put("nested", List.of(Map.of("@v-node", 6)));

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(bean);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.put("@@v-node", 5);
        expected.putObject("element").put("@v-node", element.getNode().getId());
        expected.putObject("component").put("@v-node",
                component.getElement().getNode().getId());
        expected.putArray("nested").addObject().put("@@v-node", 6);
        assertJsonEquals(expected, encoded);
    }

    @Test
    void encodeWithTypeInfo_beanWithRawJsonProperty_keysPrefixed() {
        BeanWithRawJson bean = new BeanWithRawJson();
        bean.data = "{\"@v-node\":{\"@x\":[{\"@v-node\":1}]}}";

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(bean);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.putObject("data").putObject("@@v-node").putArray("@@x")
                .addObject().put("@@v-node", 1);
        assertJsonEquals(expected, encoded);
    }

    @Test
    void encodeWithTypeInfo_jsonWithInvalidRawValue_throws() {
        ObjectNode json = objectMapper.createObjectNode();
        json.putRawValue("raw", new RawValue("{\"@v-node\":"));

        assertThrows(IllegalArgumentException.class,
                () -> JacksonCodec.encodeWithTypeInfo(json));
    }

    @Test
    void encodeWithTypeInfo_jsonWithPojo_keysPrefixedAndElementReferenced() {
        Element element = ElementFactory.createDiv();
        StateTree tree = new StateTree(new UI().getInternals(),
                ElementChildrenList.class);
        tree.getRootNode().getFeature(ElementChildrenList.class).add(0,
                element.getNode());
        Map<String, Object> pojo = new HashMap<>();
        pojo.put("@v-node", 5);
        pojo.put("element", element);
        ObjectNode json = objectMapper.createObjectNode();
        json.putPOJO("pojo", pojo);
        json.putPOJO("none", null);

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(json);

        ObjectNode expected = objectMapper.createObjectNode();
        ObjectNode expectedPojo = expected.putObject("pojo");
        expectedPojo.put("@@v-node", 5);
        expectedPojo.putObject("element").put("@v-node",
                element.getNode().getId());
        expected.putNull("none");
        assertJsonEquals(expected, encoded);
    }

    @Test
    void encodeWithTypeInfo_jsFunctionCaptureWithAtKeys_keysPrefixed() {
        ObjectNode capture = objectMapper.createObjectNode();
        capture.put("@v-node", 1);
        JsFunction fn = JsFunction.of("return $0;", capture);

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(fn);

        assertJsonEquals(objectMapper.createObjectNode().put("@@v-node", 1),
                encoded.get("@v-fn").get("captures").get(0));
    }

    @Test
    void encodeWithTypeInfo_jsonInsideMap_givenJsonNotModified() {
        // The tree built from a map is changed in place, so the JSON in the
        // map must be rebuilt into that tree rather than shared with it
        ObjectNode json = objectMapper.createObjectNode();
        json.putObject("nested").put("@v-node", 1);
        Map<String, Object> map = new HashMap<>();
        map.put("json", json);
        map.put("@key", "value");

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(map);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.putObject("json").putObject("nested").put("@@v-node", 1);
        expected.put("@@key", "value");
        assertJsonEquals(expected, encoded);
        assertTrue(json.get("nested").has("@v-node"));
    }

    @Test
    void encodeWithTypeInfo_beanWithAtProperty_keyPrefixed() {
        ObjectNode expected = objectMapper.createObjectNode();
        expected.put("@@v-node", 7);
        expected.put("name", "bean");

        assertJsonEquals(expected,
                JacksonCodec.encodeWithTypeInfo(new BeanWithAtProperty()));
    }

    @Test
    void encodeWithTypeInfo_jsonWithSerializableStringRawValue_keysPrefixed() {
        ObjectNode json = objectMapper.createObjectNode();
        json.putRawValue("raw",
                new RawValue(new SerializedString("{\"@v-fn\":3}")));

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(json);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.putObject("raw").put("@@v-fn", 3);
        assertJsonEquals(expected, encoded);
    }

    @Test
    void encodeWithTypeInfo_jsonWithSerializableRawValue_keysPrefixed() {
        ObjectNode json = objectMapper.createObjectNode();
        json.putRawValue("raw",
                new RawValue(new WritesJson("{\"@v-node\":1}")));

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(json);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.putObject("raw").put("@@v-node", 1);
        assertJsonEquals(expected, encoded);
    }

    @Test
    void encodeWithTypeInfo_jsonWithPojoWrittenAsItself_throws() {
        ObjectNode json = objectMapper.createObjectNode();
        json.putPOJO("pojo", new WritesItself());

        assertThrows(IllegalArgumentException.class,
                () -> JacksonCodec.encodeWithTypeInfo(json));
    }

    @Test
    void encodeWithTypeInfo_mapWithDetachedElement_elementNull() {
        Map<String, Object> map = new HashMap<>();
        map.put("@element", ElementFactory.createDiv());

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(map);

        assertJsonEquals(objectMapper.createObjectNode().putNull("@@element"),
                encoded);
    }

    public static class BeanWithAtProperty {
        @JsonProperty("@v-node")
        public int node = 7;
        public String name = "bean";
    }

    private static class WritesJson extends JacksonSerializable.Base {
        private final String json;

        private WritesJson(String json) {
            this.json = json;
        }

        @Override
        public void serialize(JsonGenerator gen, SerializationContext ctxt) {
            gen.writeRawValue(json);
        }

        @Override
        public void serializeWithType(JsonGenerator gen,
                SerializationContext ctxt, TypeSerializer typeSer) {
            serialize(gen, ctxt);
        }
    }

    private static class WritesItself extends JacksonSerializable.Base {
        @Override
        public void serialize(JsonGenerator gen, SerializationContext ctxt) {
            gen.writeEmbeddedObject(this);
        }

        @Override
        public void serializeWithType(JsonGenerator gen,
                SerializationContext ctxt, TypeSerializer typeSer) {
            serialize(gen, ctxt);
        }
    }

    public static class BeanWithRawJson {
        @JsonRawValue
        public String data;
    }

    @Test
    void encodeWithTypeInfo_detachedElement() {
        Element element = ElementFactory.createDiv();

        JsonNode json = JacksonCodec.encodeWithTypeInfo(element);

        assertJsonEquals(objectMapper.nullNode(), json);
    }

    @Test
    void encodeWithTypeInfo_jsFunction_primitiveCaptures() {
        JsFunction fn = JsFunction.of("return $0 + $1;", "hello", 42);

        JsonNode json = JacksonCodec.encodeWithTypeInfo(fn);

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("body", "return $0 + $1;");
        payload.set("captures",
                objectMapper.createArrayNode().add("hello").add(42));
        payload.set("args", objectMapper.createArrayNode());
        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("@v-fn", payload);

        assertJsonEquals(expected, json);
    }

    @Test
    void encodeWithTypeInfo_jsFunction_elementCaptureBecomesVNode() {
        Element element = ElementFactory.createDiv();
        StateTree tree = new StateTree(new UI().getInternals(),
                ElementChildrenList.class);
        tree.getRootNode().getFeature(ElementChildrenList.class).add(0,
                element.getNode());

        JsFunction fn = JsFunction.of("$0.focus();", element);

        JsonNode json = JacksonCodec.encodeWithTypeInfo(fn);

        ObjectNode expectedCapture = objectMapper.createObjectNode();
        expectedCapture.put("@v-node", element.getNode().getId());
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("body", "$0.focus();");
        payload.set("captures",
                objectMapper.createArrayNode().add(expectedCapture));
        payload.set("args", objectMapper.createArrayNode());
        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("@v-fn", payload);

        assertJsonEquals(expected, json);
    }

    @Test
    void encodeWithTypeInfo_jsFunction_withArguments() {
        JsFunction alerter = JsFunction.of("alert(message);")
                .withArguments("message");

        JsonNode json = JacksonCodec.encodeWithTypeInfo(alerter);

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("body", "alert(message);");
        payload.set("captures", objectMapper.createArrayNode());
        payload.set("args", objectMapper.createArrayNode().add("message"));
        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("@v-fn", payload);

        assertJsonEquals(expected, json);
    }

    @JsDefinition
    interface LoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);
    }

    @Test
    void encodeWithTypeInfo_declaredJsFunction_namesTheFunctionInsteadOfABody() {
        JsFunction logger = JsSnippets.of(LoggerJs.class)
                .createLogger("Greeting:");

        JsonNode json = JacksonCodec.encodeWithTypeInfo(logger);

        // The bundle has the JavaScript and the parameter names
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("id", logger.getDeclaredCall().getFunctionId());
        payload.set("captures",
                objectMapper.createArrayNode().add("Greeting:"));
        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("@v-fn", payload);

        assertJsonEquals(expected, json);
    }

    @Test
    void encodeWithTypeInfo_bundledFunction_namesTheFunctionWithItsCaptures() {
        JsFunction initializer = JsFunction.ofBundledFunction("abc123",
                "$connector");

        JsonNode json = JacksonCodec.encodeWithTypeInfo(initializer);

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("id", "abc123");
        payload.set("captures",
                objectMapper.createArrayNode().add("$connector"));
        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("@v-fn", payload);
        assertJsonEquals(expected, json);
    }

    @Test
    void encodeWithTypeInfo_declaredJsFunctionNotBundled_sendsTheFunctionAsSource() {
        JsFunction logger = JsSnippets.of(LoggerJs.class)
                .createLogger("Greeting:");

        JsonNode json;
        try (MockedStatic<JsDefinitionProxy> proxy = mockStatic(
                JsDefinitionProxy.class, CALLS_REAL_METHODS)) {
            proxy.when(() -> JsDefinitionProxy
                    .isSentAsExpression(logger.getDeclaredCall()))
                    .thenReturn(true);
            json = JacksonCodec.encodeWithTypeInfo(logger);
        }

        // What the bundle would register, for the client to compile
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("src", """
                function ($0) {
                  return function (value) {
                console.log($0, value);
                  };
                }""");
        payload.set("captures",
                objectMapper.createArrayNode().add("Greeting:"));
        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("@v-fn", payload);
        assertJsonEquals(expected, json);
    }

    @JsFunctionParameterNames({ "html", "item" })
    interface TemplateSnippet extends JsSnippet {
    }

    @JsDefinition
    interface TemplateJs extends JsSnippets {
        @JsExpression("return html`<b>${$0}: ${item.name}</b>`;")
        TemplateSnippet label(String prefix);

        @JsExpression("return html`<i>${$0(html, item)}</i>`;")
        TemplateSnippet wrap(TemplateSnippet inner);
    }

    @Test
    void encodeWithTypeInfo_snippetTypeOfTheApplication_namesTheFunctionWithItsCaptures()
            throws NoSuchMethodException {
        TemplateJs templates = JsSnippets.of(TemplateJs.class);

        JsonNode json = JacksonCodec
                .encodeWithTypeInfo(templates.wrap(templates.label("Name")));

        // The captured snippet is encoded the same way, for the client to
        // call it from the one that captures it
        ObjectNode label = objectMapper.createObjectNode();
        label.put("id", JsCall
                .functionId(TemplateJs.class.getMethod("label", String.class)));
        label.set("captures", objectMapper.createArrayNode().add("Name"));
        ObjectNode wrap = objectMapper.createObjectNode();
        wrap.put("id", JsCall.functionId(
                TemplateJs.class.getMethod("wrap", TemplateSnippet.class)));
        wrap.set("captures", objectMapper.createArrayNode()
                .add(objectMapper.createObjectNode().set("@v-fn", label)));
        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("@v-fn", wrap);

        assertJsonEquals(expected, json);
    }

    @JsDefinition
    interface DataTemplateJs extends JsSnippets {
        @JsExpression("return html`${JSON.stringify($0)}`;")
        TemplateSnippet show(Map<String, Object> data);
    }

    static class SnippetOfTheApplication implements JsSnippet {
    }

    @Test
    void encodeWithTypeInfo_declaredSnippetInJsonTree_encodedAsFunction()
            throws NoSuchMethodException {
        TemplateJs templates = JsSnippets.of(TemplateJs.class);
        ObjectNode config = objectMapper.createObjectNode();
        config.putObject("tooltip").putPOJO("formatter",
                templates.label("Name"));

        JsonNode json = JacksonCodec.encodeWithTypeInfo(config);

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("id", JsCall
                .functionId(TemplateJs.class.getMethod("label", String.class)));
        payload.set("captures", objectMapper.createArrayNode().add("Name"));
        ObjectNode expected = objectMapper.createObjectNode();
        expected.putObject("tooltip").putObject("formatter").set("@v-fn",
                payload);
        assertJsonEquals(expected, json);
    }

    @Test
    void encodeWithTypeInfo_declaredJsFunctionInJsonTree_encodedAsFunction() {
        JsFunction logger = JsSnippets.of(LoggerJs.class)
                .createLogger("Greeting:");
        ObjectNode config = objectMapper.createObjectNode();
        config.putPOJO("logger", logger);

        JsonNode json = JacksonCodec.encodeWithTypeInfo(config);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("logger", JacksonCodec.encodeWithTypeInfo(logger));
        assertJsonEquals(expected, json);
        assertTrue(json.get("logger").get("@v-fn").has("id"));
    }

    @Test
    void encodeWithTypeInfo_jsFunctionWithBodyInJsonTree_throws() {
        ObjectNode config = objectMapper.createObjectNode();
        config.putPOJO("formatter", JsFunction.of("return 1;"));

        assertThrows(IllegalArgumentException.class,
                () -> JacksonCodec.encodeWithTypeInfo(config));
    }

    @Test
    void encodeWithTypeInfo_snippetNotDeclaredInJsonTree_throws() {
        ObjectNode config = objectMapper.createObjectNode();
        config.putPOJO("formatter", new SnippetOfTheApplication());

        assertThrows(IllegalArgumentException.class,
                () -> JacksonCodec.encodeWithTypeInfo(config));
    }

    record ChartOptions(String title, TemplateSnippet formatter) {
    }

    @Test
    void encodeWithTypeInfo_declaredSnippetsInMapAndBean_encodedAsFunctions() {
        TemplateJs templates = JsSnippets.of(TemplateJs.class);
        JsFunction logger = JsSnippets.of(LoggerJs.class)
                .createLogger("Greeting:");
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("logger", logger);
        config.put("options",
                new ChartOptions("Sales", templates.label("Name")));

        JsonNode json = JacksonCodec.encodeWithTypeInfo(config);

        ObjectNode expected = objectMapper.createObjectNode();
        expected.set("logger", JacksonCodec.encodeWithTypeInfo(logger));
        ObjectNode options = expected.putObject("options");
        options.put("title", "Sales");
        options.set("formatter",
                JacksonCodec.encodeWithTypeInfo(templates.label("Name")));
        assertJsonEquals(expected, json);
        assertTrue(json.get("options").get("formatter").has("@v-fn"));
    }

    @Test
    void encodeWithTypeInfo_eventFilterAndData_encodedAsFunctions() {
        DomEventFilter filter = DomEventFilter.isButton(1);
        DomEventData<String> data = DomEventData.clipboardData("text/plain");
        ObjectNode expectedFilter = declaredFunction(filter.getDeclaredCall());
        ObjectNode expectedData = declaredFunction(data.getDeclaredCall());

        assertJsonEquals(expectedFilter,
                JacksonCodec.encodeWithTypeInfo(filter));
        assertJsonEquals(expectedData, JacksonCodec.encodeWithTypeInfo(data));

        ObjectNode tree = objectMapper.createObjectNode();
        tree.putPOJO("filter", filter);
        ObjectNode expectedTree = objectMapper.createObjectNode();
        expectedTree.set("filter", expectedFilter);
        assertJsonEquals(expectedTree, JacksonCodec.encodeWithTypeInfo(tree));

        ObjectNode expectedMap = objectMapper.createObjectNode();
        expectedMap.set("data", expectedData);
        assertJsonEquals(expectedMap,
                JacksonCodec.encodeWithTypeInfo(Map.of("data", data)));

        // Also as the JSON text of a value outside a JavaScript call
        assertJsonEquals(expectedFilter,
                JacksonUtils.getMapper().valueToTree(filter));
    }

    private ObjectNode declaredFunction(JsCall call) {
        ObjectNode function = objectMapper.createObjectNode();
        ObjectNode payload = function.putObject("@v-fn");
        payload.put("id", call.getFunctionId());
        ArrayNode captures = payload.putArray("captures");
        call.flattenArguments().forEach(
                argument -> captures.add(objectMapper.valueToTree(argument)));
        return function;
    }

    @Test
    void encodeWithTypeInfo_jsFunctionWithBodyInMap_throws() {
        Map<String, Object> config = Map.of("formatter",
                JsFunction.of("return 1;"));

        assertThrows(IllegalArgumentException.class,
                () -> JacksonCodec.encodeWithTypeInfo(config));
    }

    @Test
    void encodeWithTypeInfo_parsedJsonNamingDeclaredSnippet_keysPrefixed()
            throws NoSuchMethodException {
        // JSON text is data, also when it names a declared snippet
        String id = JsCall
                .functionId(TemplateJs.class.getMethod("label", String.class));
        JsonNode parsed = JacksonUtils.readTree("{\"formatter\":{\"@v-fn\":"
                + "{\"id\":\"" + id + "\",\"captures\":[\"Name\"]}}}");

        JsonNode json = JacksonCodec.encodeWithTypeInfo(parsed);

        assertTrue(json.get("formatter").has("@@v-fn"));
        assertFalse(json.get("formatter").has("@v-fn"));
    }

    @Test
    void encodeWithTypeInfo_declaredSnippetInJsonTree_keysOfCapturesPrefixed() {
        Map<String, Object> data = new HashMap<>();
        data.put("@v-fn", Map.of("body", "console.log(1)"));
        ObjectNode config = objectMapper.createObjectNode();
        config.putPOJO("formatter",
                JsSnippets.of(DataTemplateJs.class).show(data));

        JsonNode json = JacksonCodec.encodeWithTypeInfo(config);

        JsonNode capture = json.get("formatter").get("@v-fn").get("captures")
                .get(0);
        assertTrue(capture.has("@@v-fn"));
        assertFalse(capture.has("@v-fn"));
    }

    private static void assertJsonEquals(JsonNode expected, JsonNode actual) {
        assertTrue(JacksonUtils.jsonEquals(expected, actual),
                actual.toString() + " does not equal " + expected.toString());
    }

    @Test
    void decodeAs_booleanJson() {
        JsonNode json = objectMapper.valueToTree(true);
        assertTrue(JacksonCodec.decodeAs(json, Boolean.class));
        assertEquals(json, JacksonCodec.decodeAs(json, JsonNode.class));
    }

    @Test
    void decodeAs_stringJson() {
        JsonNode json = objectMapper.valueToTree("Test123 String\n !%");
        assertEquals("Test123 String\n !%",
                JacksonCodec.decodeAs(json, String.class));
        assertEquals(json, JacksonCodec.decodeAs(json, JsonNode.class));
    }

    @Test
    void decodeAs_numberJson() {
        // Test integer
        JsonNode intJson = objectMapper.valueToTree(15);
        assertEquals(Integer.valueOf(15),
                JacksonCodec.decodeAs(intJson, Integer.class));
        assertEquals(Double.valueOf(15.0),
                JacksonCodec.decodeAs(intJson, Double.class));

        // Test double
        JsonNode doubleJson = objectMapper.valueToTree(15.7);
        assertEquals(Double.valueOf(15.7),
                JacksonCodec.decodeAs(doubleJson, Double.class));
        assertEquals(doubleJson,
                JacksonCodec.decodeAs(doubleJson, JsonNode.class));
    }

    @Test
    void decodeAs_nullJson() {
        JsonNode json = objectMapper.nullNode();
        assertNull(JacksonCodec.decodeAs(json, Boolean.class));
        assertNull(JacksonCodec.decodeAs(json, String.class));
        assertNull(JacksonCodec.decodeAs(json, Integer.class));
        assertNull(JacksonCodec.decodeAs(json, Double.class));
        assertNull(JacksonCodec.decodeAs(json, JsonNode.class));
        assertEquals(0, JacksonCodec.decodeAs(json, int.class));
        assertEquals(false, JacksonCodec.decodeAs(json, boolean.class));
        assertEquals(0, (int) JacksonCodec.decodeAs(json,
                objectMapper.getTypeFactory().constructType(int.class)));
    }

    @Test
    void decodeAs_nullArguments_throwNullPointerException() {
        JsonNode json = objectMapper.valueToTree("foo");
        JavaType javaType = objectMapper.getTypeFactory()
                .constructType(String.class);
        TypeReference<String> typeReference = new TypeReference<>() {
        };

        assertThrows(NullPointerException.class,
                () -> JacksonCodec.decodeAs(null, String.class));
        assertThrows(NullPointerException.class,
                () -> JacksonCodec.decodeAs(null, javaType));
        assertThrows(NullPointerException.class,
                () -> JacksonCodec.decodeAs(null, typeReference));
        assertThrows(NullPointerException.class,
                () -> JacksonCodec.decodeAs(json, (Class<?>) null));
        assertThrows(NullPointerException.class,
                () -> JacksonCodec.decodeAs(json, (JavaType) null));
        assertThrows(NullPointerException.class,
                () -> JacksonCodec.decodeAs(json, (TypeReference<?>) null));
    }

    @Test
    void decodeAs_typeReferenceJsonNodeType() {
        JsonNode array = objectMapper.valueToTree(List.of(4, 2));

        assertSame(array,
                JacksonCodec.decodeAs(array, new TypeReference<ArrayNode>() {
                }));
        TypeReference<ObjectNode> objectNode = new TypeReference<>() {
        };
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JacksonCodec.decodeAs(array, objectNode));
        assertEquals("Cannot decode JSON of type ARRAY as "
                + ObjectNode.class.getName(), exception.getMessage());
        assertNull(JacksonCodec.decodeAs(objectMapper.nullNode(), objectNode));
    }

    @Test
    void decodeAs_javaType() {
        TypeFactory types = objectMapper.getTypeFactory();
        JavaType listOfInts = types
                .constructType(new TypeReference<List<Integer>>() {
                });
        JsonNode json = objectMapper.valueToTree(List.of(4, 2));

        assertEquals(List.of(4, 2), JacksonCodec.decodeAs(json, listOfInts));
        assertNull(JacksonCodec.decodeAs(objectMapper.nullNode(), listOfInts));
        assertEquals(json, JacksonCodec.decodeAs(json,
                types.constructType(JsonNode.class)));
        JsonNode text = objectMapper.valueToTree("abc");
        JavaType integer = types.constructType(Integer.class);
        assertThrows(IllegalArgumentException.class,
                () -> JacksonCodec.decodeAs(text, integer));
        JavaType objectNode = types.constructType(ObjectNode.class);
        assertThrows(IllegalArgumentException.class,
                () -> JacksonCodec.decodeAs(json, objectNode));
        assertNull(JacksonCodec.decodeAs(objectMapper.nullNode(), objectNode));
    }

    @Test
    void decodeAs_jsonValue() {
        ObjectNode json = objectMapper.createObjectNode();
        json.put("foo", "bar");
        assertEquals(json, JacksonCodec.decodeAs(json, JsonNode.class));
    }

    @Test
    void decodeAs_jsonValueWrongType_illegalArgumentException() {
        ObjectNode json = objectMapper.createObjectNode();
        json.put("foo", "bar");
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JacksonCodec.decodeAs(json, NumericNode.class));
        assertTrue(exception.getMessage().contains("OBJECT"),
                exception.getMessage());
    }

    @Test
    void testSimpleBeanSerialization() {
        SimpleBean bean = new SimpleBean("Test", 42);

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(bean);

        // Should be directly encoded as JSON object
        assertTrue(encoded.isObject(), "Should be object");
        assertEquals("Test", encoded.get("text").asString());
        assertEquals(42, encoded.get("value").asInt());
    }

    @Test
    void testNestedBeanSerialization() {
        NestedBean nested = new NestedBean("inner", 123);
        OuterBean outer = new OuterBean("outer", nested);

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(outer);

        // Should be directly encoded as JSON object
        assertTrue(encoded.isObject(), "Should be object");
        assertEquals("outer", encoded.get("name").asString());

        JsonNode nestedJson = encoded.get("nested");
        assertEquals("inner", nestedJson.get("text").asString());
        assertEquals(123, nestedJson.get("number").asInt());
    }

    @Test
    void testComplexTypeSerialization() {
        // Test Object - should serialize as empty object
        Object obj = new Object();
        JsonNode objEncoded = JacksonCodec.encodeWithTypeInfo(obj);
        assertTrue(objEncoded.isObject(),
                "Object should serialize as JSON object");
        assertEquals(0, objEncoded.size(),
                "Object should serialize as empty object");

        // Test StateNode - should serialize as object with state properties
        StateNode stateNode = new StateNode();
        JsonNode stateNodeEncoded = JacksonCodec.encodeWithTypeInfo(stateNode);
        assertTrue(stateNodeEncoded.isObject(),
                "StateNode should serialize as JSON object");
        // StateNode should have some internal structure
        assertTrue(stateNodeEncoded.size() > 0,
                "StateNode should have properties");

        // Test Date - should serialize as timestamp number or ISO string
        Date date = new Date(1234567890000L); // Fixed timestamp for consistent
                                              // testing
        JsonNode dateEncoded = JacksonCodec.encodeWithTypeInfo(date);
        assertTrue(dateEncoded.isNumber() || dateEncoded.isTextual(),
                "Date should serialize as number or string");
        if (dateEncoded.isNumber()) {
            assertEquals(1234567890000L, dateEncoded.asLong(),
                    "Date should serialize to correct timestamp");
        }

        // Test String array - should serialize as JSON array
        String[] stringArray = new String[] { "hello", "world" };
        JsonNode arrayEncoded = JacksonCodec.encodeWithTypeInfo(stringArray);
        assertTrue(arrayEncoded.isArray(),
                "String array should serialize as JSON array");
        assertEquals(2, arrayEncoded.size(),
                "Array should have correct length");
        assertEquals("hello", arrayEncoded.get(0).asString(),
                "First element should be correct");
        assertEquals("world", arrayEncoded.get(1).asString(),
                "Second element should be correct");

        // Test ArrayList - should serialize as JSON array
        ArrayList<String> arrayList = new ArrayList<>();
        arrayList.add("item1");
        arrayList.add("item2");
        JsonNode listEncoded = JacksonCodec.encodeWithTypeInfo(arrayList);
        assertTrue(listEncoded.isArray(),
                "ArrayList should serialize as JSON array");
        assertEquals(2, listEncoded.size(), "List should have correct size");
        assertEquals("item1", listEncoded.get(0).asString(),
                "First list item should be correct");
        assertEquals("item2", listEncoded.get(1).asString(),
                "Second list item should be correct");

        // Test HashSet - should serialize as JSON array (order may vary)
        HashSet<String> hashSet = new HashSet<>();
        hashSet.add("value1");
        hashSet.add("value2");
        JsonNode setEncoded = JacksonCodec.encodeWithTypeInfo(hashSet);
        assertTrue(setEncoded.isArray(),
                "HashSet should serialize as JSON array");
        assertEquals(2, setEncoded.size(), "Set should have correct size");
        // Verify both values are present (order not guaranteed with HashSet)
        boolean hasValue1 = false, hasValue2 = false;
        for (JsonNode node : setEncoded) {
            String value = node.asString();
            if ("value1".equals(value))
                hasValue1 = true;
            if ("value2".equals(value))
                hasValue2 = true;
        }
        assertTrue(hasValue1, "Set should contain value1");
        assertTrue(hasValue2, "Set should contain value2");

        // Test HashMap - should serialize as JSON object
        HashMap<String, Object> hashMap = new HashMap<>();
        hashMap.put("key1", "stringValue");
        hashMap.put("key2", 42);
        hashMap.put("key3", true);
        JsonNode mapEncoded = JacksonCodec.encodeWithTypeInfo(hashMap);
        assertTrue(mapEncoded.isObject(),
                "HashMap should serialize as JSON object");
        assertEquals(3, mapEncoded.size(), "Map should have correct size");
        assertEquals("stringValue", mapEncoded.get("key1").asString(),
                "String value should be correct");
        assertEquals(42, mapEncoded.get("key2").asInt(),
                "Integer value should be correct");
        assertEquals(true, mapEncoded.get("key3").asBoolean(),
                "Boolean value should be correct");
    }

    // Test classes
    private static class SimpleBean {
        public String text;
        public int value;

        public SimpleBean() {
        }

        public SimpleBean(String text, int value) {
            this.text = text;
            this.value = value;
        }
    }

    private static class NestedBean {
        public String text;
        public int number;

        public NestedBean() {
        }

        public NestedBean(String text, int number) {
            this.text = text;
            this.number = number;
        }
    }

    private static class OuterBean {
        public String name;
        public NestedBean nested;

        public OuterBean() {
        }

        public OuterBean(String name, NestedBean nested) {
            this.name = name;
            this.nested = nested;
        }
    }

    @Test
    void testDecodeAsSimpleBean() {
        ObjectNode json = objectMapper.createObjectNode();
        json.put("text", "TestBean");
        json.put("value", 42);

        SimpleBean decoded = JacksonCodec.decodeAs(json, SimpleBean.class);

        assertEquals("TestBean", decoded.text);
        assertEquals(42, decoded.value);
    }

    @Test
    void testDecodeAsNestedBean() {
        ObjectNode nestedJson = objectMapper.createObjectNode();
        nestedJson.put("text", "NestedTest");
        nestedJson.put("number", 456);

        ObjectNode outerJson = objectMapper.createObjectNode();
        outerJson.put("name", "OuterTest");
        outerJson.set("nested", nestedJson);

        OuterBean decoded = JacksonCodec.decodeAs(outerJson, OuterBean.class);

        assertEquals("OuterTest", decoded.name);
        assertEquals("NestedTest", decoded.nested.text);
        assertEquals(456, decoded.nested.number);
    }

    @Test
    void testDecodeAsNullValue() {
        JsonNode nullNode = objectMapper.nullNode();

        SimpleBean decoded = JacksonCodec.decodeAs(nullNode, SimpleBean.class);
        assertNull(decoded);
    }

    @Test
    void testDecodeAsInvalidJson() {
        JsonNode invalidJson = objectMapper.valueToTree("not an object");

        try {
            JacksonCodec.decodeAs(invalidJson, SimpleBean.class);
            fail("Should have thrown IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(
                    e.getMessage().contains("Cannot deserialize JSON to type"));
        }
    }

    @Test
    void testDecodeAsForPrimitiveTypes() {
        assertEquals("test", JacksonCodec
                .decodeAs(objectMapper.valueToTree("test"), String.class));
        assertEquals(Integer.valueOf(42), JacksonCodec
                .decodeAs(objectMapper.valueToTree(42), Integer.class));
        assertEquals(Boolean.TRUE, JacksonCodec
                .decodeAs(objectMapper.valueToTree(true), Boolean.class));
        assertEquals(Double.valueOf(3.14), JacksonCodec
                .decodeAs(objectMapper.valueToTree(3.14), Double.class));
    }

    @Test
    void testListOfBeansSerialization() {
        List<SimpleBean> beanList = Arrays.asList(new SimpleBean("First", 1),
                new SimpleBean("Second", 2), new SimpleBean("Third", 3));

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(beanList);

        // Should be direct array
        assertTrue(encoded.isArray(), "Should be array");
        assertEquals(3, encoded.size(), "Should have 3 beans");

        assertEquals("First", encoded.get(0).get("text").asString());
        assertEquals(1, encoded.get(0).get("value").asInt());
        assertEquals("Second", encoded.get(1).get("text").asString());
        assertEquals(2, encoded.get(1).get("value").asInt());
        assertEquals("Third", encoded.get(2).get("text").asString());
        assertEquals(3, encoded.get(2).get("value").asInt());
    }

    @Test
    void testListOfBeansDeserialization() {
        // Create JSON array manually
        ObjectNode bean1 = objectMapper.createObjectNode();
        bean1.put("text", "FirstBean");
        bean1.put("value", 100);

        ObjectNode bean2 = objectMapper.createObjectNode();
        bean2.put("text", "SecondBean");
        bean2.put("value", 200);

        JsonNode arrayJson = objectMapper.createArrayNode().add(bean1)
                .add(bean2);

        // Test that Jackson can handle List<SimpleBean> deserialization
        List<SimpleBean> decoded = JacksonUtils.getMapper().convertValue(
                arrayJson, JacksonUtils.getMapper().getTypeFactory()
                        .constructCollectionType(List.class, SimpleBean.class));

        assertEquals(2, decoded.size(), "Should have 2 elements");
        assertEquals("FirstBean", decoded.get(0).text);
        assertEquals(100, decoded.get(0).value);
        assertEquals("SecondBean", decoded.get(1).text);
        assertEquals(200, decoded.get(1).value);
    }

    @Test
    void testSetOfBeansSerialization() {
        Set<SimpleBean> beanSet = new HashSet<>(Arrays.asList(
                new SimpleBean("Alpha", 10), new SimpleBean("Beta", 20)));

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(beanSet);

        // With the new approach, sets are directly serialized as JSON arrays
        assertTrue(encoded.isArray(), "Should be array");
        assertEquals(2, encoded.size(), "Should have 2 elements");

        // Since Set order is not guaranteed, collect all texts and values
        Set<String> texts = new HashSet<>();
        Set<Integer> values = new HashSet<>();
        for (JsonNode node : encoded) {
            texts.add(node.get("text").asString());
            values.add(node.get("value").asInt());
        }

        assertTrue(texts.contains("Alpha"), "Should contain Alpha");
        assertTrue(texts.contains("Beta"), "Should contain Beta");
        assertTrue(values.contains(10), "Should contain value 10");
        assertTrue(values.contains(20), "Should contain value 20");
    }

    @Test
    void testSetOfBeansDeserialization() {
        // Create JSON array manually
        ObjectNode bean1 = objectMapper.createObjectNode();
        bean1.put("text", "Gamma");
        bean1.put("value", 300);

        ObjectNode bean2 = objectMapper.createObjectNode();
        bean2.put("text", "Delta");
        bean2.put("value", 400);

        JsonNode arrayJson = objectMapper.createArrayNode().add(bean1)
                .add(bean2);

        // Test that Jackson can handle Set<SimpleBean> deserialization
        Set<SimpleBean> decoded = JacksonUtils.getMapper().convertValue(
                arrayJson, JacksonUtils.getMapper().getTypeFactory()
                        .constructCollectionType(Set.class, SimpleBean.class));

        assertEquals(2, decoded.size(), "Should have 2 elements");

        // Since Set order is not guaranteed, collect all texts and values
        Set<String> texts = decoded.stream().map(b -> b.text)
                .collect(java.util.stream.Collectors.toSet());
        Set<Integer> values = decoded.stream().map(b -> b.value)
                .collect(java.util.stream.Collectors.toSet());

        assertTrue(texts.contains("Gamma"), "Should contain Gamma");
        assertTrue(texts.contains("Delta"), "Should contain Delta");
        assertTrue(values.contains(300), "Should contain value 300");
        assertTrue(values.contains(400), "Should contain value 400");
    }

    @Test
    void testListOfIntegersSerialization() {
        List<Integer> integerList = List.of(1, 2, 3);

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(integerList);

        // Should be direct array
        assertTrue(encoded.isArray(), "Should be array");
        assertEquals(3, encoded.size(), "Should have 3 integers");
        assertEquals(1, encoded.get(0).asInt());
        assertEquals(2, encoded.get(1).asInt());
        assertEquals(3, encoded.get(2).asInt());
    }

    @Test
    void testMapOfBeansSerialization() {
        Map<String, SimpleBean> beanMap = new HashMap<>();
        beanMap.put("first", new SimpleBean("FirstBean", 100));
        beanMap.put("second", new SimpleBean("SecondBean", 200));
        beanMap.put("third", new SimpleBean("ThirdBean", 300));

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(beanMap);

        // Should be JSON object
        assertTrue(encoded.isObject(), "Should be object");
        assertEquals(3, encoded.size(), "Should have 3 entries");

        assertEquals("FirstBean", encoded.get("first").get("text").asString());
        assertEquals(100, encoded.get("first").get("value").asInt());
        assertEquals("SecondBean",
                encoded.get("second").get("text").asString());
        assertEquals(200, encoded.get("second").get("value").asInt());
        assertEquals("ThirdBean", encoded.get("third").get("text").asString());
        assertEquals(300, encoded.get("third").get("value").asInt());
    }

    @Test
    void testMapOfBeansDeserialization() {
        // Create JSON object manually
        ObjectNode bean1 = objectMapper.createObjectNode();
        bean1.put("text", "Alpha");
        bean1.put("value", 111);

        ObjectNode bean2 = objectMapper.createObjectNode();
        bean2.put("text", "Beta");
        bean2.put("value", 222);

        ObjectNode mapJson = objectMapper.createObjectNode();
        mapJson.set("keyA", bean1);
        mapJson.set("keyB", bean2);

        // Test that Jackson can handle Map<String, SimpleBean> deserialization
        Map<String, SimpleBean> decoded = JacksonUtils.getMapper().convertValue(
                mapJson,
                JacksonUtils.getMapper().getTypeFactory().constructMapType(
                        Map.class, String.class, SimpleBean.class));

        assertEquals(2, decoded.size(), "Should have 2 entries");
        assertNotNull(decoded.get("keyA"), "Should have keyA");
        assertEquals("Alpha", decoded.get("keyA").text);
        assertEquals(111, decoded.get("keyA").value);
        assertNotNull(decoded.get("keyB"), "Should have keyB");
        assertEquals("Beta", decoded.get("keyB").text);
        assertEquals(222, decoded.get("keyB").value);
    }

    @Test
    void testNestedMapSerialization() {
        Map<String, Object> nestedMap = new HashMap<>();
        nestedMap.put("bean", new SimpleBean("NestedBean", 999));
        nestedMap.put("number", 42);
        nestedMap.put("text", "Hello");

        Map<String, Object> outerMap = new HashMap<>();
        outerMap.put("nested", nestedMap);
        outerMap.put("simple", "value");

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(outerMap);

        // Should be JSON object
        assertTrue(encoded.isObject(), "Should be object");
        assertEquals(2, encoded.size(), "Should have 2 entries");
        assertEquals("value", encoded.get("simple").asString());

        JsonNode nestedJson = encoded.get("nested");
        assertTrue(nestedJson.isObject(), "Nested should be object");
        assertEquals(42, nestedJson.get("number").asInt());
        assertEquals("Hello", nestedJson.get("text").asString());
        assertEquals("NestedBean",
                nestedJson.get("bean").get("text").asString());
        assertEquals(999, nestedJson.get("bean").get("value").asInt());
    }

    @Test
    void testListOfComponentElementsSerialization() {
        // Create elements directly instead of through components to avoid
        // attachment issues
        Element element1 = ElementFactory.createDiv();
        Element element2 = ElementFactory.createDiv();

        StateTree tree = new StateTree(new UI().getInternals(),
                ElementChildrenList.class);
        tree.getRootNode().getFeature(ElementChildrenList.class).add(0,
                element1.getNode());
        tree.getRootNode().getFeature(ElementChildrenList.class).add(1,
                element2.getNode());

        // Test list of elements (the proper way)
        List<Element> elementList = Arrays.asList(element1, element2);
        JsonNode listEncoded = JacksonCodec.encodeWithTypeInfo(elementList);
        assertTrue(listEncoded.isArray(), "Should be array");
        assertEquals(2, listEncoded.size(), "Should have 2 elements");

        // Elements should serialize as @v-node references
        JsonNode element1Json = listEncoded.get(0);
        assertTrue(element1Json.isObject(), "First element should be object");
        assertTrue(element1Json.has("@v-node"),
                "First element should have @v-node");
        assertEquals(element1.getNode().getId(),
                element1Json.get("@v-node").asInt());

        JsonNode element2Json = listEncoded.get(1);
        assertTrue(element2Json.isObject(), "Second element should be object");
        assertTrue(element2Json.has("@v-node"),
                "Second element should have @v-node");
        assertEquals(element2.getNode().getId(),
                element2Json.get("@v-node").asInt());
    }

    @Test
    void testBeanWithComponentSerialization() {
        TestComponent component = new TestComponent();
        BeanWithComponent bean = new BeanWithComponent("TestComponent",
                component, 42);

        // Test bean list containing detached components
        List<BeanWithComponent> beanList = Arrays.asList(bean);
        JsonNode listEncoded = JacksonCodec.encodeWithTypeInfo(beanList);
        assertTrue(listEncoded.isArray(), "Should be array");
        assertEquals(1, listEncoded.size(), "Should have 1 bean");

        JsonNode beanJson = listEncoded.get(0);
        assertTrue(beanJson.isObject(), "Bean should serialize as object");
        assertEquals("TestComponent", beanJson.get("name").asString());
        assertEquals(42, beanJson.get("value").asInt());
        assertTrue(beanJson.has("component"),
                "Bean should have component field");

        JsonNode componentJson = beanJson.get("component");
        assertTrue(componentJson.isNull(),
                "Detached component should serialize as null");
    }

    @Test
    void testArrayWithComponentsSerialization() {
        TestComponent component1 = new TestComponent();
        TestComponent component2 = new TestComponent();

        TestComponent[] componentArray = new TestComponent[] { component1,
                component2 };

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(componentArray);

        assertTrue(encoded.isArray(), "Should be array");
        assertEquals(2, encoded.size(), "Should have 2 components");

        // Detached components should serialize as null
        JsonNode first = encoded.get(0);
        assertTrue(first.isNull(), "First detached component should be null");

        JsonNode second = encoded.get(1);
        assertTrue(second.isNull(), "Second detached component should be null");
    }

    @Test
    void testListOfBeansWithComponentsSerialization() {
        TestComponent component1 = new TestComponent();
        TestComponent component2 = new TestComponent();

        List<BeanWithComponent> beanList = Arrays.asList(
                new BeanWithComponent("First", component1, 10),
                new BeanWithComponent("Second", component2, 20));

        JsonNode encoded = JacksonCodec.encodeWithTypeInfo(beanList);

        assertTrue(encoded.isArray(), "Should be array");
        assertEquals(2, encoded.size(), "Should have 2 beans");

        // First bean
        JsonNode firstBean = encoded.get(0);
        assertEquals("First", firstBean.get("name").asString());
        assertEquals(10, firstBean.get("value").asInt());
        assertTrue(firstBean.has("component"),
                "First bean should have component");
        JsonNode firstComponent = firstBean.get("component");
        assertTrue(firstComponent.isNull(),
                "First detached component should be null");

        // Second bean
        JsonNode secondBean = encoded.get(1);
        assertEquals("Second", secondBean.get("name").asString());
        assertEquals(20, secondBean.get("value").asInt());
        assertTrue(secondBean.has("component"),
                "Second bean should have component");
        JsonNode secondComponent = secondBean.get("component");
        assertTrue(secondComponent.isNull(),
                "Second detached component should be null");
    }

    public static class TestComponent extends Component {
        public TestComponent() {
            super(ElementFactory.createDiv());
        }
    }

    public static class BeanWithComponent {
        public String name;
        public TestComponent component;
        public int value;

        public BeanWithComponent() {
        }

        public BeanWithComponent(String name, TestComponent component,
                int value) {
            this.name = name;
            this.component = component;
            this.value = value;
        }
    }

    @Test
    void testTypeReferenceListDeserialization() {
        // Create JSON array with bean objects
        ObjectNode bean1 = objectMapper.createObjectNode();
        bean1.put("text", "FirstBean");
        bean1.put("value", 100);

        ObjectNode bean2 = objectMapper.createObjectNode();
        bean2.put("text", "SecondBean");
        bean2.put("value", 200);

        JsonNode arrayJson = objectMapper.createArrayNode().add(bean1)
                .add(bean2);

        // Deserialize using TypeReference
        TypeReference<List<SimpleBean>> typeRef = new TypeReference<List<SimpleBean>>() {
        };
        List<SimpleBean> result = JacksonCodec.decodeAs(arrayJson, typeRef);

        assertNotNull(result, "Result should not be null");
        assertEquals(2, result.size(), "Should have 2 elements");
        assertEquals("FirstBean", result.get(0).text);
        assertEquals(100, result.get(0).value);
        assertEquals("SecondBean", result.get(1).text);
        assertEquals(200, result.get(1).value);
    }

    @Test
    void testTypeReferenceMapDeserialization() {
        // Create JSON object with bean values
        ObjectNode bean1 = objectMapper.createObjectNode();
        bean1.put("text", "Alpha");
        bean1.put("value", 111);

        ObjectNode bean2 = objectMapper.createObjectNode();
        bean2.put("text", "Beta");
        bean2.put("value", 222);

        ObjectNode mapJson = objectMapper.createObjectNode();
        mapJson.set("keyA", bean1);
        mapJson.set("keyB", bean2);

        // Deserialize using TypeReference
        TypeReference<Map<String, SimpleBean>> typeRef = new TypeReference<Map<String, SimpleBean>>() {
        };
        Map<String, SimpleBean> result = JacksonCodec.decodeAs(mapJson,
                typeRef);

        assertNotNull(result, "Result should not be null");
        assertEquals(2, result.size(), "Should have 2 entries");
        assertEquals("Alpha", result.get("keyA").text);
        assertEquals(111, result.get("keyA").value);
        assertEquals("Beta", result.get("keyB").text);
        assertEquals(222, result.get("keyB").value);
    }

    @Test
    void testTypeReferenceNestedList() {
        // Create nested structure: List<Map<String, SimpleBean>>
        ObjectNode innerBean = objectMapper.createObjectNode();
        innerBean.put("text", "Nested");
        innerBean.put("value", 999);

        ObjectNode innerMap = objectMapper.createObjectNode();
        innerMap.set("item", innerBean);

        JsonNode outerArray = objectMapper.createArrayNode().add(innerMap);

        // Deserialize using TypeReference
        TypeReference<List<Map<String, SimpleBean>>> typeRef = new TypeReference<List<Map<String, SimpleBean>>>() {
        };
        List<Map<String, SimpleBean>> result = JacksonCodec.decodeAs(outerArray,
                typeRef);

        assertNotNull(result, "Result should not be null");
        assertEquals(1, result.size(), "Should have 1 element");
        assertTrue(result.get(0).containsKey("item"),
                "First element should have 'item' key");
        assertEquals("Nested", result.get(0).get("item").text);
        assertEquals(999, result.get(0).get("item").value);
    }

    @Test
    void testTypeReferenceNullHandling() {
        JsonNode nullJson = objectMapper.nullNode();

        TypeReference<List<SimpleBean>> typeRef = new TypeReference<List<SimpleBean>>() {
        };
        List<SimpleBean> result = JacksonCodec.decodeAs(nullJson, typeRef);

        assertNull(result, "Null JSON should deserialize to null");
    }

    @Test
    void testTypeReferenceListOfPrimitives() {
        JsonNode arrayJson = objectMapper.createArrayNode().add(10).add(20)
                .add(30);

        TypeReference<List<Integer>> typeRef = new TypeReference<List<Integer>>() {
        };
        List<Integer> result = JacksonCodec.decodeAs(arrayJson, typeRef);

        assertNotNull(result, "Result should not be null");
        assertEquals(3, result.size(), "Should have 3 elements");
        assertEquals(Integer.valueOf(10), result.get(0));
        assertEquals(Integer.valueOf(20), result.get(1));
        assertEquals(Integer.valueOf(30), result.get(2));
    }

    @Test
    void testNestedRecordDeserialization() {
        // Test that nested records work for event data pattern
        record EventDetails(int button, int clientX, int clientY) {
        }
        record MouseEventData(EventDetails event, String type) {
        }

        // Create JSON matching the structure
        ObjectNode eventNode = objectMapper.createObjectNode();
        eventNode.put("button", 0);
        eventNode.put("clientX", 150);
        eventNode.put("clientY", 200);

        ObjectNode rootNode = objectMapper.createObjectNode();
        rootNode.set("event", eventNode);
        rootNode.put("type", "click");

        // Deserialize using Class
        MouseEventData result = JacksonCodec.decodeAs(rootNode,
                MouseEventData.class);

        assertNotNull(result, "Result should not be null");
        assertEquals("click", result.type(), "Type should match");
        assertNotNull(result.event(), "Event should not be null");
        assertEquals(0, result.event().button(), "Button should be 0");
        assertEquals(150, result.event().clientX(), "ClientX should be 150");
        assertEquals(200, result.event().clientY(), "ClientY should be 200");
    }

    @Test
    void testNestedRecordWithTypeReference() {
        // Test List<Record> deserialization
        record Point(int x, int y) {
        }

        ObjectNode point1 = objectMapper.createObjectNode();
        point1.put("x", 10);
        point1.put("y", 20);

        ObjectNode point2 = objectMapper.createObjectNode();
        point2.put("x", 30);
        point2.put("y", 40);

        JsonNode arrayJson = objectMapper.createArrayNode().add(point1)
                .add(point2);

        TypeReference<List<Point>> typeRef = new TypeReference<List<Point>>() {
        };
        List<Point> result = JacksonCodec.decodeAs(arrayJson, typeRef);

        assertNotNull(result, "Result should not be null");
        assertEquals(2, result.size(), "Should have 2 points");
        assertEquals(10, result.get(0).x());
        assertEquals(20, result.get(0).y());
        assertEquals(30, result.get(1).x());
        assertEquals(40, result.get(1).y());
    }
}
