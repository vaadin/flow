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

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collector;
import java.util.stream.DoubleStream;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.core.util.Separators.Spacing;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.BaseJsonNode;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.JsonNodeType;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.ValueNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.dom.Node;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.internal.JsDefinitionProxy;

/**
 * Helpers for using <code>jackson</code>.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 24.7
 */
public final class JacksonUtils {

    private static final String CANNOT_CONVERT_NULL_TO_A_JSON_OBJECT = "Cannot convert null to JSON";

    private static final String CANNOT_CONVERT_NULL_TO_OBJECT = "Cannot convert null to Java object";

    private static final ObjectMapper objectMapper = createConfiguredMapper();

    private static ObjectMapper createConfiguredMapper() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(Component.class, new ComponentSerializer());
        module.addSerializer(Node.class, new NodeSerializer());
        module.addSerializer(JsSnippet.class, new SnippetSerializer());

        return JsonMapper.builder().enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .addModule(module).build();
    }

    public static ObjectMapper getMapper() {
        return objectMapper;
    }

    /**
     * Checks that the Jackson version on the classpath is compatible with this
     * version of Vaadin by verifying that expected API methods are available.
     *
     * @throws IllegalStateException
     *             if the Jackson version is not compatible
     * @since 25.1.1
     */
    public static void checkJacksonCompatibility() {
        try {
            ObjectMapper.class.getMethod("treeToValue", JsonNode.class,
                    Class.class);
        } catch (NoSuchMethodException e) {
            String jacksonVersion = "unknown";
            try {
                jacksonVersion = ObjectMapper.class.getPackage()
                        .getImplementationVersion();
            } catch (Exception ignored) {
                // ignore, we'll report "unknown"
            }
            throw new IllegalStateException(
                    "The Jackson version on the classpath (" + jacksonVersion
                            + ") is not compatible with this version of"
                            + " Vaadin. If you are using Spring Boot, make"
                            + " sure it is version 4.0.4 or newer (using"
                            + " Jackson 3.1). If you have a Jackson 3.0"
                            + " dependency, upgrade it to 3.1. If you have"
                            + " a Jackson 2 dependency, upgrade it to 2.21"
                            + " or later. In other cases, check"
                            + " https://github.com/vaadin/platform/"
                            + "releases/tag/25.1.0 for more details.",
                    e);
        }
    }

    /**
     * Create a new ObjectNode.
     *
     * @return ObjectNode
     */
    public static ObjectNode createObjectNode() {
        return objectMapper.createObjectNode();
    }

    /**
     * Create a new ArrayNode.
     *
     * @return ArrayNode
     */
    public static ArrayNode createArrayNode() {
        return objectMapper.createArrayNode();
    }

    /**
     * Create a nullNode for null value.
     *
     * @return NullNode
     * @since 24.8
     */
    public static ValueNode nullNode() {
        return (ValueNode) objectMapper.nullNode();
    }

    /**
     * Read Json string to JsonNode.
     *
     * @param json
     *            the JSON string to parse
     * @return JsonNode representation of given json string
     */
    public static ObjectNode readTree(String json) {
        try {
            return (ObjectNode) objectMapper.readTree(json);
        } catch (JacksonException e) {
            throw new JsonDecodingException("Could not parse json content", e);
        }
    }

    /**
     * Create a JsonNode from value.
     *
     * @param value
     *            the value to convert to a JsonNode
     * @return JsonNode for given value content
     */
    public static JsonNode createNode(Object value) {
        return objectMapper.valueToTree(value);
    }

    /**
     * Collects a stream of JSON values to a JSON array.
     *
     * @author Vaadin Ltd
     * @since 24.7
     */
    private static final class ArrayNodeCollector
            implements Collector<JsonNode, ArrayNode, ArrayNode> {
        @Override
        public Supplier<ArrayNode> supplier() {
            return objectMapper::createArrayNode;
        }

        @Override
        public BiConsumer<ArrayNode, JsonNode> accumulator() {
            return ArrayNode::add;
        }

        @Override
        public BinaryOperator<ArrayNode> combiner() {
            return (left, right) -> {
                for (int i = 0; i < right.size(); i++) {
                    left.add(right.get(i));
                }
                return left;
            };
        }

        @Override
        public Function<ArrayNode, ArrayNode> finisher() {
            return Function.identity();
        }

        @Override
        public Set<Characteristics> characteristics() {
            return arrayCollectorCharacteristics;
        }
    }

    private static final Set<Collector.Characteristics> arrayCollectorCharacteristics = Collections
            .unmodifiableSet(
                    EnumSet.of(Collector.Characteristics.IDENTITY_FINISH));

    private JacksonUtils() {
        // Static-only class
    }

    /**
     * Compares two json values for deep equality.
     * <p>
     * This is a helper for overcoming the fact that {@link ObjectNode} doesn't
     * override {@link Object#equals(Object)} and {
     * ObjectNode#jsEquals(ObjectNode)} is defined to use JavaScript semantics
     * where arrays and objects are equals only based on identity.
     *
     * @param a
     *            the first json value to check, may not be null
     * @param b
     *            the second json value to check, may not be null
     * @return <code>true</code> if both json values are the same;
     *         <code>false</code> otherwise
     */
    public static boolean jsonEquals(JsonNode a, JsonNode b) {
        assert a != null;
        assert b != null;

        if (a == b) {
            return true;
        }

        JsonNodeType type = a.getNodeType();
        if (type != b.getNodeType()) {
            return false;
        }

        return switch (type) {
        case NULL -> true;
        case BOOLEAN -> booleanEqual(a, b);
        case NUMBER -> numbersEqual(a, b);
        case STRING -> stringEqual(a, b);
        case OBJECT -> jsonObjectEquals(a, b);
        case ARRAY -> jsonArrayEquals((ArrayNode) a, (ArrayNode) b);
        default ->
            throw new IllegalArgumentException("Unsupported JsonType: " + type);
        };
    }

    /**
     * Compare String value of two JsonNode values.
     *
     * @param a
     *            Value one
     * @param b
     *            Value two
     * @return {@code true} if text content equals
     */
    public static boolean stringEqual(JsonNode a, JsonNode b) {
        assert a.getNodeType() == JsonNodeType.STRING;
        assert b.getNodeType() == JsonNodeType.STRING;
        return a.asString().equals(b.asString());
    }

    /**
     * Compare boolean value of two JsonNode values.
     *
     * @param a
     *            Value one
     * @param b
     *            Value two
     * @return {@code true} if text boolean equals
     */
    public static boolean booleanEqual(JsonNode a, JsonNode b) {
        assert a.getNodeType() == JsonNodeType.BOOLEAN;
        assert b.getNodeType() == JsonNodeType.BOOLEAN;
        return a.asBoolean() == b.asBoolean();
    }

    /**
     * Compare number value of two JsonNode values.
     *
     * @param a
     *            Value one
     * @param b
     *            Value two
     * @return {@code true} if number content equals
     */
    public static boolean numbersEqual(JsonNode a, JsonNode b) {
        assert a.getNodeType() == JsonNodeType.NUMBER;
        assert b.getNodeType() == JsonNodeType.NUMBER;
        return Double.doubleToRawLongBits(a.doubleValue()) == Double
                .doubleToRawLongBits(b.doubleValue());
    }

    private static boolean jsonObjectEquals(JsonNode a, JsonNode b) {
        assert a != null;
        assert b != null;

        if (a == b) {
            return true;
        }

        List<String> keys = getKeys(a);
        List<String> bkeys = getKeys(b);

        if (keys.size() != bkeys.size()) {
            return false;
        }

        for (String key : keys) {
            JsonNode value = b.get(key);
            if (value == null || !jsonEquals(a.get(key), value)) {
                return false;
            }
        }

        return true;
    }

    public static List<String> getKeys(JsonNode node) {
        List<String> keys = new ArrayList<>();
        node.propertyNames().forEach(keys::add);
        return keys;
    }

    private static boolean jsonArrayEquals(ArrayNode a, ArrayNode b) {
        assert a != null;
        assert b != null;

        if (a == b) {
            return true;
        }

        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!jsonEquals(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Creates a stream from a JSON array.
     *
     * @param <T>
     *            the stream type
     * @param array
     *            the JSON array to create a stream from
     * @return a stream of JSON values
     */
    public static <T extends JsonNode> Stream<T> stream(ArrayNode array) {
        if (array == null) {
            return Stream.empty();
        }

        return new AbstractList<T>() {
            @Override
            public T get(int index) {
                return (T) array.get(index);
            }

            @Override
            public int size() {
                return array.size();
            }
        }.stream();
    }

    /**
     * Creates a stream from a JSON array of objects. This method does not
     * verify that all items in the array are actually JSON objects instead of
     * some other JSON type.
     *
     * @param array
     *            the JSON array to create a stream from
     * @return a stream of JSON objects
     */
    public static Stream<JsonNode> objectStream(ArrayNode array) {
        return stream(array);
    }

    /**
     * Creates a double stream from a JSON array of numbers. This method does
     * not verify that all items in the array are actually JSON numbers instead
     * of some other JSON type.
     *
     * @param array
     *            the JSON array to create a stream from
     * @return a double stream of the values in the array
     */
    public static DoubleStream numberStream(ArrayNode array) {
        return JacksonUtils.<DoubleNode> stream(array)
                .mapToDouble(DoubleNode::doubleValue);
    }

    /**
     * Creates a collector that collects values into a JSON array.
     *
     * @return the collector
     */
    public static Collector<JsonNode, ArrayNode, ArrayNode> asArray() {
        return new ArrayNodeCollector();
    }

    /**
     * Creates a new JSON array with the given values.
     *
     * @param values
     *            the values that should be in the created array
     * @return the created array
     */
    public static ArrayNode createArray(JsonNode... values) {
        return Stream.of(values).collect(asArray());
    }

    /**
     * Converts the given map into a JSON object by converting each map value to
     * a JSON value.
     *
     * @param <T>
     *            the type of the map values
     * @param map
     *            the map to convert into a JSON object
     * @param itemToJson
     *            callback for converting map values to JSON
     * @return the created object
     */
    public static <T> ObjectNode createObject(Map<String, T> map,
            Function<T, JsonNode> itemToJson) {
        ObjectNode object = objectMapper.createObjectNode();

        map.forEach((key, value) -> object.set(key, itemToJson.apply(value)));

        return object;
    }

    /**
     * Converts the given bean to JSON.
     *
     * @param bean
     *            the bean to convert, not {@code null}
     * @return a JSON representation of the bean
     */
    public static ObjectNode beanToJson(Object bean) {
        Objects.requireNonNull(bean, CANNOT_CONVERT_NULL_TO_A_JSON_OBJECT);

        return objectMapper.valueToTree(bean);
    }

    /**
     * Converts the given list to JSON.
     *
     * @param list
     *            the list to convert, not {@code null}
     * @return a JSON representation of the bean
     */
    public static ArrayNode listToJson(List<?> list) {
        Objects.requireNonNull(list, CANNOT_CONVERT_NULL_TO_A_JSON_OBJECT);
        return objectMapper.valueToTree(list);
    }

    /**
     * Converts the given map to JSON.
     *
     * @param map
     *            the map to convert, not {@code null}
     * @return a JSON representation of the bean
     */
    public static ObjectNode mapToJson(Map<String, ?> map) {
        Objects.requireNonNull(map, CANNOT_CONVERT_NULL_TO_A_JSON_OBJECT);
        return objectMapper.valueToTree(map);
    }

    /**
     * Converts JsonObject into Java object of given type.
     *
     * @param jsonObject
     *            JSON object to convert, not {@code null}
     * @param tClass
     *            class of converted object instance
     * @return converted object instance
     * @param <T>
     *            type of result instance
     * @since 24.8
     */
    public static <T> T readToObject(JsonNode jsonObject, Class<T> tClass) {
        Objects.requireNonNull(jsonObject, CANNOT_CONVERT_NULL_TO_OBJECT);
        try {
            return objectMapper.treeToValue(jsonObject, tClass);
        } catch (JacksonException e) {
            throw new JsonDecodingException(
                    "Error converting JsonObject to " + tClass.getName(), e);
        }
    }

    /**
     * Converts ObjectNode into Java object of given type.
     *
     * @param jsonValue
     *            JSON value to convert, not {@code null}
     * @param tClass
     *            class of converted object instance
     * @return converted object instance
     * @param <T>
     *            type of result instance
     * @since 24.8
     */
    public static <T> T readValue(JsonNode jsonValue, Class<T> tClass) {
        return readToObject(jsonValue, tClass);
    }

    /**
     * Converts ObjectNode into Java object of given type.
     *
     * @param jsonValue
     *            JSON value to convert, not {@code null}
     * @param typeReference
     *            type reference of converted object instance
     * @return converted object instance
     * @param <T>
     *            type of result instance
     * @since 24.8
     */
    public static <T> T readValue(JsonNode jsonValue,
            TypeReference<T> typeReference) {
        Objects.requireNonNull(jsonValue, CANNOT_CONVERT_NULL_TO_OBJECT);
        try {
            return objectMapper.treeToValue(jsonValue, typeReference);
        } catch (JacksonException e) {
            throw new JsonDecodingException("Error converting ObjectNode to "
                    + typeReference.getType().getTypeName(), e);
        }
    }

    /**
     * Converts Java object into ObjectNode.
     *
     * @param object
     *            Java object to convert
     * @return converted JSON value
     */
    public static BaseJsonNode writeValue(Object object) {
        if (object == null) {
            return (BaseJsonNode) objectMapper.nullNode();
        }
        return objectMapper.valueToTree(object);
    }

    /**
     * Converts the given node into JSON suitable for writing into a file such
     * as {@literal package.json}.
     *
     * @param node
     *            the node to convert
     * @return the JSON string
     * @throws JacksonException
     *             if the node cannot be converted
     */
    public static String toFileJson(JsonNode node) throws JacksonException {
        DefaultPrettyPrinter filePrinter = new DefaultPrettyPrinter(
                Separators.createDefaultInstance()
                        .withObjectNameValueSpacing(Spacing.AFTER));
        // Force LF line endings so output (and any hash derived from it) is
        // identical across platforms; Jackson's default object indenter uses
        // the system line separator (\r\n on Windows, \n elsewhere).
        filePrinter.indentObjectsWith(new DefaultIndenter("  ", "\n"));
        return objectMapper.writer().with(filePrinter).writeValueAsString(node);
    }

    /**
     * Retrieves a nested JSON key from an object node based on a provided path.
     *
     * @param objectNode
     *            the root object node to search within
     * @param keyPath
     *            the nested key path
     * @return the value of the last key found, or {@code null}
     * @since 25.1.2
     */
    public static @Nullable JsonNode getNestedKey(ObjectNode objectNode,
            List<String> keyPath) {
        if (keyPath.isEmpty()) {
            return null;
        }
        final String firstKey = keyPath.getFirst();
        final JsonNode value = objectNode.get(firstKey);
        if (keyPath.size() == 1) {
            return value;
        } else if (value instanceof ObjectNode nestedObjectNode) {
            return getNestedKey(nestedObjectNode,
                    keyPath.subList(1, keyPath.size()));
        } else {
            return null;
        }
    }

    /**
     * Sets a nested JSON key path in an {@code ObjectNode} with the provided
     * value.
     * <p>
     * This method handles both direct and nested key assignments. If the
     * current node at the specified top-level key does not exist not an
     * {@code ObjectNode}, it converts it to one using the provided converter
     * function, before proceeding with the remaining keys in the path.
     *
     * @param objectNode
     *            the root object where the key path will be set
     * @param keyPath
     *            the nested key path
     * @param valueNode
     *            the value to be assigned
     * @param plainValueConverter
     *            a function that converts intermediate {@code null} and
     *            non-{@code ObjectNode} values into {@code ObjectNode}s when
     *            necessary for recursive traversal
     * @since 25.1.2
     */
    public static void setNestedKey(ObjectNode objectNode, List<String> keyPath,
            JsonNode valueNode,
            Function<? super JsonNode, ? extends ObjectNode> plainValueConverter) {
        if (keyPath.isEmpty()) {
            return;
        }
        final String key = keyPath.getFirst();
        if (keyPath.size() == 1) {
            objectNode.set(key, valueNode);
            return;
        }
        final JsonNode currentValueNode = objectNode.get(key);
        final ObjectNode nestedObjectNode;
        if (currentValueNode instanceof ObjectNode currentObjectNode) {
            nestedObjectNode = currentObjectNode;
        } else {
            nestedObjectNode = plainValueConverter.apply(currentValueNode);
            objectNode.set(key, nestedObjectNode);
        }
        setNestedKey(nestedObjectNode, keyPath.subList(1, keyPath.size()),
                valueNode, plainValueConverter);
    }

    /**
     * Removes a nested key from an {@code ObjectNode} based on the provided
     * path. Also removes nested objects, if they become empty after key
     * removal.
     *
     * @param objectNode
     *            the root object containing to process
     * @param keyPath
     *            the nested key path
     * @since 25.1.2
     */
    public static void removeNestedKey(ObjectNode objectNode,
            List<String> keyPath) {
        if (keyPath.isEmpty()) {
            return;
        }
        final String key = keyPath.getFirst();
        if (keyPath.size() == 1) {
            objectNode.remove(key);
            return;
        }
        final JsonNode currentValueNode = objectNode.get(key);
        if (currentValueNode instanceof ObjectNode nestedObjectNode) {
            removeNestedKey(nestedObjectNode,
                    keyPath.subList(1, keyPath.size()));
            if (nestedObjectNode.isEmpty()) {
                objectNode.remove(key);
            }
        }
    }

    /**
     * Custom Jackson serializer for Component that delegates to NodeSerializer.
     * 
     * @since 25.0
     */
    public static class ComponentSerializer extends ValueSerializer<Component> {
        private final NodeSerializer nodeSerializer = new NodeSerializer();

        @Override
        public void serialize(Component component, JsonGenerator gen,
                SerializationContext serializers) {
            try {
                if (component != null) {
                    // Delegate to NodeSerializer using the component's element
                    nodeSerializer.serialize(component.getElement(), gen,
                            serializers);
                } else {
                    gen.writeNull();
                }
            } catch (Exception e) {
                throw new RuntimeException("Failed to serialize Component", e);
            }
        }
    }

    /**
     * Custom Jackson serializer for Node types (Element, ShadowRoot) that
     * serializes attached nodes as @v-node references for client-side DOM
     * manipulation.
     * 
     * @since 25.0
     */
    @SuppressWarnings("rawtypes")
    public static class NodeSerializer extends ValueSerializer<Node> {
        @Override
        @SuppressWarnings("unchecked")
        public void serialize(Node node, JsonGenerator gen,
                SerializationContext serializers) {
            try {
                if (node != null) {
                    // Serialize attached nodes as @v-node references containing
                    // the StateNode ID
                    // This allows the client to identify and manipulate the
                    // corresponding DOM element
                    if (node.getNode().isAttached() && serializers.getAttribute(
                            JacksonCodec.NODE_REFERENCES) != null) {
                        // Leave the wire format to JacksonCodec, which tells
                        // this value apart from user data by its type
                        gen.writeEmbeddedObject(new JacksonCodec.NodeReference(
                                node.getNode().getId()));
                    } else if (node.getNode().isAttached()) {
                        gen.writeStartObject();
                        gen.writeNumberProperty("@v-node",
                                node.getNode().getId());
                        gen.writeEndObject();
                    } else {
                        // Detached nodes cannot be referenced on the client, so
                        // serialize as null
                        gen.writeNull();
                    }
                } else {
                    gen.writeNull();
                }
            } catch (Exception e) {
                throw new RuntimeException("Failed to serialize Node", e);
            }
        }
    }

    /**
     * Jackson serializer for snippets. In a parameter of a JavaScript call, a
     * snippet is written into the JSON tree as a POJO, which
     * {@link JacksonCodec} sends as a function when the snippet is declared by
     * a {@code @JsDefinition}, wherever it is in a map, a list or a bean, as
     * for a snippet put into a JSON tree. Elsewhere, such as in the JSON text
     * of a value, a function or a declared snippet is written as the JSON the
     * client gets for it.
     */
    static class SnippetSerializer extends ValueSerializer<JsSnippet> {
        @Override
        public void serialize(JsSnippet snippet, JsonGenerator gen,
                SerializationContext serializers) {
            if (serializers
                    .getAttribute(JacksonCodec.NODE_REFERENCES) != null) {
                // Leave the wire format to JacksonCodec, which tells this
                // value apart from user data by its type
                gen.writeEmbeddedObject(snippet);
            } else if (snippet instanceof JsFunction
                    || JsDefinitionProxy.findDeclaredCall(snippet) != null) {
                gen.writeTree(JacksonCodec.encodeWithTypeInfo(snippet));
            } else {
                // A snippet that is not declared has no JSON of its own
                gen.writeStartObject();
                gen.writeEndObject();
            }
        }
    }
}
