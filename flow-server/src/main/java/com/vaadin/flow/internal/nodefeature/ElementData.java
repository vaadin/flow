/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import java.io.Serializable;

import tools.jackson.databind.node.BaseJsonNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.internal.StateNode;

/**
 * Map of basic element information.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class ElementData extends NodeMap {

    /**
     * Creates a new element data map for the given node.
     *
     * @param node
     *            the node that the map belongs to
     *
     */
    public ElementData(StateNode node) {
        super(node);
    }

    /**
     * Sets the tag name of the element.
     *
     * @param tag
     *            the tag name
     */
    public void setTag(String tag) {
        put(NodeProperties.TAG, tag);
    }

    /**
     * Gets the tag name of the element.
     *
     * @return the tag name
     */
    public String getTag() {
        return getOrDefault(NodeProperties.TAG, null);
    }

    /**
     * Sets the namespace of the element.
     *
     * @param namespace
     *            the namespace to set
     */
    public void setNamespace(String namespace) {
        put(NodeProperties.NAMESPACE, namespace);
    }

    /**
     * Gets the namespace of the element.
     *
     * @return namespace
     */
    public String getNamespace() {
        return getOrDefault(NodeProperties.NAMESPACE, null);
    }

    /**
     * Sets the payload data of the element.
     *
     * @param payload
     *            the payload data
     */
    public void setPayload(BaseJsonNode payload) {
        put(NodeProperties.PAYLOAD, payload);
    }

    /**
     * Set the visibility of the element.
     *
     * @param visible
     *            is the element visible or hidden
     */
    public void setVisible(boolean visible) {
        put(NodeProperties.VISIBLE, visible);
    }

    /**
     * Get element visibility.
     *
     * @return Element is visible by default
     */
    public boolean isVisible() {
        return !Boolean.FALSE.equals(get(NodeProperties.VISIBLE));
    }

    /**
     * Gets the payload data of the element.
     *
     * @return the payload data of the element
     */
    public BaseJsonNode getPayload() {
        Serializable value = get(NodeProperties.PAYLOAD);
        return value == null ? null : (BaseJsonNode) value;
    }

    @Override
    public boolean allowsChanges() {
        return isVisible();
    }

    public void setJavaClass(Class<? extends Component> componentClass) {
        put(NodeProperties.JAVA_CLASS, componentClass.getName());
    }

    public String getJavaClass() {
        return getOrDefault(NodeProperties.JAVA_CLASS, (String) null);
    }
}
