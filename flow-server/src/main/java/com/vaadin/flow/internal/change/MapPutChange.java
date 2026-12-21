/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.change;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.BooleanNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.NumericNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;
import tools.jackson.databind.node.ValueNode;

import com.vaadin.flow.internal.ConstantPool;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.nodefeature.NodeFeature;
import com.vaadin.flow.shared.JsonConstants;

/**
 * Change describing a changed value in a map feature.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class MapPutChange extends NodeFeatureChange {

    private final String key;
    private final Object value;

    /**
     * Creates a new put change.
     *
     * @param map
     *            the changed map
     * @param key
     *            the key of the changed value
     * @param value
     *            the new value
     */
    public MapPutChange(NodeFeature map, String key, Object value) {
        super(map);

        assert key != null;

        this.key = key;
        this.value = value;
    }

    /**
     * Gets the key of the change.
     *
     * @return the key of the change
     */
    public String getKey() {
        return key;
    }

    /**
     * Gets the new value.
     *
     * @return the new value
     */
    public Object getValue() {
        return value;
    }

    @Override
    protected void populateJson(ObjectNode json, ConstantPool constantPool) {
        // Set the type and key before calling super to make the keys appear in
        // a more logical order
        json.put(JsonConstants.CHANGE_TYPE, JsonConstants.CHANGE_TYPE_PUT);
        json.put(JsonConstants.CHANGE_MAP_KEY, key);

        super.populateJson(json, constantPool);

        if (value instanceof StateNode node) {
            json.set(JsonConstants.CHANGE_PUT_NODE_VALUE,
                    JacksonUtils.createNode(node.getId()));
        } else if (value instanceof ObjectNode node) {
            json.set(JsonConstants.CHANGE_PUT_VALUE,
                    JacksonCodec.encodeWithConstantPool(node, constantPool));
        } else if (value instanceof NullNode) {
            json.set(JsonConstants.CHANGE_PUT_VALUE, (NullNode) value);
        } else if (value instanceof NumericNode node) {
            json.set(JsonConstants.CHANGE_PUT_VALUE,
                    JacksonCodec.encodeWithConstantPool(node, constantPool));
        } else if (value instanceof BooleanNode node) {
            json.set(JsonConstants.CHANGE_PUT_VALUE,
                    JacksonCodec.encodeWithConstantPool(node, constantPool));
        } else if (value instanceof StringNode node) {
            json.set(JsonConstants.CHANGE_PUT_VALUE,
                    JacksonCodec.encodeWithConstantPool(node, constantPool));
        } else if (value instanceof ValueNode node) {
            json.set(JsonConstants.CHANGE_PUT_VALUE,
                    JacksonCodec.encodeWithConstantPool(node, constantPool));
        } else if (value instanceof ArrayNode node) {
            json.set(JsonConstants.CHANGE_PUT_VALUE, (ArrayNode) JacksonCodec
                    .encodeWithConstantPool(node, constantPool));
        } else {
            json.set(JsonConstants.CHANGE_PUT_VALUE,
                    JacksonCodec.encodeWithConstantPool(value, constantPool));
        }
    }
}
