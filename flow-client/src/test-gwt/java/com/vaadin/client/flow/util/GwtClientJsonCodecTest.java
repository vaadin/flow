/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.client.flow.util;

import java.util.function.Function;

import org.junit.Test;

import com.vaadin.client.ClientEngineTestBase;
import com.vaadin.client.flow.StateNode;
import com.vaadin.client.flow.StateTree;
import com.vaadin.client.flow.collection.JsArray;

import elemental.js.dom.JsElement;
import elemental.json.Json;
import elemental.json.JsonArray;
import elemental.json.JsonValue;

public class GwtClientJsonCodecTest extends ClientEngineTestBase {

    /**
     * Helper method to get property from a decoded object. The decoded object
     * is a native JS object, so we need to use native access.
     */
    private static native Object getObjectProperty(Object obj, String key)
    /*-{
        return obj[key];
    }-*/;

    @Test
    public void decodeWithoutTypeInfo() {
        decodePrimitiveValues(ClientJsonCodec::decodeWithoutTypeInfo);
    }

    private static void decodePrimitiveValues(
            Function<JsonValue, Object> decoder) {
        assertEquals("string", decoder.apply(Json.create("string")));

        assertEquals(Double.valueOf(3.14),
                decoder.apply(Json.create(3.14)));

        assertEquals(Boolean.TRUE, decoder.apply(Json.create(true)));

        assertNull(decoder.apply(Json.createNull()));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testDecodeWithoutTypeInfo_arrayUnsupported() {
        ClientJsonCodec.decodeWithoutTypeInfo(Json.createArray());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testDecodeWithoutTypeInfo_objectUnsupported() {
        ClientJsonCodec.decodeWithoutTypeInfo(Json.createObject());
    }

    @Test
    public void decodeWithTypeInfo_primitives() {
        decodePrimitiveValues(
                json -> ClientJsonCodec.decodeWithTypeInfo(null, json));
    }

    @Test
    public void decodeWithTypeInfo_array() {
        // Create a simple JSON array directly
        JsonArray json = Json.createArray();
        json.set(0, "string");
        json.set(1, true);

        Object decoded = ClientJsonCodec.decodeWithTypeInfo(null, json);

        assertTrue(decoded instanceof JsArray);
        JsArray<?> decodedArray = (JsArray<?>) decoded;

        assertEquals(2, decodedArray.length());
        assertEquals("string", decodedArray.get(0));
        assertEquals(Boolean.TRUE, decodedArray.get(1));
    }

    @Test
    public void decodeWithTypeInfo_element() {
        StateTree tree = new StateTree(null);
        StateNode node = new StateNode(42, tree);
        tree.registerNode(node);

        JsElement element = createTestElement();
        node.setDomNode(element);

        // Parse @v-node format from JSON string
        Object decoded = ClientJsonCodec.decodeWithTypeInfo(tree,
                Json.parse("{\"@v-node\": 42}"));

        assertSame(element, decoded);
    }

    @Test
    public void encodeWithoutTypeInfo() {
        encodePrimitiveValues(ClientJsonCodec::encodeWithoutTypeInfo);
    }

    private static native JsElement createTestElement()
    /*-{
        return document.createElement('div');
    }-*/;

    @Test
    public void decodeStateNode_node() {
        StateTree tree = new StateTree(null);
        StateNode node = new StateNode(43, tree);
        tree.registerNode(node);

        JsElement element = createTestElement();
        node.setDomNode(element);

        // Parse @v-node format from JSON string
        StateNode decoded = ClientJsonCodec.decodeStateNode(tree,
                Json.parse("{\"@v-node\": 43}"));

        assertSame(node, decoded);
    }

    @Test
    public void decodeStateNode_array() {
        // Create a simple JSON array directly
        JsonArray json = Json.createArray();
        json.set(0, "string");
        json.set(1, true);

        assertNull(ClientJsonCodec.decodeStateNode(null, json));
    }

    @Test
    public void decodeStateNode_primitive() {
        assertNull(
                ClientJsonCodec.decodeStateNode(null, Json.create("string")));
    }

    private static void encodePrimitiveValues(
            Function<Object, JsonValue> encoder) {

        assertJsonEquals(Json.create("string"), encoder.apply("string"));

        assertJsonEquals(Json.create(3.14),
                encoder.apply(Double.valueOf(3.14)));

        assertJsonEquals(Json.create(true), encoder.apply(Boolean.TRUE));

        assertJsonEquals(Json.createNull(), encoder.apply(null));
    }

    private static void assertJsonEquals(JsonValue expected, JsonValue actual) {
        assertEquals(
                "JSON values do not match",
                expected.toJson(), actual.toJson());
    }

    @Test
    public void decodeWithTypeInfo_unknownVType_throwsException() {
        // Test that unknown @v- prefixed types are rejected for forward
        // compatibility
        elemental.json.JsonObject unknownType = Json.createObject();
        unknownType.put("@v-unknown", "someValue");

        try {
            ClientJsonCodec.decodeWithTypeInfo(null, unknownType);
            fail(
                    "Expected IllegalArgumentException for unknown @v- type");
        } catch (IllegalArgumentException e) {
            assertTrue(
                    "Exception message should mention the unknown key",
                    e.getMessage().contains("@v-unknown"));
        }
    }

    @Test
    public void decodeStateNode_unknownVType_throwsException() {
        // Test that unknown @v- prefixed types are rejected in decodeStateNode
        // too
        elemental.json.JsonObject unknownType = Json.createObject();
        unknownType.put("@v-future", 42);

        try {
            ClientJsonCodec.decodeStateNode(null, unknownType);
            fail(
                    "Expected IllegalArgumentException for unknown @v- type");
        } catch (IllegalArgumentException e) {
            assertTrue(
                    "Exception message should mention the unknown key",
                    e.getMessage().contains("@v-future"));
        }
    }

    @Test
    public void decodeWithTypeInfo_deeplyNestedRecursiveDecoding() {
        StateTree tree = new StateTree(null);
        StateNode node = new StateNode(400, tree);
        tree.registerNode(node);

        JsElement element = createTestElement();
        node.setDomNode(element);

        // Parse deeply nested structure from JSON string: object -> array -> object ->
        // array -> @v-node
        String json = "" //
                + "{" //
                + "    \"level\": 1," //
                + "    \"nested\": [" //
                + "        \"top\"," //
                + "        {" //
                + "            \"level\": 2," //
                + "            \"data\": [" //
                + "                {" //
                + "                    \"level\": 3," //
                + "                    \"content\": [" //
                + "                        \"deep\"," //
                + "                        {\"@v-node\": 400}" //
                + "                    ]" //
                + "                }," //
                + "                true" //
                + "            ]" //
                + "        }" //
                + "    ]" //
                + "}";
        JsonValue jsonValue = Json.parse(json);

        Object decoded = ClientJsonCodec.decodeWithTypeInfo(tree, jsonValue);

        // Should return a native JS object with recursively decoded nested
        // structures
        assertEquals(Double.valueOf(1.0),
                getObjectProperty(decoded, "level"));

        JsArray<?> nestedArray = (JsArray<?>) getObjectProperty(decoded,
                "nested");
        assertEquals("top", nestedArray.get(0));

        Object midResult = nestedArray.get(1);
        assertEquals(Double.valueOf(2.0),
                getObjectProperty(midResult, "level"));

        JsArray<?> dataArray = (JsArray<?>) getObjectProperty(midResult,
                "data");
        assertEquals(Boolean.TRUE, dataArray.get(1));

        Object deepResult = dataArray.get(0);
        assertEquals(3.0,
                getObjectProperty(deepResult, "level"));

        JsArray<?> contentArray = (JsArray<?>) getObjectProperty(deepResult,
                "content");
        assertEquals("deep", contentArray.get(0));
        assertSame("Deeply nested element should be decoded to DOM node",
                element, contentArray.get(1));
    }

}
