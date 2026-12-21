/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.client.flow;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collector;

import elemental.json.Json;
import elemental.json.JsonArray;
import elemental.json.JsonValue;

/**
 * Test utilities for JSON operations, replacing the removed JsonUtils from
 * flow-server.
 */
public class TestJsonUtils {

    /**
     * Creates an array with the provided values.
     *
     * @param values
     *            the values to add to the array
     * @return a new JSON array
     */
    public static JsonArray createArray(JsonValue... values) {
        JsonArray array = Json.createArray();
        for (JsonValue value : values) {
            array.set(array.length(), value);
        }
        return array;
    }

    /**
     * Collector for JSON values to a JSON array.
     *
     * @return a collector that collects JSON values into a JSON array
     */
    public static Collector<JsonValue, JsonArray, JsonArray> asArray() {
        return new Collector<JsonValue, JsonArray, JsonArray>() {
            @Override
            public Supplier<JsonArray> supplier() {
                return Json::createArray;
            }

            @Override
            public BiConsumer<JsonArray, JsonValue> accumulator() {
                return (array, value) -> array.set(array.length(), value);
            }

            @Override
            public BinaryOperator<JsonArray> combiner() {
                return (left, right) -> {
                    for (int i = 0; i < right.length(); i++) {
                        JsonValue value = right.get(i);
                        left.set(left.length(), value);
                    }
                    return left;
                };
            }

            @Override
            public Function<JsonArray, JsonArray> finisher() {
                return Function.identity();
            }

            @Override
            public Set<Characteristics> characteristics() {
                return EnumSet.of(Characteristics.IDENTITY_FINISH);
            }
        };
    }
}
