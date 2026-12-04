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

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.BaseJsonNode;
import tools.jackson.databind.node.ContainerNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.POJONode;

import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.JacksonUtils;

/**
 * A JSON value that has {@link JsSnippet snippets} in it, such as the
 * configuration of a JavaScript library where some options are functions, split
 * into what the client can receive: the JSON without the snippets, the path of
 * each snippet in it, and the snippets themselves.
 * <p>
 * A snippet is sent to the client as a function only when it is an argument of
 * a call. A snippet inside a {@link JsonNode} argument does not become a
 * function. To send a configuration with functions in one call, put each
 * snippet into the JSON as a {@link POJONode}, split it with
 * {@link #extract(JsonNode)}, and pass the three parts to a method of a
 * {@link JsInvokers} definition that takes the snippets as a variadic
 * parameter. Its expression starts with {@link #PUT_SNIPPETS}, which declares a
 * <code>putSnippets</code> function that puts each snippet back at its path:
 *
 * <pre>
 * &#64;JsDefinition
 * public interface CalendarSnippets extends JsSnippets {
 *
 *     &#64;JsExpression("return $0 + arg.event.title.length;")
 *     &#64;JsFunctionParameterNames("arg")
 *     JsFunction titleLengthClass(String prefix);
 * }
 *
 * &#64;JsDefinition
 * public interface CalendarJs extends JsInvokers {
 *
 *     &#64;JsExpression(JsonWithSnippets.PUT_SNIPPETS + """
 *             putSnippets($0, $1, $2);
 *             this.setOptions($0);
 *             """)
 *     void setOptions(JsonNode options, ArrayNode snippetPaths,
 *             JsSnippet... snippets);
 * }
 *
 * ObjectNode options = JsonNodeFactory.instance.objectNode();
 * options.put("initialView", "dayGridMonth");
 * options.putPOJO("eventClassNames",
 *         JsSnippets.of(CalendarSnippets.class).titleLengthClass("len-"));
 *
 * JsonWithSnippets split = JsonWithSnippets.extract(options);
 * calendar.getElement().executeJs(CalendarJs.class).setOptions(split.getJson(),
 *         split.getSnippetPaths(), split.getSnippets());
 * </pre>
 *
 * The client gets the options with <code>null</code> in place of each snippet,
 * the paths, and each snippet as a function of its own, so the function is
 * created from the bundle and nothing is compiled from a string. A snippet
 * becomes a function because it is an argument of the call. The paths only say
 * where in the JSON those functions are put.
 * <p>
 * Each part of the configuration that can hold a function, such as nested
 * objects or arrays of them, is covered by the same call, so a component needs
 * no separate call per function. The functions reach the client only with that
 * call, though. Calls run on the client in the order they were made, and calls
 * made before the component is attached run before a call made on attach. When
 * the client creates the component from data it gets another way, such as an
 * element property, let it wait for the call that brings the functions, so it
 * is not created without them.
 * <p>
 * A {@link JsonNode} that holds snippets can not be serialized, since a node is
 * written as JSON text and a snippet has no JSON form. A component that keeps
 * such a configuration in a field can keep this value instead, which is
 * serializable, and get the configuration back with {@link #restore()}.
 */
public final class JsonWithSnippets implements Serializable {

    /**
     * JavaScript that declares
     * <code>putSnippets(target, paths, snippets)</code>, which puts each
     * snippet at its path in the target. Start the {@link JsExpression} of a
     * method that gets the parts of a {@link JsonWithSnippets} with it, and
     * call <code>putSnippets</code> with the JSON, the paths and the snippets
     * before the JSON is used.
     */
    public static final String PUT_SNIPPETS = """
            const putSnippets = (target, paths, snippets) => paths.forEach((path, i) => {
              let parent = target;
              for (let j = 0; j < path.length - 1; j++) {
                parent = parent[path[j]];
              }
              parent[path[path.length - 1]] = snippets[i];
            });
            """;

    private final BaseJsonNode json;
    private final ArrayNode snippetPaths;
    private final JsSnippet[] snippets;

    private JsonWithSnippets(BaseJsonNode json, ArrayNode snippetPaths,
            JsSnippet[] snippets) {
        this.json = json;
        this.snippetPaths = snippetPaths;
        this.snippets = snippets;
    }

    /**
     * Splits a JSON value into the JSON without its snippets, the path of each
     * snippet and the snippets.
     * <p>
     * A snippet is a {@link POJONode} whose value is a {@link JsSnippet}, such
     * as a {@link JsFunction} or another snippet that a {@link JsSnippets}
     * interface declares. It can be at any depth inside objects and arrays. The
     * given value is not changed.
     *
     * @param json
     *            the JSON value with snippets in it, not <code>null</code>
     * @return the JSON without the snippets, their paths and the snippets, not
     *         <code>null</code>
     * @throws IllegalArgumentException
     *             if the value itself is a snippet, which has no path in the
     *             JSON; pass such a snippet as an argument of its own
     */
    public static JsonWithSnippets extract(JsonNode json) {
        Objects.requireNonNull(json, "JSON cannot be null");
        if (asSnippet(json) != null) {
            throw new IllegalArgumentException(
                    "The JSON value is itself a snippet. Pass it as an argument of its own.");
        }
        // Every node Jackson creates is a BaseJsonNode, the serializable type
        BaseJsonNode copy = (BaseJsonNode) json.deepCopy();
        ArrayNode paths = JacksonUtils.createArrayNode();
        List<JsSnippet> found = new ArrayList<>();
        if (copy instanceof ContainerNode<?> container) {
            extract(container, new ArrayList<>(), paths, found);
        }
        return new JsonWithSnippets(copy, paths,
                found.toArray(JsSnippet[]::new));
    }

    private static void extract(ContainerNode<?> container, List<Object> path,
            ArrayNode paths, List<JsSnippet> found) {
        if (container instanceof ObjectNode object) {
            for (String name : new ArrayList<>(object.propertyNames())) {
                path.add(name);
                JsonNode replacement = extractValue(object.get(name), path,
                        paths, found);
                if (replacement != null) {
                    object.set(name, replacement);
                }
                path.removeLast();
            }
        } else if (container instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                path.add(i);
                JsonNode replacement = extractValue(array.get(i), path, paths,
                        found);
                if (replacement != null) {
                    array.set(i, replacement);
                }
                path.removeLast();
            }
        }
    }

    /**
     * Records the value when it is a snippet and answers with what replaces it,
     * or descends into it and answers with <code>null</code> to keep it.
     */
    private static @Nullable JsonNode extractValue(JsonNode value,
            List<Object> path, ArrayNode paths, List<JsSnippet> found) {
        JsSnippet snippet = asSnippet(value);
        if (snippet != null) {
            ArrayNode snippetPath = paths.addArray();
            for (Object segment : path) {
                if (segment instanceof Integer index) {
                    snippetPath.add(index);
                } else {
                    snippetPath.add((String) segment);
                }
            }
            found.add(snippet);
            return JacksonUtils.nullNode();
        }
        if (value instanceof ContainerNode<?> container) {
            extract(container, path, paths, found);
        }
        return null;
    }

    private static @Nullable JsSnippet asSnippet(JsonNode value) {
        if (value instanceof POJONode pojo
                && pojo.getPojo() instanceof JsSnippet snippet) {
            return snippet;
        }
        return null;
    }

    /**
     * Gets the JSON value with each snippet back in its place, as the JSON was
     * before it was split with {@link #extract(JsonNode)}.
     * <p>
     * The answer is a new copy each time, so it can be changed and split again.
     * It relies on the paths still leading to the places of the snippets, so
     * changing the objects and arrays along those paths in {@link #getJson()}
     * breaks it.
     *
     * @return a copy of the JSON with the snippets in it, not <code>null</code>
     */
    public JsonNode restore() {
        JsonNode copy = json.deepCopy();
        for (int i = 0; i < snippets.length; i++) {
            JsonNode path = snippetPaths.get(i);
            JsonNode parent = copy;
            for (int j = 0; j < path.size() - 1; j++) {
                JsonNode segment = path.get(j);
                parent = segment.isInt() ? parent.get(segment.intValue())
                        : parent.get(segment.stringValue());
            }
            JsonNode last = path.get(path.size() - 1);
            JsonNode snippet = JacksonUtils.getMapper().getNodeFactory()
                    .pojoNode(snippets[i]);
            if (parent instanceof ArrayNode array) {
                array.set(last.intValue(), snippet);
            } else {
                ((ObjectNode) parent).set(last.stringValue(), snippet);
            }
        }
        return copy;
    }

    /**
     * Gets the JSON value with <code>null</code> in place of each snippet.
     * <p>
     * The node is not copied, since it can be large: changing it changes what
     * this value holds. It is a copy of the JSON that was split, so changing it
     * does not change that JSON. Changing the objects and arrays that lead to a
     * snippet breaks the paths and {@link #restore()}.
     *
     * @return the JSON without the snippets, not <code>null</code>
     */
    public JsonNode getJson() {
        return json;
    }

    /**
     * Gets the path of each snippet in the JSON, in the order of
     * {@link #getSnippets()}. A path is an array of the property names and
     * array indexes that lead from the JSON value to the snippet.
     * <p>
     * The node is not copied, like {@link #getJson()}. Changing it breaks the
     * match between the paths and the snippets.
     *
     * @return the paths, empty when the JSON has no snippets, not
     *         <code>null</code>
     */
    public ArrayNode getSnippetPaths() {
        return snippetPaths;
    }

    /**
     * Gets the snippets that were taken out of the JSON, in the order of
     * {@link #getSnippetPaths()}, to be passed as the variadic argument of a
     * call.
     *
     * @return the snippets, empty when the JSON has none, not <code>null</code>
     */
    public JsSnippet[] getSnippets() {
        return snippets.clone();
    }
}
