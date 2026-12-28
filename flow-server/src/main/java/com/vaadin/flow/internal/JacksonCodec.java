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

import java.io.Serializable;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.SerializableString;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.BaseJsonNode;
import tools.jackson.databind.node.JsonNodeType;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.POJONode;
import tools.jackson.databind.util.RawValue;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.dom.Node;
import com.vaadin.flow.internal.nodefeature.ReturnChannelRegistration;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.internal.JsDefinitionProxy;

/**
 * Utility for encoding objects to and from JSON.
 * <p>
 * Supported types are
 * <ul>
 * <li>{@link String}
 * <li>{@link Boolean} and <code>boolean</code>
 * <li>{@link Integer} and <code>int</code>
 * <li>{@link Double} and <code>double</code> (<code>NaN</code> and infinity not
 * supported)
 * <li>{@link JsonNode} and all its sub types
 * <li>{@link Element} (encoded as a reference to the element)
 * <li>{@link Component} (encoded as a reference to the root element)
 * <li>{@link JsFunction} (encoded as a JS function literal that closes over its
 * captured parameters on the client, or for one declared by a
 * {@link com.vaadin.flow.js.JsSnippets JsSnippets} interface as the identifier
 * of the function in the bundle and the captured parameters, or as the source
 * of that function when the bundle lacks it and the browser may compile a
 * string)
 * <li>an implementation of an interface that extends {@link JsSnippet}, which
 * {@link com.vaadin.flow.js.JsSnippets JsSnippets} hands out (encoded like a
 * declared {@link JsFunction})
 * </ul>
 *
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 24.7
 */
public class JacksonCodec {

    /**
     * The key of the JSON object that a {@link JsFunction} is encoded as.
     * 
     * @since 25.4
     */
    public static final String FUNCTION_KEY = "@v-fn";

    /**
     * Serialization attribute that makes {@link JacksonUtils.NodeSerializer}
     * write an attached node into the JSON tree as a {@link NodeReference}, and
     * {@link JacksonUtils.SnippetSerializer} write a snippet as itself, instead
     * of their wire format, so that {@link #prefixUserKeys(JsonNode, boolean)}
     * can tell it apart from user data.
     */
    static final Object NODE_REFERENCES = new Object();

    /**
     * A reference to an attached node, written into a JSON tree as a POJO so
     * that it cannot be confused with user data.
     *
     * @param nodeId
     *            the id of the referenced state node
     */
    record NodeReference(int nodeId) implements Serializable {
    }

    private JacksonCodec() {
        // Don't create instances
    }

    /**
     * Helper for encoding values that might not have a native representation in
     * JSON. Such types are encoded as an JSON array starting with an id
     * defining the actual type and followed by the actual data. Supported value
     * types are any native JSON type supported by
     * {@link #encodeWithoutTypeInfo(Object)}, and all other types are handled
     * by Jackson serialization with custom serializers for {@link Component}
     * and Node types. Object keys of user data that start with {@code @} are
     * prefixed with another {@code @} so that they cannot be confused with the
     * internal data types. A declared {@link JsSnippet} held in a
     * {@link POJONode} of a JSON tree is encoded as a function, the same as a
     * snippet given as the value itself; any other snippet in a JSON tree is
     * refused.
     * <p>
     * The given value is never modified. When it is a {@link JsonNode}, its
     * objects and arrays are always copied, so the returned JSON never is or
     * contains an object or array of the given value. Value nodes, such as
     * strings and numbers, can not be modified and may be shared.
     *
     * @param value
     *            the value to encode
     * @return the value encoded as JSON, a new JSON tree that does not share
     *         any object or array with the given value
     */
    public static JsonNode encodeWithTypeInfo(Object value) {

        if (value == null) {
            return encodeWithoutTypeInfo(value);
        } else if (value instanceof ReturnChannelRegistration) {
            return encodeReturnChannel((ReturnChannelRegistration) value);
        } else if (value instanceof JsFunction) {
            return encodeJsFunction((JsFunction) value);
        } else if (value instanceof JsSnippet snippet && JsDefinitionProxy
                .findDeclaredCall(snippet) instanceof JsCall declaredCall) {
            return encodeDeclaredSnippet(declaredCall);
        } else if (value instanceof JsonNode json) {
            return prefixUserKeys(json, true);
        } else if (canEncodeWithoutTypeInfo(value.getClass())) {
            // Native JSON types - no wrapping needed
            return encodeWithoutTypeInfo(value);
        } else {
            // All other types (including Components, Nodes, arrays and beans)
            // use standard Jackson
            // serialization with custom serializers for Components and Nodes
            return prefixUserKeys(toTreeWithNodeReferences(value), false);
        }
    }

    private static JsonNode toTreeWithNodeReferences(Object value) {
        return JacksonUtils.getMapper().writer()
                .withAttribute(NODE_REFERENCES, Boolean.TRUE)
                .valueToTree(value);
    }

    /**
     * Prefixes every object key that starts with {@code @} with another
     * {@code @}, so that keys of user data can never be confused with the keys
     * of the internal data types, such as {@code @v-node}, which start with a
     * single {@code @}. The client removes one {@code @} from every key that
     * starts with two of them. The node references written because of
     * {@link #NODE_REFERENCES} are replaced with their wire format, and any
     * other POJO is turned into JSON first, see
     * {@link #prefixPojoKeys(POJONode)}.
     *
     * @param json
     *            the JSON to prefix the keys of
     * @param copy
     *            {@code true} if the JSON belongs to the caller of the codec,
     *            so that every object and array is copied and the given JSON is
     *            not modified; {@code false} if the codec has just built the
     *            JSON itself and nobody else has it, so that it is changed in
     *            place, and only an object that has a key to prefix is replaced
     *            by a new one. Value nodes can not be modified and are shared
     *            either way.
     * @return the JSON with prefixed keys
     */
    private static JsonNode prefixUserKeys(JsonNode json, boolean copy) {
        if (json instanceof POJONode pojo) {
            return prefixPojoKeys(pojo);
        } else if (json instanceof ObjectNode object) {
            if (copy || hasKeyToPrefix(object)) {
                ObjectNode result = JacksonUtils.getMapper().createObjectNode();
                for (Map.Entry<String, JsonNode> property : object
                        .properties()) {
                    String key = property.getKey();
                    result.set(key.startsWith("@") ? "@" + key : key,
                            prefixUserKeys(property.getValue(), copy));
                }
                return result;
            }
            // Copied, as setting the values while iterating over the
            // properties would rely on how ObjectNode stores them
            for (String key : List.copyOf(object.propertyNames())) {
                object.set(key, prefixUserKeys(object.get(key), false));
            }
            return object;
        } else if (json instanceof ArrayNode array) {
            ArrayNode result = copy ? JacksonUtils.getMapper().createArrayNode()
                    : array;
            for (int i = 0; i < array.size(); i++) {
                JsonNode item = prefixUserKeys(array.get(i), copy);
                if (copy) {
                    result.add(item);
                } else {
                    result.set(i, item);
                }
            }
            return result;
        }
        return json;
    }

    private static boolean hasKeyToPrefix(ObjectNode object) {
        for (String key : object.propertyNames()) {
            if (key.startsWith("@")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Turns a POJO held in a JSON tree into JSON with prefixed keys. A POJO is
     * written to the wire as it is, so its keys would otherwise not be
     * prefixed. Such a POJO comes from {@link ObjectNode#putPOJO}, from a raw
     * value ({@link ObjectNode#putRawValue} or a property annotated with
     * {@code @JsonRawValue}), or is a node reference written because of
     * {@link #NODE_REFERENCES}.
     * <p>
     * A snippet declared by a {@code JsDefinition} is written as a function
     * marker, so that a configuration built as a JSON tree can carry functions
     * at nested paths. This is safe because only server code can put a POJO
     * into a JSON tree, and parsing JSON text never creates one. Only declared
     * snippets qualify: they name a function of the bundle, so a function body
     * never reaches the client this way.
     *
     * @param node
     *            the POJO node
     * @return the JSON to send instead of the POJO
     * @throws IllegalArgumentException
     *             if a raw value is not valid JSON, the POJO is a snippet that
     *             is not declared by a {@code JsDefinition}, or the POJO can
     *             not be turned into JSON
     */
    private static JsonNode prefixPojoKeys(POJONode node) {
        Object pojo = node.getPojo();
        ObjectMapper mapper = JacksonUtils.getMapper();
        if (pojo == null) {
            return NullNode.getInstance();
        } else if (pojo instanceof NodeReference reference) {
            ObjectNode obj = mapper.createObjectNode();
            obj.put("@v-node", reference.nodeId());
            return obj;
        } else if (pojo instanceof JsSnippet snippet) {
            JsCall declaredCall = JsDefinitionProxy.findDeclaredCall(snippet);
            if (declaredCall == null) {
                throw new IllegalArgumentException(
                        "Only a snippet declared by a JsDefinition can be put "
                                + "into a JSON parameter, got "
                                + pojo.getClass().getName());
            }
            return encodeDeclaredSnippet(declaredCall);
        } else if (pojo instanceof RawValue raw) {
            JsonNode parsed;
            try {
                parsed = mapper.readTree(rawJson(raw, mapper));
            } catch (JacksonException e) {
                throw new IllegalArgumentException(
                        "A raw value is not valid JSON", e);
            }
            return prefixUserKeys(parsed, false);
        }
        JsonNode tree = toTreeWithNodeReferences(pojo);
        if (tree instanceof POJONode again && again.getPojo() == pojo) {
            throw new IllegalArgumentException(
                    "Can not encode " + pojo.getClass().getName());
        }
        return prefixUserKeys(tree, false);
    }

    /**
     * Gets the JSON text of a raw value. A raw value from
     * {@link ObjectNode#putRawValue} or {@code @JsonRawValue} holds the text
     * itself, so it is used as it is instead of being written out once more.
     */
    private static String rawJson(RawValue raw, ObjectMapper mapper) {
        return switch (raw.rawValue()) {
        case String text -> text;
        case SerializableString text -> text.getValue();
        // A JacksonSerializable, which only has its JSON once written
        default -> mapper.writeValueAsString(raw);
        };
    }

    private static JsonNode encodeReturnChannel(
            ReturnChannelRegistration value) {
        ObjectMapper mapper = JacksonUtils.getMapper();
        ObjectNode obj = mapper.createObjectNode();
        ArrayNode channelArray = mapper.createArrayNode();
        channelArray.add(value.getStateNodeId());
        channelArray.add(value.getChannelId());
        obj.set("@v-return", channelArray);
        return obj;
    }

    private static JsonNode encodeJsFunction(JsFunction value) {
        JsCall declaredCall = value.getDeclaredCall();
        if (declaredCall != null) {
            return encodeDeclaredSnippet(declaredCall);
        }
        String bundledFunctionId = value.getFunctionId();
        if (bundledFunctionId != null) {
            return encodeFunctionReference("id", bundledFunctionId,
                    value.getCaptures());
        }
        ObjectMapper mapper = JacksonUtils.getMapper();
        ObjectNode obj = mapper.createObjectNode();
        ObjectNode payload = mapper.createObjectNode();
        payload.put("body", value.getBody());
        ArrayNode captures = mapper.createArrayNode();
        for (Object capture : value.getCaptures()) {
            captures.add(encodeWithTypeInfo(capture));
        }
        payload.set("captures", captures);
        ArrayNode args = mapper.createArrayNode();
        for (String name : value.getArgumentNames()) {
            args.add(name);
        }
        payload.set("args", args);
        obj.set(FUNCTION_KEY, payload);
        return obj;
    }

    /**
     * Encodes a snippet that a {@link com.vaadin.flow.js.JsSnippets JsSnippets}
     * interface declares, a {@link JsFunction} or one of a type that a
     * component or an application declares. The bundle has the JavaScript and
     * the parameter names, so all the client needs is which function to call
     * with the captures. When the bundle lacks the function and the browser may
     * compile a string, the function is sent as its source instead, see
     * {@link JsDefinitionProxy#isSentAsExpression(JsCall)}.
     */
    private static JsonNode encodeDeclaredSnippet(JsCall declaredCall) {
        if (JsDefinitionProxy.isSentAsExpression(declaredCall)) {
            return encodeFunctionReference("src",
                    JsDefinitionProxy.renderSnippetSource(declaredCall),
                    declaredCall.flattenArguments());
        }
        return encodeFunctionReference("id", declaredCall.getFunctionId(),
                declaredCall.flattenArguments());
    }

    /**
     * Encodes a function that the client calls with the given captures, either
     * a function of the bundle, referenced by its identifier under the key
     * <code>id</code>, or the source of a function under the key
     * <code>src</code>.
     */
    private static JsonNode encodeFunctionReference(String key, String value,
            List<?> capturedValues) {
        ObjectMapper mapper = JacksonUtils.getMapper();
        ObjectNode payload = mapper.createObjectNode();
        payload.put(key, value);
        ArrayNode captures = mapper.createArrayNode();
        for (Object capture : capturedValues) {
            captures.add(encodeWithTypeInfo(capture));
        }
        payload.set("captures", captures);
        ObjectNode obj = mapper.createObjectNode();
        obj.set(FUNCTION_KEY, payload);
        return obj;
    }

    /**
     * Helper for checking whether the type is supported by
     * {@link #encodeWithoutTypeInfo(Object)}. Supported value types are
     * {@link String}, {@link Integer}, {@link Double}, {@link Boolean},
     * {@link JsonNode}.
     *
     * @param type
     *            the type to check
     * @return whether the type can be encoded
     */
    public static boolean canEncodeWithoutTypeInfo(Class<?> type) {
        assert type != null;
        return String.class.equals(type) || Integer.class.equals(type)
                || Double.class.equals(type) || Boolean.class.equals(type)
                || JsonNode.class.isAssignableFrom(type);
    }

    /**
     * Encodes a "primitive" value or a constant pool reference to JSON. This
     * methods supports {@link ConstantPoolKey} and
     * {@link ParameterizedConstantPoolKey} in addition to the types supported
     * by {@link #encodeWithoutTypeInfo(Object)}.
     *
     * @param value
     *            the value to encode
     * @param constantPool
     *            the constant pool to use for encoding constant pool references
     * @return the value encoded as JSON
     */
    public static JsonNode encodeWithConstantPool(Object value,
            ConstantPool constantPool) {
        if (value instanceof ConstantPoolKey) {
            ConstantPoolKey reference = (ConstantPoolKey) value;
            return JacksonUtils.getMapper()
                    .valueToTree(constantPool.getConstantId(reference));
        } else if (value instanceof ParameterizedConstantPoolKey reference) {
            return reference.encode(constantPool);
        } else {
            return encodeWithoutTypeInfo(value);
        }
    }

    /**
     * Helper for encoding any "primitive" value that is directly supported in
     * JSON. Supported values types are {@link String}, {@link Number},
     * {@link Boolean}, {@link JsonNode}. <code>null</code> is also supported.
     *
     * @param value
     *            the value to encode
     * @return the value encoded as JSON
     */
    public static JsonNode encodeWithoutTypeInfo(Object value) {
        if (value == null) {
            return JacksonUtils.getMapper().nullNode();
        }

        assert canEncodeWithoutTypeInfo(value.getClass())
                : "this:_" + value.getClass();

        Class<?> type = value.getClass();
        if (String.class.equals(value.getClass())) {
            return JacksonUtils.getMapper().valueToTree(value);
        } else if (Integer.class.equals(type)) {
            return JacksonUtils.getMapper()
                    .valueToTree(((Number) value).intValue());
        } else if (Double.class.equals(type)) {
            return JacksonUtils.getMapper()
                    .valueToTree(((Number) value).doubleValue());
        } else if (Boolean.class.equals(type)) {
            return JacksonUtils.getMapper()
                    .valueToTree(((Boolean) value).booleanValue());
        } else if (JsonNode.class.isAssignableFrom(type)) {
            return (JsonNode) value;
        }
        throw new IllegalArgumentException(
                "Can't encode " + value.getClass() + " to json");
    }

    /**
     * Helper for decoding any "primitive" value that is directly supported in
     * JSON. Supported values types are {@link String}, {@link Number},
     * {@link Boolean}, {@link JsonNode}. {@link NullNode} is also supported.
     *
     * @param json
     *            the JSON value to decode
     * @return the decoded value
     * @since 25.0
     */
    public static Serializable decodeWithoutTypeInfo(BaseJsonNode json) {
        assert json != null;
        switch (json.getNodeType()) {
        case BOOLEAN:
            return decodeAs(json, Boolean.class);
        case STRING:
            return decodeAs(json, String.class);
        case NUMBER:
            return decodeAs(json, Double.class);
        case NULL:
            return null;
        default:
            return json;
        }

    }

    /**
     * Decodes a JSON value as an instance of the given class, for example
     * {@link String}, {@link Integer}, a primitive type such as {@code int}, a
     * bean class or a {@link JsonNode} type.
     * <p>
     * A JSON null is decoded as {@code null}, except for a primitive type,
     * which gets the primitive's default value. For a JSON node type, such as
     * {@link JsonNode} or {@link tools.jackson.databind.node.ObjectNode}, the
     * value is returned as is if it is of that node type.
     *
     * @param <T>
     *            the type to decode as
     * @param json
     *            the JSON value to decode, not {@code null}
     * @param type
     *            the class to decode as, not {@code null}
     * @return the value decoded as the given type
     * @throws IllegalArgumentException
     *             if deserialization failed, or if the type is a JSON node type
     *             that the value is not, such as an object node for an array
     * @throws NullPointerException
     *             if the JSON value or the type is {@code null}
     */
    public static <T> T decodeAs(JsonNode json, Class<T> type) {
        Objects.requireNonNull(type, "Type cannot be null");
        return decodeAs(json,
                JacksonUtils.getMapper().getTypeFactory().constructType(type));
    }

    /**
     * Decodes a JSON value as an instance of the given type. The type can be a
     * generic type, for example {@code List<MyBean>}.
     * <p>
     * A JSON null is decoded as {@code null}, except for a primitive type,
     * which gets the primitive's default value. For a JSON node type, such as
     * {@link JsonNode} or {@link tools.jackson.databind.node.ObjectNode}, the
     * value is returned as is if it is of that node type.
     *
     * @param <T>
     *            the type to decode as
     * @param json
     *            the JSON value to decode, not {@code null}
     * @param type
     *            the type to decode as, not {@code null}
     * @return the value decoded as the given type
     * @throws IllegalArgumentException
     *             if deserialization failed, or if the type is a JSON node type
     *             that the value is not, such as an object node for an array
     * @throws NullPointerException
     *             if the JSON value or the type is {@code null}
     * @since 25.4
     */
    @SuppressWarnings("unchecked")
    public static <T> T decodeAs(JsonNode json, JavaType type) {
        Objects.requireNonNull(json, "JSON cannot be null");
        Objects.requireNonNull(type, "Type cannot be null");
        if (json.getNodeType() == JsonNodeType.NULL && !type.isPrimitive()) {
            return null;
        }
        if (type.isTypeOrSubTypeOf(JsonNode.class)) {
            if (!type.getRawClass().isInstance(json)) {
                throw new IllegalArgumentException("Cannot decode JSON of type "
                        + json.getNodeType() + " as " + type.toCanonical());
            }
            return (T) json;
        }
        try {
            return JacksonUtils.getMapper().treeToValue(json, type);
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Cannot deserialize JSON to type " + type.toCanonical()
                            + ": " + e.getMessage(),
                    e);
        }
    }

    /**
     * Decodes a JSON value as an instance of the type described by the given
     * type reference. The type can be a generic type, for example
     * {@code List<MyBean>}:
     *
     * <pre>
     * List&lt;MyBean&gt; result = JacksonCodec.decodeAs(json,
     *         new TypeReference&lt;List&lt;MyBean&gt;&gt;() {
     *         });
     * </pre>
     * <p>
     * A JSON null is decoded as {@code null}, except for a primitive type,
     * which gets the primitive's default value. For a JSON node type, such as
     * {@link JsonNode} or {@link tools.jackson.databind.node.ObjectNode}, the
     * value is returned as is if it is of that node type.
     *
     * @param <T>
     *            the type to decode as
     * @param json
     *            the JSON value to decode, not {@code null}
     * @param typeReference
     *            the type reference describing the type to decode as, not
     *            {@code null}
     * @return the value decoded as the given type
     * @throws IllegalArgumentException
     *             if deserialization failed, or if the type is a JSON node type
     *             that the value is not, such as an object node for an array
     * @throws NullPointerException
     *             if the JSON value or the type reference is {@code null}
     * @since 25.0
     */
    public static <T> T decodeAs(JsonNode json,
            TypeReference<T> typeReference) {
        Objects.requireNonNull(typeReference, "Type reference cannot be null");
        return decodeAs(json, JacksonUtils.getMapper().getTypeFactory()
                .constructType(typeReference));
    }

    /*
     * Java serialization writes a JSON tree as JSON text, which turns a Java
     * object that server code put into it with putPOJO, such as a declared
     * snippet, into plain data. The arguments of a JavaScript call can be kept
     * in the session, by a call that waits for its element, an initializer that
     * runs again on each attach, or a snippet held by either, so they are
     * written with these methods: a JSON argument with such an object becomes
     * nested maps and lists, which keep the object, and is turned back into a
     * tree when read. The same goes for such a JSON tree inside an array, a map
     * or a collection of an argument. One inside a bean is written as JSON
     * text, as Java serialization does.
     */

    /**
     * A JSON argument as nested maps, lists, value nodes and
     * {@link SerializedPojo} values.
     */
    private record SerializedTree(Object value) implements Serializable {
    }

    private record SerializedPojo(Serializable value) implements Serializable {
    }

    private record SerializedArray(Class<?> componentType,
            List<@Nullable Object> items) implements Serializable {
    }

    private record SerializedMap(
            LinkedHashMap<@Nullable Object, @Nullable Object> entries)
            implements
                Serializable {
    }

    private record SerializedCollection(boolean set,
            List<@Nullable Object> items) implements Serializable {
    }

    /**
     * Converts the arguments of a JavaScript call to values that Java
     * serialization writes without losing the Java objects in a JSON argument,
     * also inside the array of a variadic call. Use
     * {@link #fromSerializableArguments(List)} to convert them back.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param arguments
     *            the arguments of the call, not <code>null</code>
     * @return a serializable copy of the arguments
     * @since 25.5
     */
    public static List<@Nullable Object> toSerializableArguments(
            List<? extends @Nullable Object> arguments) {
        ArrayList<@Nullable Object> serialized = new ArrayList<>(
                arguments.size());
        for (Object argument : arguments) {
            serialized.add(toSerializableArgument(argument));
        }
        return serialized;
    }

    /**
     * Converts arguments written with {@link #toSerializableArguments(List)}
     * back to the arguments of the call.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param arguments
     *            the arguments as read, not <code>null</code>
     * @return the arguments of the call
     * @since 25.5
     */
    public static List<@Nullable Object> fromSerializableArguments(
            List<? extends @Nullable Object> arguments) {
        ArrayList<@Nullable Object> deserialized = new ArrayList<>(
                arguments.size());
        for (Object argument : arguments) {
            deserialized.add(fromSerializableArgument(argument));
        }
        return deserialized;
    }

    private static @Nullable Object toSerializableArgument(
            @Nullable Object argument) {
        if (!needsConversion(argument)) {
            // Kept as it is, so that Java serialization keeps it the same
            // object as where else it is referenced, such as an array that the
            // caller changes later
            return argument;
        } else if (argument instanceof Object[] array) {
            return new SerializedArray(array.getClass().getComponentType(),
                    toSerializableArguments(Arrays.asList(array)));
        } else if (argument instanceof Map<?, ?> map) {
            LinkedHashMap<@Nullable Object, @Nullable Object> entries = new LinkedHashMap<>();
            map.forEach((key, value) -> entries.put(key,
                    toSerializableArgument(value)));
            return new SerializedMap(entries);
        } else if (argument instanceof Collection<?> collection) {
            return new SerializedCollection(argument instanceof Set<?>,
                    toSerializableArguments(new ArrayList<>(collection)));
        }
        return new SerializedTree(toPlain((JsonNode) argument));
    }

    private static @Nullable Object fromSerializableArgument(
            @Nullable Object argument) {
        if (argument instanceof SerializedTree(Object value)) {
            return toTree(value);
        } else if (argument instanceof SerializedArray(var componentType, var arrayItems)) {
            Object[] items = (Object[]) Array.newInstance(componentType,
                    arrayItems.size());
            for (int i = 0; i < items.length; i++) {
                items[i] = fromSerializableArgument(arrayItems.get(i));
            }
            return items;
        } else if (argument instanceof SerializedMap(var entries)) {
            LinkedHashMap<@Nullable Object, @Nullable Object> map = new LinkedHashMap<>();
            entries.forEach((key, value) -> map.put(key,
                    fromSerializableArgument(value)));
            return map;
        } else if (argument instanceof SerializedCollection(var set, var items)) {
            List<@Nullable Object> values = fromSerializableArguments(items);
            return set ? new LinkedHashSet<>(values) : values;
        }
        return argument;
    }

    private static boolean needsConversion(@Nullable Object argument) {
        if (argument instanceof JsonNode json) {
            return hasKeptPojo(json);
        } else if (argument instanceof Object[] array) {
            return Arrays.stream(array).anyMatch(JacksonCodec::needsConversion);
        } else if (argument instanceof Map<?, ?> map) {
            return map.values().stream()
                    .anyMatch(JacksonCodec::needsConversion);
        } else if (argument instanceof Collection<?> collection) {
            return collection.stream().anyMatch(JacksonCodec::needsConversion);
        }
        return false;
    }

    private static boolean hasKeptPojo(JsonNode node) {
        return node instanceof POJONode pojo ? isKept(pojo.getPojo())
                : node.valueStream().anyMatch(JacksonCodec::hasKeptPojo);
    }

    /**
     * Checks whether a POJO in a JSON argument is kept as the Java object when
     * written: a snippet, which is sent as a function, and an element or
     * component, which is sent as a reference to its DOM node. Any other POJO
     * is written as JSON text, as Java serialization does for a JSON tree,
     * since it may hold values that Java serialization can not write.
     */
    private static boolean isKept(@Nullable Object pojo) {
        return (pojo instanceof JsSnippet || pojo instanceof Node<?>
                || pojo instanceof Component) && pojo instanceof Serializable;
    }

    private static Object toPlain(JsonNode node) {
        if (node instanceof ObjectNode object) {
            Map<String, Object> properties = new LinkedHashMap<>();
            object.properties().forEach(property -> properties
                    .put(property.getKey(), toPlain(property.getValue())));
            return properties;
        } else if (node instanceof ArrayNode array) {
            return array.valueStream().map(JacksonCodec::toPlain)
                    .collect(Collectors.toCollection(ArrayList::new));
        } else if (node instanceof POJONode pojo && isKept(pojo.getPojo())) {
            return new SerializedPojo((Serializable) pojo.getPojo());
        }
        // Any other value, including any other POJO, which Java serialization
        // writes as before
        return node;
    }

    private static JsonNode toTree(Object plain) {
        if (plain instanceof Map<?, ?> properties) {
            ObjectNode object = JacksonUtils.createObjectNode();
            properties.forEach(
                    (key, value) -> object.set((String) key, toTree(value)));
            return object;
        } else if (plain instanceof List<?> items) {
            ArrayNode array = JacksonUtils.createArrayNode();
            items.forEach(item -> array.add(toTree(item)));
            return array;
        } else if (plain instanceof SerializedPojo(Serializable value)) {
            return JacksonUtils.getMapper().getNodeFactory().pojoNode(value);
        }
        return (JsonNode) plain;
    }

}
