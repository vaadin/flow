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
package com.vaadin.flow.dom;

import java.io.Serializable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.jsoup.nodes.DataNode;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.TextNode;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.BaseJsonNode;
import tools.jackson.databind.node.BooleanNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.ScrollIntoViewOption;
import com.vaadin.flow.component.ScrollOptions;
import com.vaadin.flow.component.Size;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import com.vaadin.flow.component.internal.UIInternals.JavaScriptInvocation;
import com.vaadin.flow.component.page.JavaScriptResult;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.component.trigger.internal.SetSignalAction;
import com.vaadin.flow.component.trigger.internal.SizeTrigger;
import com.vaadin.flow.dom.impl.BasicElementStateProvider;
import com.vaadin.flow.dom.impl.BasicTextElementStateProvider;
import com.vaadin.flow.dom.impl.CustomAttribute;
import com.vaadin.flow.dom.impl.ElementJsInitializerRegistration;
import com.vaadin.flow.dom.impl.ThemeListImpl;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.function.SerializableFunction;
import com.vaadin.flow.internal.ContentSecurityPolicyViolationReporter;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.JavaScriptSemantics;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.SuppressForbidden;
import com.vaadin.flow.internal.nodefeature.ElementAttributeMap;
import com.vaadin.flow.internal.nodefeature.SignalBindingFeature;
import com.vaadin.flow.internal.nodefeature.VirtualChildrenList;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsConnectorModule;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.OptionalElement;
import com.vaadin.flow.js.internal.JsConnectors;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.js.internal.JsFunctions;
import com.vaadin.flow.server.AbstractStreamResource;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.ContentSecurityPolicyViolationException;
import com.vaadin.flow.server.StreamResource;
import com.vaadin.flow.server.StreamResourceRegistry;
import com.vaadin.flow.server.streams.ElementRequestHandler;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.BindingActiveException;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;

/**
 * Represents an element in the DOM.
 * <p>
 * Contains methods for updating and querying various parts of the element, such
 * as attributes.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
@NullMarked
public class Element extends Node<Element> {
    private static final String EVENT_TYPE_MUST_NOT_BE_NULL = "Event type must not be null";

    static final String ATTRIBUTE_NAME_CANNOT_BE_NULL = "The attribute name cannot be null";

    private static final String USE_SET_PROPERTY_WITH_JSON_NULL = "setProperty(name, Json.createNull()) must be used to set a property to null";
    private static final String USE_SET_PROPERTY_WITH_JACKSON_NULL = "setProperty(name, JacksonUtils.nullNode()) must be used to set a property to null";

    // Can't set $name as a property, use $replacement instead.
    private static final Map<String, String> illegalPropertyReplacements = new HashMap<>();

    static {
        illegalPropertyReplacements.put("textContent",
                "setTextContent(String)");
        illegalPropertyReplacements.put("classList", "getClassList()");
        illegalPropertyReplacements.put("className", "getClassList()");
        illegalPropertyReplacements.put("outerHTML",
                "getParent().setProperty('innerHTML',value)");
    }

    /**
     * No-op DOM listener implementation used by e.g.
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}.
     */
    private static final DomEventListener NO_OP_DOM_LISTENER = event -> {
        // No op
    };

    /**
     * Private constructor for initializing with an existing node and state
     * provider.
     *
     * @param node
     *            the state node, not null
     * @param stateProvider
     *            the state provider, not null
     */
    protected Element(StateNode node, ElementStateProvider stateProvider) {
        super(node, stateProvider);
    }

    /**
     * Creates an element using the given tag name.
     *
     * @param tag
     *            the tag name of the element. Must be a non-empty string and
     *            can contain letters, numbers and dashes ({@literal -})
     */
    public Element(String tag) {
        super(createStateNode(tag), BasicElementStateProvider.get());

        assert getNode() != null;
        assert getStateProvider() != null;
    }

    /**
     * Gets the element mapped to the given state node.
     *
     * @param node
     *            the state node, not <code>null</code>
     * @return the element for the node, not <code>null</code>
     */
    public static Element get(StateNode node) {
        assert node != null;

        return ElementUtil.from(node)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Node is not valid as an element"));
    }

    /**
     * Gets the element mapped to the given state node and element state
     * provider.
     *
     * @param node
     *            the state node
     * @param stateProvider
     *            the element state provider
     * @return an element for the node and state provider, not <code>null</code>
     */
    // Static builder instead of regular constructor to keep it slightly out of
    // view
    public static Element get(StateNode node,
            ElementStateProvider stateProvider) {
        return new Element(node, stateProvider);
    }

    /**
     * Gets the number of child elements.
     * <p>
     * If the property "innerHTML" has been set explicitly then its value (the
     * new element structure) won't be populated on the server side and this
     * method will return <code>0</code>.
     *
     * @see #setProperty(String, String)
     * @return the number of child elements
     */
    @Override
    public int getChildCount() {
        return super.getChildCount();
    }

    /**
     * Returns the child element at the given position.
     * <p>
     * If property "innerHTML" has been set explicitly then its value (the new
     * element structure) won't be populated on the server side and this method
     * will not work.
     *
     * @see #setProperty(String, String)
     * @param index
     *            the index of the child element to return
     * @return the child element
     */
    @Override
    public Element getChild(int index) {
        return super.getChild(index);
    }

    /**
     * Gets all the children of this element.
     * <p>
     * If property "innerHTML" has been set explicitly then its value (the new
     * element structure) won't be populated on the server side and this method
     * returns an empty stream.
     *
     * @see #setProperty(String, String)
     *
     * @return a stream of children
     */
    @Override
    public Stream<Element> getChildren() {
        return super.getChildren();
    }

    /**
     * Creates a text node with the given text.
     *
     * @param text
     *            the text in the node, <code>null</code> is interpreted as an
     *            empty string
     * @return an element representing the text node, never <code>null</code>
     */
    public static Element createText(@Nullable String text) {
        if (text == null) {
            text = "";
        }

        return new Element(BasicTextElementStateProvider.createStateNode(text),
                BasicTextElementStateProvider.get());
    }

    /**
     * Creates a state node for an element using the given tag.
     *
     * @param tag
     *            the tag name of the element.
     */
    private static StateNode createStateNode(String tag) {
        if (!ElementUtil.isValidTagName(tag)) {
            throw new IllegalArgumentException(
                    "Tag " + tag + " is not a valid tag name");
        }
        return BasicElementStateProvider.createStateNode(tag);
    }

    /**
     * Gets the tag name for the element.
     *
     * @return the tag name
     */
    public String getTag() {
        return getStateProvider().getTag(getNode());
    }

    /**
     * Binds a {@link Signal}'s value to a given attribute. The attribute is set
     * immediately with the current signal value when the binding is created,
     * and is kept synchronized with any subsequent signal value changes while
     * the element is in attached state. When the element is in detached state,
     * signal value changes have no effect.
     * <p>
     * Same rules applies for the attribute name and value from the bound Signal
     * as in {@link #setAttribute(String, String)}.
     * <p>
     * While a Signal is bound to an attribute, any attempt to set or remove
     * attribute value manually throws
     * {@link com.vaadin.flow.signals.BindingActiveException}. Same happens when
     * trying to bind a new Signal while one is already bound.
     * <p>
     * Binding style or class attribute to a Signal is not supported.
     * <p>
     * Example of usage:
     *
     * <pre>
     * ValueSignal&lt;String&gt; signal = new ValueSignal&lt;&gt;("");
     * Element element = new Element("span");
     * getElement().appendChild(element);
     * element.bindAttribute("mol", signal);
     * signal.set("42"); // The element now has attribute mol="42"
     * </pre>
     *
     * @param attribute
     *            the name of the attribute
     * @param signal
     *            the signal to bind, not <code>null</code>
     * @return the binding, which can be used to react to updates
     * @throws com.vaadin.flow.signals.BindingActiveException
     *             thrown when there is already an existing binding
     * @see #setAttribute(String, String)
     * @since 25.0
     */
    // The signal value may be null. Signal<? extends @Nullable String> would
    // say so, but it would break overrides of this method and change the
    // returned binding type, so the method is left unmarked instead
    @NullUnmarked
    public SignalBinding<String> bindAttribute(String attribute,
            Signal<String> signal) {
        String validAttribute = validateAttribute(attribute);

        Optional<CustomAttribute> customAttribute = CustomAttribute
                .get(validAttribute);
        if (customAttribute.isPresent()) {
            throw new UnsupportedOperationException(
                    "Binding style or class attribute to a Signal is not supported.");
        } else {
            return getStateProvider().bindAttributeSignal(this, validAttribute,
                    signal);
        }
    }

    /**
     * Binds a {@link Signal}'s value to the presence of a given attribute. A
     * {@code true} signal value sets the attribute to <code>""</code>, which is
     * rendered as {@literal <div name>}, and a {@code false} value removes the
     * attribute. This is the signal counterpart of
     * {@link #setAttribute(String, boolean)}, meant for the boolean attributes
     * that web components and CSS attribute selectors interpret by presence
     * alone. A {@code null} signal value is treated the same as {@code false}.
     * <p>
     * The attribute is updated immediately with the current signal value when
     * the binding is created, and is kept synchronized with any subsequent
     * signal value changes while the element is in attached state. When the
     * element is in detached state, signal value changes have no effect.
     * <p>
     * Same rules apply for the attribute name as in
     * {@link #setAttribute(String, String)}.
     * <p>
     * While a Signal is bound to an attribute, any attempt to set or remove the
     * attribute value manually throws
     * {@link com.vaadin.flow.signals.BindingActiveException}. Same happens when
     * trying to bind a new Signal while one is already bound.
     * <p>
     * Binding style or class attribute to a Signal is not supported. Use
     * {@link ClassList#bind(String, Signal)} and
     * {@link ThemeList#bind(String, Signal)} to bind the presence of an
     * individual class or theme name.
     * <p>
     * Example of usage:
     *
     * <pre>
     * ValueSignal&lt;Boolean&gt; signal = new ValueSignal&lt;&gt;(false);
     * Element element = new Element("span");
     * getElement().appendChild(element);
     * element.bindAttributeBoolean("noborder", signal);
     * signal.set(true); // The element now has attribute noborder
     * </pre>
     *
     * @param attribute
     *            the name of the attribute
     * @param signal
     *            the signal to bind, not <code>null</code>
     * @return a {@link SignalBinding} that can be used to register change
     *         callbacks
     * @throws com.vaadin.flow.signals.BindingActiveException
     *             thrown when there is already an existing binding
     * @see #setAttribute(String, boolean)
     * @see #bindAttribute(String, Signal)
     * @since 25.4
     */
    // The signal value may be null, as in bindVisible and bindEnabled. Left
    // unmarked like them, so all Element signal bindings read the same way
    @NullUnmarked
    public SignalBinding<Boolean> bindAttributeBoolean(String attribute,
            Signal<Boolean> signal) {
        String validAttribute = validateAttribute(attribute);

        if (CustomAttribute.get(validAttribute).isPresent()) {
            throw new UnsupportedOperationException(
                    "Binding style or class attribute to a Signal is not supported.");
        }
        return getStateProvider().bindAttributeBooleanSignal(this,
                validAttribute, signal);
    }

    /**
     * Sets the given attribute to the given value.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     * <p>
     * An attribute always has a String key and a String value.
     * <p>
     * Note: An empty attribute value ({@literal ""}) will be rendered as
     * {@literal <div something>} and not {@literal <div something="">}.
     * <p>
     * Note that setting the attribute <code>class</code> will override anything
     * that has been set previously via {@link #getClassList()}.
     * <p>
     * Note that you cannot set the attribute <code>style</code> using this
     * method. Instead you should use {@link #getStyle()} object.
     * <p>
     * Note that attribute changes made on the server are sent to the client but
     * attribute changes made on the client side are not reflected back to the
     * server.
     * <p>
     * Passing a <code>null</code> value removes the attribute. A bare
     * <code>null</code> literal is ambiguous between the
     * <code>setAttribute</code> overloads and needs a cast, e.g.
     * <code>setAttribute(name, (String) null)</code>; prefer
     * {@link #removeAttribute(String)} in that case.
     *
     * @param attribute
     *            the name of the attribute
     * @param value
     *            the value of the attribute, or <code>null</code> to remove the
     *            attribute
     * @return this element
     * @see #removeAttribute(String)
     */
    public Element setAttribute(String attribute, @Nullable String value) {
        String lowerCaseAttribute = validateAttribute(attribute);
        if (value == null) {
            return removeAttribute(lowerCaseAttribute);
        }

        Optional<CustomAttribute> customAttribute = CustomAttribute
                .get(lowerCaseAttribute);
        if (customAttribute.isPresent()) {
            customAttribute.get().setAttribute(this, value);
        } else {
            getStateProvider().setAttribute(getNode(), lowerCaseAttribute,
                    value);
        }
        return this;
    }

    /**
     * Sets the given attribute to the given boolean value. Setting the value to
     * <code>true</code> will internally set the value to <code>""</code>, which
     * will be rendered as {@literal <div name>}, i.e. without any explicit
     * value. Setting the value to <code>false</code> is a shorthand for
     * removing the attribute.
     * <p>
     * Use {@link #hasAttribute(String)} to check whether a boolean attribute
     * has been set.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     *
     * @see #setAttribute(String, String)
     *
     * @param attribute
     *            the name of the attribute
     * @param value
     *            the value of the attribute
     * @return this element
     */
    public Element setAttribute(String attribute, boolean value) {
        if (value) {
            return setAttribute(attribute, "");
        } else {
            return removeAttribute(attribute);
        }
    }

    /**
     * Sets the given attribute to the given {@link StreamResource} value.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     * <p>
     * This is a convenience method to register a {@link StreamResource}
     * instance into the session and use the registered resource URI as an
     * element attribute.
     *
     * @see #setAttribute(String, String)
     *
     * @param attribute
     *            the name of the attribute
     * @param resource
     *            the resource value, or <code>null</code> to remove the
     *            attribute
     * @return this element
     * @see #removeAttribute(String)
     */
    public Element setAttribute(String attribute,
            @Nullable AbstractStreamResource resource) {
        String lowerCaseAttribute = validateAttribute(attribute);
        if (resource == null) {
            return removeAttribute(lowerCaseAttribute);
        }

        Optional<CustomAttribute> customAttribute = CustomAttribute
                .get(lowerCaseAttribute);
        if (!customAttribute.isPresent()) {
            getStateProvider().setAttribute(getNode(), attribute, resource);
        } else {
            throw new IllegalArgumentException("Can't set " + attribute
                    + " to StreamResource value. This attribute has special semantic");
        }

        return this;
    }

    /**
     * Sets the given attribute to the given {@link ElementRequestHandler}
     * value.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     * <p>
     * This is a convenience method to register a {@link ElementRequestHandler}
     * instance into the session and use the registered resource URI as an
     * element attribute.
     *
     * @see #setAttribute(String, String)
     *
     * @param attribute
     *            the name of the attribute
     * @param requestHandler
     *            the resource value, not null
     * @return this element
     * @since 24.8
     */
    public Element setAttribute(String attribute,
            ElementRequestHandler requestHandler) {
        AbstractStreamResource resource = new StreamResourceRegistry.ElementStreamResource(
                requestHandler, this);

        return setAttribute(attribute, resource);
    }

    /**
     * Gets the value of the given attribute.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     * <p>
     * An attribute always has a String key and a String value.
     * <p>
     * Note that for attribute <code>class</code> the contents of the
     * {@link #getClassList()} collection are returned as a single concatenated
     * string.
     * <p>
     * Note that for attribute <code>style</code> the contents of the
     * {@link #getStyle()} object are returned as a single concatenated string.
     * <p>
     * Note that attribute changes made on the server are sent to the client but
     * attribute changes made on the client side are not reflected back to the
     * server.
     *
     * @param attribute
     *            the name of the attribute
     * @return the value of the attribute or null if the attribute has not been
     *         set
     */
    public @Nullable String getAttribute(String attribute) {
        if (attribute == null) {
            throw new IllegalArgumentException(ATTRIBUTE_NAME_CANNOT_BE_NULL);
        }

        String lowerCaseAttribute = attribute.toLowerCase(Locale.ENGLISH);

        return CustomAttribute.get(lowerCaseAttribute)
                .map(attr -> attr.getAttribute(this))
                .orElseGet(() -> getStateProvider().getAttribute(getNode(),
                        lowerCaseAttribute));
    }

    /**
     * Checks if the given attribute has been set.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     * <p>
     * Note that attribute changes made on the server are sent to the client but
     * attribute changes made on the client side are not reflected back to the
     * server.
     *
     * @param attribute
     *            the name of the attribute
     * @return true if the attribute has been set, false otherwise
     */
    public boolean hasAttribute(String attribute) {
        if (attribute == null) {
            throw new IllegalArgumentException(ATTRIBUTE_NAME_CANNOT_BE_NULL);
        }
        String lowerCaseAttribute = attribute.toLowerCase(Locale.ENGLISH);

        Optional<CustomAttribute> customAttribute = CustomAttribute
                .get(lowerCaseAttribute);
        if (customAttribute.isPresent()) {
            return customAttribute.get().hasAttribute(this);
        } else {
            return getStateProvider().hasAttribute(getNode(),
                    lowerCaseAttribute);
        }

    }

    /**
     * Gets the defined attribute names.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     * <p>
     * Note that attribute changes made on the server are sent to the client but
     * attribute changes made on the client side are not reflected back to the
     * server.
     *
     * @return a stream of defined attribute names
     */
    public Stream<String> getAttributeNames() {
        assert getStateProvider().getAttributeNames(getNode())
                .map(CustomAttribute::get).filter(Optional::isPresent)
                .filter(attr -> attr.get().hasAttribute(this)).count() == 0
                : "Overlap between stored attributes and existing custom attributes";

        Stream<String> regularNames = getStateProvider()
                .getAttributeNames(getNode());

        Stream<String> customNames = CustomAttribute.getNames().stream().filter(
                name -> CustomAttribute.get(name).get().hasAttribute(this));

        return Stream.concat(regularNames, customNames);
    }

    /**
     * Removes the given attribute.
     * <p>
     * Attribute names are considered case insensitive and all names will be
     * converted to lower case automatically.
     * <p>
     * If the attribute has not been set, does nothing.
     * <p>
     * Note that attribute changes made on the server are sent to the client but
     * attribute changes made on the client side are not reflected back to the
     * server.
     *
     * @param attribute
     *            the name of the attribute
     * @return this element
     */
    public Element removeAttribute(String attribute) {
        if (attribute == null) {
            throw new IllegalArgumentException(ATTRIBUTE_NAME_CANNOT_BE_NULL);
        }
        String lowerCaseAttribute = attribute.toLowerCase(Locale.ENGLISH);
        if (hasAttribute(lowerCaseAttribute)) {
            Optional<CustomAttribute> customAttribute = CustomAttribute
                    .get(lowerCaseAttribute);
            if (customAttribute.isPresent()) {
                customAttribute.get().removeAttribute(this);
            } else {
                getStateProvider().removeAttribute(getNode(),
                        lowerCaseAttribute);
            }
        } else if (getNode().hasFeature(ElementAttributeMap.class) && getNode()
                .getFeatureIfInitialized(ElementAttributeMap.class)
                .filter(map -> map.hasSignal(lowerCaseAttribute)).isPresent()) {
            // A bound attribute whose signal value is null is not present,
            // but removing it must still fail while the binding is active
            getStateProvider().removeAttribute(getNode(), lowerCaseAttribute);
        }
        return this;
    }

    /**
     * Adds an event listener for the given event type.
     * <p>
     * Event listeners are triggered in the order they are registered.
     *
     * @see DomListenerRegistration
     *
     * @param eventType
     *            the type of event to listen to, not <code>null</code>
     * @param listener
     *            the listener to add, not <code>null</code>
     * @return a handle that can be used for configuring or removing the
     *         listener
     */
    public DomListenerRegistration addEventListener(String eventType,
            DomEventListener listener) {
        if (eventType == null) {
            throw new IllegalArgumentException(EVENT_TYPE_MUST_NOT_BE_NULL);
        }
        if (listener == null) {
            throw new IllegalArgumentException("Listener must not be null");
        }
        return getStateProvider().addEventListener(getNode(), eventType,
                listener);
    }

    /**
     * Removes this element from its parent.
     * <p>
     * Has no effect if the element does not have a parent
     *
     * @return this element
     */
    public Element removeFromParent() {
        Node<?> parent = getParentNode();
        if (parent != null) {
            parent.removeChild(this);
        }
        return this;
    }

    /**
     * Removes this element from its parent and state tree.
     * <p>
     * This will send a detach event for the node, fully releasing it on the
     * client.
     *
     * @return this element
     * @since 2.0
     */
    public Element removeFromTree() {
        return removeFromTree(true);
    }

    /**
     * Removes this element from its parent and state tree.
     * <p>
     * sendDetach can be given as false to fully reset the node and not send a
     * detach event. This for instance when having preserveOnRefresh that only
     * moves the node.
     * <p>
     * This method is meant for internal use only.
     *
     * @param sendDetach
     *            if the detach event should be sent to the client
     * @return this element
     * @since 24.2
     */
    public Element removeFromTree(boolean sendDetach) {
        Node<?> parent = getParentNode();
        if (parent != null) {
            if (parent.getChildren().anyMatch(Predicate.isEqual(this))) {
                parent.removeChild(this);
            }
            if (isVirtualChild()) {
                parent.removeVirtualChild(this);
            }
        }
        getNode().removeFromTree(sendDetach);
        return this;
    }

    /**
     * Gets the parent element.
     * <p>
     * The method may return {@code null} if the parent is not an element but a
     * {@link Node}.
     *
     * @see #getParentNode()
     *
     * @return the parent element or null if this element does not have a parent
     *         or the parent is not an element
     */
    public @Nullable Element getParent() {
        Node<?> parent = getParentNode();
        if (parent instanceof Element) {
            return (Element) parent;
        }
        return null;
    }

    /**
     * Sets the given property to the given string value.
     * <p>
     * Note in order to update the following properties, you need to use the
     * specific API for that:
     * <table>
     * <caption>Properties with different API</caption>
     * <tr>
     * <th>Property</th>
     * <th>Method</th>
     * </tr>
     * <tr>
     * <td>classList / className</td>
     * <td>{@link Element#getClassList()}</td>
     * </tr>
     * <tr>
     * <td>style</td>
     * <td>{@link Element#getStyle()}</td>
     * </tr>
     * <tr>
     * <td>textContent</td>
     * <td>{@link Element#getText()} and {@link Element#getTextRecursively()}
     * </td>
     * </tr>
     * </table>
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     * <p>
     * The "innerHTML" property has an impact on the descendants structure of
     * the element. So setting the "innerHTML" property removes all the
     * children.
     * <p>
     * If the property has an active signal binding (see
     * {@link #bindProperty(String, Signal, SerializableConsumer)}), the
     * behavior depends on the write callback: if the write callback is
     * non-null, the value is propagated to the signal via the write callback
     * instead of throwing. If the write callback is <code>null</code> (a
     * read-only binding), a
     * {@link com.vaadin.flow.signals.BindingActiveException} is thrown.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param value
     *            the property value, or <code>null</code> to set the property
     *            to <code>null</code>; unlike {@link #removeProperty(String)},
     *            the property is kept
     * @return this element
     * @throws com.vaadin.flow.signals.BindingActiveException
     *             if the property has an active read-only signal binding
     */
    public Element setProperty(String name, @Nullable String value) {
        return setRawProperty(name, value);
    }

    /**
     * Sets the given property to the given boolean value.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     * <p>
     * If the property has an active signal binding (see
     * {@link #bindProperty(String, Signal, SerializableConsumer)}), the value
     * is propagated to the signal via the write callback when the write
     * callback is non-null. A
     * {@link com.vaadin.flow.signals.BindingActiveException} is thrown for a
     * read-only (null write callback) binding.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param value
     *            the property value
     * @return this element
     * @throws com.vaadin.flow.signals.BindingActiveException
     *             if the property has an active read-only signal binding
     */
    public Element setProperty(String name, boolean value) {
        return setRawProperty(name, Boolean.valueOf(value));
    }

    /**
     * Sets the given property to the given numeric value.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     * <p>
     * If the property has an active signal binding (see
     * {@link #bindProperty(String, Signal, SerializableConsumer)}), the value
     * is propagated to the signal via the write callback when the write
     * callback is non-null. A
     * {@link com.vaadin.flow.signals.BindingActiveException} is thrown for a
     * read-only (null write callback) binding.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param value
     *            the property value
     * @return this element
     * @throws com.vaadin.flow.signals.BindingActiveException
     *             if the property has an active read-only signal binding
     */
    public Element setProperty(String name, double value) {
        return setRawProperty(name, Double.valueOf(value));
    }

    /**
     * Sets the given property to the given JSON value.
     * <p>
     * Please note that this method does not accept <code>null</code> as a
     * value, since {@link com.vaadin.flow.internal.JacksonUtils#nullNode()}
     * should be used instead for JSON values.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param value
     *            the property value, not <code>null</code>
     * @return this element
     * @since 24.8
     */
    // Distinct name so setProperty("foo", null) is not ambiguous
    public Element setPropertyJson(String name, BaseJsonNode value) {
        if (value == null) {
            throw new IllegalArgumentException(
                    USE_SET_PROPERTY_WITH_JACKSON_NULL);
        }

        setRawProperty(name, value);
        return this;
    }

    /**
     * Sets the given property to the given bean, converted to a JSON object.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param value
     *            the property value, not <code>null</code>
     * @return this element
     * @since 4.0
     */
    // Distinct name so setProperty("foo", null) is not ambiguous
    public Element setPropertyBean(String name, Object value) {
        if (value == null) {
            throw new IllegalArgumentException(USE_SET_PROPERTY_WITH_JSON_NULL);
        }
        return setPropertyJson(name, JacksonUtils.beanToJson(value));
    }

    /**
     * Sets the given property to the given list of beans or primitive values,
     * converted to a JSON array.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param <T>
     *            the type of items in the list
     * @param name
     *            the property name, not <code>null</code>
     * @param value
     *            the property value, not <code>null</code>
     * @return this element
     * @since 4.0
     */
    public <T> Element setPropertyList(String name, List<T> value) {
        if (value == null) {
            throw new IllegalArgumentException(USE_SET_PROPERTY_WITH_JSON_NULL);
        }

        return setPropertyJson(name, JacksonUtils.listToJson(value));
    }

    /**
     * Sets the given property to the given map of beans or primitive values,
     * converted to a JSON object.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param value
     *            the property value, not <code>null</code>
     * @return this element
     * @since 4.0
     */
    public Element setPropertyMap(String name, Map<String, ?> value) {
        if (value == null) {
            throw new IllegalArgumentException(USE_SET_PROPERTY_WITH_JSON_NULL);
        }

        return setPropertyJson(name, JacksonUtils.mapToJson(value));
    }

    /**
     * Binds a {@link Signal}'s value to the given property. The property is set
     * immediately with the current signal value when the binding is created,
     * and is kept synchronized with any subsequent signal value changes while
     * the element is in attached state. When the element is in detached state,
     * signal value changes have no effect.
     * <p>
     * Same rules apply for the property name and value from the bound Signal as
     * in {@link #setProperty(String, String)}.
     * <p>
     * Supported data types for the signal are the same as for the various
     * {@code setProperty} methods in this class: {@link String},
     * {@link Boolean}, {@link Double}, {@link BaseJsonNode}, {@link Object}
     * (bean), {@link List} and {@link Map}. Typed Lists and Maps are not
     * supported, i.e. the signal must be of type {@code Signal<List<?>>} or
     * {@code Signal<Map<?,?>}.
     * <p>
     * Trying to bind a new Signal while one is already bound throws
     * {@link BindingActiveException}.
     * <p>
     * <strong>Read-only binding</strong> ({@code writeCallback} is
     * {@code null}): the property value is driven entirely by the signal. Any
     * attempt to set the property via {@link #setProperty(String, String)} (or
     * any other {@code setProperty} overload) while the binding is active
     * throws {@link BindingActiveException}.
     * <p>
     * <strong>Two-way binding</strong> ({@code writeCallback} is
     * non-{@code null}): in addition to the signal driving the property value,
     * changes can originate from both the server side (via {@code setProperty})
     * and the client side (e.g., via a synchronized property change listener).
     * In both cases the write callback is invoked with the new value so it can
     * propagate the change back to the signal. After the callback, the signal
     * is re-consulted: if its value differs from what was being set (e.g., the
     * callback applied a transformation), the signal's updated value wins and
     * the property is reverted to it. This also applies when the callback
     * leaves the signal unchanged, so the write callback must update the signal
     * synchronously: otherwise, a client-side value is reverted to the current
     * signal value until the signal changes.
     * <p>
     * Example of a read-only binding:
     *
     * <pre>
     * ValueSignal&lt;String&gt; signal = new ValueSignal&lt;&gt;("");
     * Element element = new Element("input");
     * getElement().appendChild(element);
     * element.bindProperty("value", signal, null);
     * signal.set("Hello"); // The element property value="Hello"
     * // element.setProperty("value", "x"); // throws BindingActiveException
     * </pre>
     *
     * Example of a two-way binding:
     *
     * <pre>
     * ValueSignal&lt;String&gt; signal = new ValueSignal&lt;&gt;("");
     * Element element = new Element("input");
     * getElement().appendChild(element);
     * element.bindProperty("value", signal, signal::set);
     * signal.set("Hello"); // property becomes "Hello"
     * element.setProperty("value", "World"); // callback sets signal to "World"
     * </pre>
     *
     * @param name
     *            the name of the property
     * @param signal
     *            the signal to bind, not <code>null</code>
     * @param writeCallback
     *            the callback to propagate value changes back to the signal, or
     *            <code>null</code> for a read-only binding. When non-null,
     *            calling {@link #setProperty(String, String)} (or any overload)
     *            on the bound property will invoke this callback instead of
     *            throwing.
     * @param <T>
     *            the type of the signal value
     * @return the binding, which can be used to react to updates
     * @throws com.vaadin.flow.signals.BindingActiveException
     *             thrown when there is already an existing binding
     * @see #setProperty(String, String)
     * @since 25.1
     */
    @SuppressWarnings("unchecked")
    public <T extends @Nullable Object> SignalBinding<T> bindProperty(
            String name, Signal<T> signal,
            @Nullable SerializableConsumer<T> writeCallback) {
        verifySetPropertyName(name);

        return (SignalBinding<T>) getStateProvider().bindPropertySignal(this,
                name, signal, writeCallback);
    }

    /**
     * Adds a property change listener which is triggered when the property's
     * value is updated on the server side.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @see #addPropertyChangeListener(String, String, PropertyChangeListener)
     * @param name
     *            the property name to add the listener for, not
     *            <code>null</code>
     * @param listener
     *            listener to get notifications about property value changes,
     *            not <code>null</code>
     * @return an event registration handle for removing the listener
     */
    public Registration addPropertyChangeListener(String name,
            PropertyChangeListener listener) {
        verifySetPropertyName(name);

        return getStateProvider().addPropertyChangeListener(getNode(), name,
                listener);
    }

    /**
     * Adds a property change listener and configures the property to be
     * synchronized to the server when a given DOM event is fired.
     *
     * #see {@link #addPropertyChangeListener(String, PropertyChangeListener)}
     *
     * @param propertyName
     *            the name of the element property to listen to, not
     *            <code>null</code>
     * @param domEventName
     *            the name of the DOM event for which the property should be
     *            synchronized to the server, not <code>null</code>
     * @param listener
     *            the property change listener not add, not <code>null</code>
     * @return a handle that can be used for configuring or removing the
     *         listener
     *
     * @since 1.3
     */
    public DomListenerRegistration addPropertyChangeListener(
            String propertyName, String domEventName,
            PropertyChangeListener listener) {
        Registration propertyListenerRegistration = addPropertyChangeListener(
                propertyName, listener);

        // No-op DOM listener since we're also listening to property changes
        return addEventListener(domEventName, NO_OP_DOM_LISTENER)
                .synchronizeProperty(propertyName)
                .onUnregister(propertyListenerRegistration::remove);
    }

    private Element setRawProperty(String name, @Nullable Serializable value) {
        verifySetPropertyName(name);

        if ("innerHTML".equals(name)) {
            removeAllChildren();
        }

        getStateProvider().setProperty(getNode(), name, value, true);

        return this;
    }

    private static void verifySetPropertyName(String name) {
        if (name == null) {
            throw new IllegalArgumentException(
                    "A property name cannot be null");
        }

        String replacement = illegalPropertyReplacements.get(name);
        if (replacement != null) {
            throw new IllegalArgumentException(
                    "Can't set or synchronize " + name + " as a property, use "
                            + replacement + " instead.");
        }
    }

    /**
     * Gets the value of the given property as a string. The returned value is
     * converted to a string if it has been set as some other type.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param defaultValue
     *            the value to return if the property is not set, or if the
     *            value is <code>null</code>
     * @return the property value
     */
    public @Nullable String getProperty(String name,
            @Nullable String defaultValue) {
        Object value = getPropertyRaw(name);
        if (value == null || value instanceof NullNode) {
            return defaultValue;
        } else if (value instanceof Number) {
            double doubleValue = ((Number) value).doubleValue();
            int intValue = (int) doubleValue;

            // Special comparison to keep sonarqube happy
            if (Double.doubleToRawLongBits(doubleValue - intValue) == 0) {
                // Java adds ".0" at the end of integer-ish doubles
                return Integer.toString(intValue);
            } else {
                return Double.toString(doubleValue);
            }
        } else {
            return value.toString();
        }
    }

    /**
     * Gets the value of the given property as a string.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @return the property value, or <code>null</code> if no value is set
     */
    public @Nullable String getProperty(String name) {
        return getProperty(name, null);
    }

    /**
     * Gets the value of the given property as a boolean, or the given default
     * value if the underlying value is <code>null</code>.
     * <p>
     * A value defined as some other type than boolean is converted according to
     * JavaScript semantics:
     * <ul>
     * <li>String values are <code>true</code>, except for the empty string.
     * <li>Numerical values are <code>true</code>, except for 0 and
     * <code>NaN</code>.
     * <li>JSON object and JSON array values are always <code>true</code>.
     * </ul>
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param defaultValue
     *            the value to return if the property is not set, or if the
     *            value is <code>null</code>
     * @return the property value
     */
    public boolean getProperty(String name, boolean defaultValue) {
        Object value = getPropertyRaw(name);
        if (value == null) {
            return defaultValue;
        } else {
            return JavaScriptSemantics.isTrueish(value);
        }
    }

    /**
     * Gets the value of the given property as a double, or the given default
     * value if the underlying value is <code>null</code>
     * <p>
     * A value defined as some other type than double is converted according to
     * JavaScript semantics:
     * <ul>
     * <li>String values are parsed to a number. <code>NaN</code> is returned if
     * the string can't be parsed.
     * <li>boolean <code>true</code> is 1, boolean <code>false</code> is 0.
     * <li>JSON object and JSON array values are always <code>NaN</code>.
     * </ul>
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param defaultValue
     *            the value to return if the property is not set, or if the
     *            value is <code>null</code>
     * @return the property value
     */
    public double getProperty(String name, double defaultValue) {
        Object value = getPropertyRaw(name);
        if (value == null) {
            return defaultValue;
        } else if (value instanceof Number) {
            Number number = (Number) value;
            return number.doubleValue();
        } else if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue() ? 1 : 0;
        } else if (value instanceof String) {
            String string = (String) value;
            if (string.isEmpty()) {
                return 0;
            } else {
                try {
                    return Double.parseDouble(string);
                } catch (NumberFormatException ignore) {
                    return Double.NaN;
                }
            }
        } else if (value instanceof BooleanNode) {
            return ((BooleanNode) value).booleanValue() ? 1 : 0;
        } else if (value instanceof JsonNode) {
            return ((JsonNode) value).asDouble(Double.NaN);
        } else {
            throw new IllegalStateException(
                    "Unsupported property type: " + value.getClass());
        }
    }

    /**
     * Gets the value of the given property as an integer, or the given default
     * value if the underlying value is <code>null</code>
     * <p>
     * The value is converted in the same way as for
     * {@link #getProperty(String, double)}, and then truncated to
     * <code>int</code>.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @param defaultValue
     *            the value to return if the property is not set, or if the
     *            value is <code>null</code>
     * @return the property value
     */
    public int getProperty(String name, int defaultValue) {
        return (int) getProperty(name, (double) defaultValue);
    }

    /**
     * Gets the raw property value without any value conversion. The type of the
     * value is {@link String}, {@link Double}, {@link Boolean} or
     * {@link BaseJsonNode}. <code>null</code> is returned if there is no
     * property with the given name or if the value is set to <code>null</code>.
     *
     * @param name
     *            the property name, not null
     * @return the raw property value, or <code>null</code>
     */
    public @Nullable Serializable getPropertyRaw(String name) {
        return getStateProvider().getProperty(getNode(), name);
    }

    /**
     * Gets the value of the given property, deserialized as the given type.
     * This method supports arbitrary bean types through Jackson
     * deserialization.
     * <p>
     * Example usage:
     *
     * <pre>
     * MyDto dto = element.getPropertyBean("userData", MyDto.class);
     * </pre>
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param <T>
     *            the type to deserialize to
     * @param name
     *            the property name, not <code>null</code>
     * @param type
     *            the class to deserialize the property value to, not
     *            <code>null</code>
     * @return the property value deserialized as the given type, or
     *         <code>null</code> if not set
     * @since 25.0
     */
    public <T> @Nullable T getPropertyBean(String name, Class<T> type) {
        Serializable raw = getPropertyRaw(name);
        if (raw == null || raw instanceof NullNode) {
            return null;
        }
        return com.vaadin.flow.internal.JacksonCodec.decodeAs((JsonNode) raw,
                type);
    }

    /**
     * Gets the value of the given property, deserialized as the type specified
     * by the {@link TypeReference}. This method supports generic types such as
     * {@code List<MyBean>} and {@code Map<String, MyBean>} through Jackson's
     * TypeReference mechanism.
     * <p>
     * Example usage:
     *
     * <pre>
     * TypeReference&lt;List&lt;MyDto&gt;&gt; typeRef = new TypeReference&lt;List&lt;MyDto&gt;&gt;() {
     * };
     * List&lt;MyDto&gt; dtos = element.getPropertyBean("userList", typeRef);
     * </pre>
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param <T>
     *            the type to deserialize to
     * @param name
     *            the property name, not <code>null</code>
     * @param typeReference
     *            the type reference describing the target type, not
     *            <code>null</code>
     * @return the property value deserialized as the given type, or
     *         <code>null</code> if not set
     * @since 25.0
     */
    public <T> @Nullable T getPropertyBean(String name,
            TypeReference<T> typeReference) {
        Serializable raw = getPropertyRaw(name);
        if (raw == null || raw instanceof NullNode) {
            return null;
        }
        return com.vaadin.flow.internal.JacksonCodec.decodeAs((JsonNode) raw,
                typeReference);
    }

    /**
     * Removes the given property.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * and {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @return this element
     */
    public Element removeProperty(String name) {
        getStateProvider().removeProperty(getNode(), name);
        return this;
    }

    /**
     * Checks whether this element has a property with the given name.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @param name
     *            the property name, not <code>null</code>
     * @return <code>true</code> if the property is present; otherwise
     *         <code>false</code>
     */
    public boolean hasProperty(String name) {
        return getStateProvider().hasProperty(getNode(), name);
    }

    /**
     * Gets the defined property names.
     * <p>
     * Note that properties changed on the server are updated on the client but
     * changes made on the client side are not reflected back to the server
     * unless configured using
     * {@link #addPropertyChangeListener(String, String, PropertyChangeListener)}
     * or {@link DomListenerRegistration#synchronizeProperty(String)}.
     *
     * @return a stream of defined property names
     */
    public Stream<String> getPropertyNames() {
        return getStateProvider().getPropertyNames(getNode());
    }

    /**
     * Checks whether this element represents a text node.
     *
     * @return <code>true</code> if this element is a text node; otherwise
     *         <code>false</code>
     */
    public boolean isTextNode() {
        return getStateProvider().isTextNode(getNode());
    }

    /**
     * Sets the text content of this element, replacing any existing children.
     *
     * @param textContent
     *            the text content to set, <code>null</code> is interpreted as
     *            an empty string
     * @return this element
     * @throws BindingActiveException
     *             if a binding has been set on the text content of this element
     */
    public Element setText(@Nullable String textContent) {
        getNode().getFeatureIfInitialized(SignalBindingFeature.class)
                .ifPresent(feature -> {
                    if (feature.hasBinding(SignalBindingFeature.TEXT)) {
                        throw new BindingActiveException(
                                "setText is not allowed while a binding for text exists.");
                    }
                });
        setTextContent(textContent);

        return this;
    }

    private void setTextContent(@Nullable String textContent) {
        if (textContent == null) {
            // Browsers work this way
            textContent = "";
        }
        if (isTextNode()) {
            getStateProvider().setTextContent(getNode(), textContent);
        } else {
            if (textContent.isEmpty()) {
                removeAllChildren();
            } else {
                Element child;
                if (getChildCount() == 1 && getChild(0).isTextNode()) {
                    child = getChild(0).setText(textContent);
                } else {
                    child = createText(textContent);
                }
                removeAllChildren();
                appendChild(child);
            }
        }
    }

    /**
     * Binds a {@link Signal}'s value to the text content of this element. The
     * text content is set immediately with the current signal value when the
     * binding is created, and is kept synchronized with any subsequent signal
     * value changes while the element is in attached state. When the element is
     * in detached state, signal value changes have no effect.
     * <p>
     * While a Signal is bound to a property, any attempt to set the text
     * content manually throws
     * {@link com.vaadin.flow.signals.BindingActiveException}. Same happens when
     * trying to bind a new Signal while one is already bound.
     * <p>
     * Example of usage:
     *
     * <pre>
     * ValueSignal&lt;String&gt; signal = new ValueSignal&lt;&gt;("");
     * Element element = new Element("span");
     * getElement().appendChild(element);
     * element.bindText(signal);
     * signal.set("text"); // The element text content is set to "text"
     * </pre>
     *
     * @param signal
     *            the signal to bind, not <code>null</code>
     * @return the binding, which can be used to react to updates
     * @throws BindingActiveException
     *             thrown when there is already an existing binding
     * @see #setText(String)
     * @since 25.0
     */
    // The signal value may be null. Signal<? extends @Nullable String> would
    // say so, but it would break overrides of this method and change the
    // returned binding type, so the method is left unmarked instead
    @NullUnmarked
    public SignalBinding<String> bindText(Signal<String> signal) {
        Objects.requireNonNull(signal, "Signal cannot be null");
        SignalBindingFeature feature = getNode()
                .getFeature(SignalBindingFeature.class);

        if (feature.hasBinding(SignalBindingFeature.TEXT)
                && getNode().isAttached()) {
            throw new BindingActiveException();
        }

        SignalBinding<String> binding = ElementEffect.bind(this, signal,
                (element, value) -> setTextContent(value));
        feature.setBinding(SignalBindingFeature.TEXT, signal);
        return binding;
    }

    /**
     * Gets the text content of this element. This includes only the text from
     * any immediate child text nodes, but ignores text inside child elements.
     * Use {@link #getTextRecursively()} to get the full text that recursively
     * includes the text content of the entire element tree.
     * <p>
     * HTML set through the "innerHTML" property counts as children, so only its
     * top-level text is included:
     *
     * <pre>{@code
     * new Html("<span>Hi <b>there</b></span>").getElement().getText(); // =>
     *                                                                  // "Hi "
     * }</pre>
     *
     * @see #getTextRecursively()
     * @see #setText(String)
     *
     * @return the text content of this element
     */
    public String getText() {
        if (isTextNode()) {
            return getStateProvider().getTextContent(getNode());
        }
        StringBuilder builder = new StringBuilder();
        parseInnerHtml().ifPresent(html -> html.textNodes()
                .forEach(text -> builder.append(text.getWholeText())));
        getChildren().filter(Element::isTextNode)
                .forEach(child -> builder.append(child.getText()));
        return builder.toString();
    }

    /**
     * Gets the text content of this element tree. This includes the text
     * content of all child nodes recursively, and the text of any HTML set
     * through the "innerHTML" property. Use {@link #getText()} to only get the
     * text from text nodes that are immediate children of this element.
     *
     * <pre>{@code
     * new Html("<span>Hi <b>there</b></span>").getElement()
     *         .getTextRecursively(); // => "Hi there"
     * }</pre>
     *
     * @see #getText()
     *
     * @return the text content of this element and all child elements
     */
    public String getTextRecursively() {
        StringBuilder builder = new StringBuilder();
        appendTextRecursively(builder);
        return builder.toString();
    }

    private void appendTextRecursively(StringBuilder builder) {
        if (isTextNode()) {
            builder.append(getText());
            return;
        }
        // Match the browser's textContent: <br> adds nothing, while the
        // contents of <script> and <style> are included
        parseInnerHtml().ifPresent(html -> html.nodeStream().forEach(node -> {
            if (node instanceof TextNode text) {
                builder.append(text.getWholeText());
            } else if (node instanceof DataNode data) {
                builder.append(data.getWholeData());
            }
        }));
        getChildren().forEach(child -> child.appendTextRecursively(builder));
    }

    private Optional<org.jsoup.nodes.Element> parseInnerHtml() {
        // Parsed in the context of this tag, as the browser does
        return Optional.ofNullable(getProperty("innerHTML"))
                .map(html -> new org.jsoup.nodes.Element(getTag()).html(html));
    }

    /**
     * Gets the set of CSS class names used for this element. The returned set
     * can be modified to add or remove class names. The contents of the set is
     * also reflected in the value of the <code>class</code> attribute.
     * <p>
     * Despite the name implying a list being returned, the return type is
     * actually a {@link Set} since the in-browser return value behaves like a
     * <code>Set</code> in Java.
     *
     * @return a list of class names, never <code>null</code>
     */
    public ClassList getClassList() {
        return getStateProvider().getClassList(getNode());
    }

    /**
     * Temporarily adds a CSS class to this element to trigger a CSS animation,
     * then automatically removes it when the animation ends. This is useful for
     * "flash" effects such as highlighting a value that changed in the
     * background.
     * <p>
     * The method works by removing the class (if present), forcing a DOM
     * reflow, and then re-adding it. This restarts any CSS animation associated
     * with the class. An {@code animationend} listener automatically removes
     * the class when the animation completes. If no CSS animation is defined
     * for the class, it is removed immediately.
     * <p>
     * Example CSS to define a flash animation:
     *
     * <pre>
     * .highlight {
     *     animation: flash 0.5s ease-out;
     * }
     * &#64;keyframes flash {
     *     from { background-color: yellow; }
     *     to { background-color: transparent; }
     * }
     * </pre>
     *
     * @param className
     *            the CSS class name to flash, not <code>null</code>
     * @since 25.1
     */
    public void flashClass(String className) {
        Objects.requireNonNull(className, "className cannot be null");
        executeJs(ElementJs.class).flashClass(className);
    }

    /**
     * Gets the set of the theme names applied to the corresponding element in
     * {@code theme} attribute. The set returned can be modified to add or
     * remove the theme names, changes to the set will be reflected in the
     * attribute value.
     * <p>
     * The returned set is a live view of the {@code theme} attribute, so it
     * also reflects theme names that are added or removed by other means after
     * this method has been called. Its iterator is the one exception: it
     * iterates the theme names present when {@link Set#iterator()} was called.
     * <p>
     * Since the {@code theme} attribute value is space separated, a theme name
     * cannot contain spaces. {@link Set#add(Object)} still accepts a space
     * separated value for backwards compatibility, adding each theme name in it
     * and logging a warning, but all the other operations treat the value they
     * are given as a single theme name, so for example
     * {@code contains("badge success")} is {@code false}. Use
     * {@link com.vaadin.flow.component.HasTheme#addThemeNames(String...)} or
     * {@link #setAttribute(String, String)} to set several theme names in one
     * go.
     * <p>
     * Despite the name implying a list being returned, the return type is
     * actually a {@link Set} since the in-browser return value behaves like a
     * {@link Set} in Java.
     *
     * @return a list of theme names, never {@code null}
     */
    public ThemeList getThemeList() {
        return new ThemeListImpl(this);
    }

    /**
     * Gets the style instance for managing element inline styles.
     *
     * @return the style object for the element
     */
    public Style getStyle() {
        return getStateProvider().getStyle(getNode());
    }

    /**
     * Gets the component this element has been mapped to, if any.
     *
     * @return an optional component, or an empty optional if no component has
     *         been mapped to this element
     */
    public Optional<Component> getComponent() {
        return getStateProvider().getComponent(getNode());
    }

    private String validateAttribute(String attribute) {
        if (attribute == null) {
            throw new IllegalArgumentException(ATTRIBUTE_NAME_CANNOT_BE_NULL);
        }

        String lowerCaseAttribute = attribute.toLowerCase(Locale.ENGLISH);
        if (!ElementUtil.isValidAttributeName(lowerCaseAttribute)) {
            throw new IllegalArgumentException(String.format(
                    "Attribute \"%s\" is not a valid attribute name",
                    lowerCaseAttribute));
        }
        return lowerCaseAttribute;
    }

    static void verifyEventType(String eventType) {
        if (eventType == null) {
            throw new IllegalArgumentException("Event type must not be null");
        }
    }

    /**
     * Adds an attach listener for this element. It is invoked when the element
     * is attached to a UI.
     * <p>
     * When a hierarchy of elements is being attached, the event is fired
     * child-first.
     *
     * @param attachListener
     *            the attach listener to add
     * @return an event registration handle for removing the listener
     */
    public Registration addAttachListener(
            ElementAttachListener attachListener) {
        if (attachListener == null) {
            throw new IllegalArgumentException(
                    "ElementAttachListener cannot be null");
        }

        return getNode().addAttachListener(
                // This explicit class instantiation is the workaround
                // which fixes a JVM optimization+serialization bug.
                // Do not convert to lambda
                // Detected under Win7_64 /JDK 1.8.0_152, 1.8.0_172
                // see ElementAttributeMap#deferRegistration
                new Command() {
                    @Override
                    public void execute() {
                        attachListener
                                .onAttach(new ElementAttachEvent(Element.this));
                    }
                });
    }

    /**
     * Adds a detach listener for this element. It is invoked when the element
     * is detached from a UI.
     * <p>
     * When a hierarchy of elements is being detached, the event is fired
     * child-first.
     *
     * @param detachListener
     *            the detach listener to add
     * @return an event registration handle for removing the listener
     */
    public Registration addDetachListener(
            ElementDetachListener detachListener) {
        if (detachListener == null) {
            throw new IllegalArgumentException(
                    "ElementDetachListener cannot be null");
        }

        return getNode().addDetachListener(
                // This explicit class instantiation is the workaround
                // which fixes a JVM optimization+serialization bug.
                // Do not convert to lambda
                // Detected under Win7_64 /JDK 1.8.0_152, 1.8.0_172
                // see ElementAttributeMap#deferRegistration
                new Command() {
                    @Override
                    public void execute() {
                        detachListener
                                .onDetach(new ElementDetachEvent(Element.this));
                    }
                });
    }

    /**
     * Runs the given handler each time this element is attached to a UI, and
     * runs the {@link Registration} returned by the handler when the element is
     * detached again. The handler is run immediately if the element is already
     * attached.
     * <p>
     * This makes it possible to set up state that should live exactly as long
     * as the element is attached, and to carry that state over from an attach
     * to the matching detach without keeping it in a field:
     *
     * <pre>
     * element.whenAttached(ui -&gt; registerForPush(element, ui));
     * </pre>
     * <p>
     * Removing the returned registration removes the handler and also runs any
     * cleanup that is pending from the latest attach.
     * <p>
     * Exceptions thrown by the handler are propagated to the caller, whereas
     * exceptions thrown by the cleanup are passed to the session error handler
     * so that a failing cleanup does not prevent the rest of the detach
     * handling from running.
     *
     * @param attachHandler
     *            the handler to run on attach, returning the cleanup to run on
     *            the matching detach or <code>null</code> if there is nothing
     *            to clean up, not <code>null</code>
     * @return a registration for removing the handler and running any pending
     *         cleanup, not <code>null</code>
     * @since 25.3
     */
    public Registration whenAttached(
            SerializableFunction<UI, @Nullable Registration> attachHandler) {
        return new AttachScope(this, attachHandler);
    }

    /**
     * Returns a signal that tracks the current size of this element as reported
     * by the browser's {@code ResizeObserver} API.
     * <p>
     * The signal is lazily initialized on the first call and the same instance
     * is returned for subsequent calls on the same element. The value is
     * {@code Size(0, 0)} until the browser has reported the actual size, which
     * happens shortly after the element has been attached. Sub-pixel sizes are
     * rounded to whole pixels.
     * <p>
     * The browser observes the element as long as it is present in the DOM, and
     * the signal is updated on every observed resize. The returned signal is
     * read-only.
     * <p>
     * While the element is detached there is nothing to observe, so the signal
     * keeps the size that was last reported for it rather than falling back to
     * {@code Size(0, 0)}. Observation resumes when the element is attached
     * again, and the value is updated as soon as the browser reports a size for
     * it.
     *
     * @return a read-only signal with the current size of this element, never
     *         <code>null</code>
     * @since 25.3
     */
    public Signal<Size> sizeSignal() {
        SignalBindingFeature feature = getNode()
                .getFeature(SignalBindingFeature.class);
        Signal<Size> existing = feature.getSignal(SignalBindingFeature.SIZE);
        if (existing != null) {
            return existing;
        }

        ValueSignal<Size> signal = new ValueSignal<>(new Size(0, 0));
        Signal<Size> readonly = signal.asReadonly();
        // Cached on the node so that repeated calls share one signal and one
        // browser-side observer.
        feature.setBinding(SignalBindingFeature.SIZE, readonly);

        new SizeTrigger(this).triggers(new SetSignalAction<>(signal, Size.class,
                SizeTrigger.EventData.size));

        return readonly;
    }

    @Override
    public String toString() {
        return getOuterHTML();
    }

    /**
     * Gets the outer HTML for the element.
     * <p>
     * This operation recursively iterates the element and all children and
     * should not be called unnecessarily.
     *
     * @return the outer HTML for the element
     */
    public String getOuterHTML() {
        return ElementUtil.toJsoup(new Document(""), this).outerHtml();
    }

    /**
     * Creates a new component instance using this element.
     * <p>
     * You can use this method when you have an element instance and want to use
     * it through the API of a {@link Component} class.
     * <p>
     * This method makes the component instance use the underlying element but
     * does not attach the new component instance to the element so that
     * {@link Element#getComponent()} would return the component instance. This
     * means that {@link #getParent()}, {@link #getChildren()} and possibly
     * other methods which rely on {@link Element} -&gt; {@link Component}
     * mappings will not work.
     * <p>
     * To also map the element to the {@link Component} instance, use
     * {@link Component#from(Element, Class)}
     *
     * @see Component#from(Element, Class)
     *
     * @param <T>
     *            the component type
     * @param componentType
     *            the component type
     * @return the component instance connected to the given element
     */
    public <T extends Component> T as(Class<T> componentType) {
        return ComponentUtil.componentFromElement(this, componentType, false);
    }

    /**
     * Calls the given function on the element with the given arguments.
     * <p>
     * It is possible to get access to the return value of the execution by
     * registering a handler with the returned pending result. If no handler is
     * registered, the return value will be ignored.
     * <p>
     * The function will be called after all pending DOM updates have completed,
     * at the same time that {@link Page#executeJs(String, Object...)} calls are
     * invoked.
     * <p>
     * If the element is not attached or not visible, the function call will be
     * deferred until the element is attached and visible.
     * <p>
     * The name of the function and the arguments are sent to the browser, which
     * looks the function up on the element and calls it. Nothing is compiled
     * from a string there, so the call works under a content security policy
     * that does not allow <code>unsafe-eval</code>.
     *
     * @param functionName
     *            the name of the function to call, may contain dots to indicate
     *            a function on a property.
     * @param arguments
     *            the arguments to pass to the function. All types supported by
     *            Jackson for JSON serialization are supported. Special cases:
     *            {@link Element} instances (will be sent as DOM element
     *            references to the browser if attached when invoked, or as
     *            <code>null</code> if not attached). A snippet declared by a
     *            {@link JsSnippets} interface, also inside a JSON tree, a map,
     *            a list or a bean, is sent as a callable JavaScript function.
     *            If the session is serialized before the call is sent, a JSON
     *            tree inside a bean loses its snippets. A <code>null</code>
     *            array is treated as no arguments.
     * @return a pending result that can be used to get a return value from the
     *         execution
     * @see #executeJs(Class)
     * @since 25.0
     * @throws IllegalArgumentException
     *             if an argument has a type that can not be sent to the
     *             browser, such as a {@link JsFunction} with a body inside a
     *             map
     */
    public PendingJavaScriptResult callJsFunction(String functionName,
            @Nullable Object @Nullable... arguments) {
        assert functionName != null;
        assert !functionName.startsWith(".")
                : "Function name should not start with a dot";

        return executeJs(CallFunctionJs.class).callFunction(functionName,
                arguments == null ? new @Nullable Object[0] : arguments);
    }

    /**
     * Calls the given JavaScript function with this element as
     * <code>this</code> and the given arguments.
     *
     * @deprecated Use {@link #callJsFunction(String, Object...)} instead. This
     *             method exists only for binary compatibility.
     * @param functionName
     *            the name of the function to call
     * @param arguments
     *            the arguments to pass to the function, or <code>null</code>
     *            for no arguments
     * @return a pending result that can be used to get a return value from the
     *         execution
     * @since 25.4
     */
    @Deprecated
    public PendingJavaScriptResult callJsFunction(String functionName,
            @Nullable Serializable @Nullable [] arguments) {
        return callJsFunction(functionName, (Object[]) arguments);
    }

    // When updating JavaDocs here, keep in sync with Page.executeJavaScript
    /**
     * Asynchronously runs the given JavaScript expression in the browser in the
     * context of this element. The expression is executed in an
     * <code>async</code> JavaScript method, so you can utilize
     * <code>await</code> syntax when consuming JavaScript API returning a
     * <code>Promise</code>. The returned <code>PendingJavaScriptResult</code>
     * can be used to retrieve the <code>return</code> value from the JavaScript
     * expression. If a <code>Promise</code> is returned in the JavaScript
     * expression, <code>PendingJavaScriptResult</code> will report the resolved
     * value once it becomes available. If no return value handler is
     * registered, the return value will be ignored.
     * <p>
     * Return values from JavaScript can be automatically deserialized into Java
     * objects. All types supported by Jackson for JSON deserialization are
     * supported as return values, including custom bean classes.
     * <p>
     * This element will be available to the expression as <code>this</code>.
     * The given parameters will be available as variables named
     * <code>$0</code>, <code>$1</code>, and so on. All types supported by
     * Jackson for JSON serialization are supported as parameters. Special
     * cases:
     * <ul>
     * <li>{@link Element} (will be sent as a DOM element reference to the
     * browser if the server-side element instance is attached when the
     * invocation is sent to the client, or as <code>null</code> if not
     * attached)
     * <li>{@link BaseJsonNode} (sent as-is without additional wrapping)
     * <li>{@link JsFunction} (manifested as a callable JavaScript function with
     * its captured parameters pre-bound)
     * <li>A snippet declared by a {@link JsSnippets} interface, also inside a
     * JSON tree, a map, a list or a bean (manifested as a callable JavaScript
     * function). A {@link JsFunction} with a body is only supported as a
     * parameter of its own, not inside one of these. If the session is
     * serialized before the call is sent, a JSON tree inside a bean loses its
     * snippets.
     * </ul>
     * Note that the parameter variables can only be used in contexts where a
     * JavaScript variable can be used. You should for instance do
     * <code>'prefix' + $0</code> instead of <code>'prefix$0'</code> and
     * <code>value[$0]</code> instead of <code>value.$0</code> since JavaScript
     * variables aren't evaluated inside strings or property names.
     * <p>
     * If the element is not attached or not visible, the function call will be
     * deferred until the element is attached and visible.
     * <p>
     * The expression is sent to the browser and compiled there, which a content
     * security policy without <code>unsafe-eval</code> does not allow, so the
     * {@link ContentSecurityPolicyMode} of the application reports or refuses
     * the call. {@link #executeJs(Class)} runs JavaScript that is declared in
     * Java and collected into the bundle instead, and sends no expression.
     *
     * @param expression
     *            the JavaScript expression to invoke
     * @param parameters
     *            parameters to pass to the expression, or <code>null</code> for
     *            no parameters
     * @return a pending result that can be used to get a value returned from
     *         the expression
     * @see #executeJs(Class)
     * @since 25.0
     * @throws IllegalArgumentException
     *             if a parameter has a type that can not be sent to the
     *             browser, such as a {@link JsFunction} with a body inside a
     *             map
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, unless the string is declared in an
     *             interface marked with
     *             {@link com.vaadin.flow.js.JsStringFallback}
     */
    public PendingJavaScriptResult executeJs(String expression,
            @Nullable Object @Nullable... parameters) {
        @Nullable
        Object[] arguments = parameters == null ? new @Nullable Object[0]
                : parameters;
        JsCall fallback = JsStringFallbacks.findDeclaredCall(expression,
                arguments);
        if (fallback != null) {
            return scheduleJsCall(fallback);
        }
        ContentSecurityPolicyViolationReporter.reportStringExecuteJs(expression,
                arguments.length);
        return scheduleExecuteJs(expression, arguments);
    }

    /**
     * Asynchronously runs the JavaScript that the given interface declares in
     * the browser in the context of this element, through an implementation of
     * the interface that this method answers with: calling a method of the
     * implementation runs the JavaScript that the method declares, with the
     * arguments of the call as its parameters.
     * <p>
     * The interface is annotated with {@link JsDefinition}, which is what the
     * build finds it by, and extends {@link JsInvokers}. Each of its methods
     * declares the JavaScript it runs with {@link JsExpression}, or leaves the
     * annotation out to call the method of the same name on this element, with
     * the arguments of the call:
     *
     * <pre>
     * &#64;JsDefinition
     * public interface GreeterJs extends JsInvokers {
     *     &#64;JsExpression("window.alert($0)")
     *     void showGreeting(String greeting);
     *
     *     // Runs return this.showPopover();
     *     void showPopover();
     * }
     *
     * element.executeJs(GreeterJs.class).showGreeting("Hello");
     * </pre>
     *
     * See {@link JsCall#declaredExpression(java.lang.reflect.Method)} for which
     * methods call the element method and the JavaScript they run.
     * <p>
     * The declared JavaScript runs the way an expression given to
     * {@link #executeJs(String, Object...)} does: in an <code>async</code>
     * JavaScript method, with this element available as <code>this</code> and
     * the arguments of the call as <code>$0</code>, <code>$1</code>, and so on,
     * after pending DOM updates, and deferred while the element is not attached
     * or not visible. A method that returns {@link PendingJavaScriptResult} can
     * be used to retrieve the <code>return</code> value the same way. A method
     * that returns {@link JavaScriptResult} with a type argument, such as
     * <code>JavaScriptResult&lt;Integer&gt;</code>, hands the value to its
     * handlers already converted to that type.
     * <p>
     * What differs is that nothing about the JavaScript is decided at the call
     * site: the build collects the declarations of the JavaScript definitions
     * into the bundle, and the client runs the collected function after looking
     * it up by an identifier of the JavaScript itself. An optimized production
     * build collects only the definitions it can reach from the entry points of
     * the application; see {@link JsDefinition} for how to keep one that it
     * does not reach. No expression is sent and none is compiled in the
     * browser, so the call works under a content security policy without
     * <code>unsafe-eval</code>, and what declared the JavaScript in Java is not
     * sent to a production browser either. A method without
     * {@link JsExpression} is the exception: the JavaScript it runs is a call
     * of the method of the same name, so that name is in the bundle. When the
     * bundle lacks the JavaScript, it may be sent as a string instead, as
     * described for {@link JsDefinition}.
     * <p>
     * The scheduled invocation carries the call as a {@link JsCall}, so a
     * driver of the client side that can not run JavaScript can recognize it,
     * or run it on its own implementation of the same interface.
     * <p>
     * Every method of the interface declares JavaScript and returns
     * <code>void</code>, {@link JavaScriptResult} with a type argument that is
     * known from the interface, or {@link PendingJavaScriptResult}. The type
     * argument is known when it is a concrete type, such as
     * <code>JavaScriptResult&lt;Integer&gt;</code>, or a type variable of an
     * interface that the definition extends and binds to a concrete type, such
     * as <code>T</code> in <code>JavaScriptResult&lt;T&gt;</code> when the
     * definition extends <code>ValueJs&lt;Integer&gt;</code>. A type variable
     * of the method itself, a wildcard or a raw {@link JavaScriptResult} does
     * not say what to convert the value to, so such a method is refused. One
     * that is implemented in Java instead - a <code>default</code> or a
     * <code>static</code> method - is not what such an interface is for, so the
     * interface is refused rather than partly run in the browser.
     * <p>
     * The interface is checked when the implementation is handed out, so one
     * that can not work says so here rather than at the first call.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @return an implementation of the interface, to call the declared
     *         JavaScript through, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the type is not an interface, is not annotated with
     *             {@link JsDefinition}, also extends another marker interface,
     *             has a method that returns something other than
     *             <code>void</code>, <code>JavaScriptResult</code> or
     *             <code>PendingJavaScriptResult</code>, has a method that
     *             declares no JavaScript, has a method annotated with
     *             {@link OptionalElement}, or is annotated with
     *             {@link JsConnectorModule}, which is used through
     *             {@link #initializeConnector(Class)}
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN
     *             WARN} or
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT
     *             STRICT}, if the production bundle lacks the JavaScript of the
     *             interface
     * @since 25.4
     */
    public <T extends JsInvokers> T executeJs(Class<T> definitionType) {
        return JsDefinitionProxy.create(definitionType,
                JsDefinitionProxy.Role.ELEMENT, this::scheduleJsCall);
    }

    /**
     * Asynchronously runs the JavaScript that the given interface declares in
     * the browser, on the object that the given function resolves from this
     * element rather than on the element itself, through an implementation of
     * the interface that this method answers with.
     * <p>
     * This is for a client-side object that belongs to the element, such as a
     * connector stored in a property of it. The function is called with this
     * element as its only argument right before each call runs, and the object
     * it returns is <code>this</code> in the declared JavaScript. So a method
     * without {@link JsExpression} calls the method of the same name on that
     * object:
     *
     * <pre>
     * &#64;JsDefinition
     * public interface MyConnector extends JsInvokers {
     *     // Runs return this.doSomething($0, $1) on the connector
     *     void doSomething(String a, int b);
     * }
     *
     * &#64;JsDefinition
     * public interface ConnectorContextJs extends JsSnippets {
     *     &#64;JsExpression("return element.$connector;")
     *     &#64;JsFunctionParameterNames("element")
     *     JsFunction connector();
     * }
     *
     * JsFunction connector = JsSnippets.of(ConnectorContextJs.class)
     *         .connector();
     * getElement().executeJs(MyConnector.class, connector).doSomething("foo",
     *         42);
     * </pre>
     *
     * The object is resolved when each call runs, not when this method is
     * called, so it can be set up in the browser after the calls are made. A
     * call fails if the function returns <code>null</code> or
     * <code>undefined</code>: the error is logged in the browser and sent to a
     * handler of the result of the call.
     * <p>
     * Everything else works as described for {@link #executeJs(Class)}: the
     * element owns the calls, which are deferred while it is not attached or
     * not visible, and the interface is checked the same way.
     * <p>
     * A function that is compiled from a string, as from
     * {@link JsFunction#of(String, Object...)}, is reported or refused by the
     * {@link ContentSecurityPolicyMode} of the application. A function declared
     * by a method of a {@link JsSnippets} interface is not. When the bundle
     * lacks such a function, it may be sent as a string instead, as described
     * for {@link JsDefinition}. In production mode with the mode
     * {@link ContentSecurityPolicyMode#WARN WARN} or
     * {@link ContentSecurityPolicyMode#STRICT STRICT}, each call through the
     * returned implementation throws an {@link IllegalStateException} instead.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @param context
     *            the function that resolves the object to run the calls on from
     *            this element, not <code>null</code>
     * @return an implementation of the interface, to call the declared
     *         JavaScript through, not <code>null</code>
     * @throws IllegalArgumentException
     *             for the same reasons as {@link #executeJs(Class)}
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN
     *             WARN} or
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT
     *             STRICT}, if the production bundle lacks the JavaScript of the
     *             interface
     */
    public <T extends JsInvokers> T executeJs(Class<T> definitionType,
            JsFunction context) {
        Objects.requireNonNull(context, "Context cannot be null");
        return createContextProxy(definitionType,
                JsDefinitionProxy.Role.ELEMENT, context);
    }

    /**
     * Creates the connector that the given interface declares on this element
     * in the browser, and answers with an implementation of the interface that
     * runs its declared JavaScript on that connector.
     * <p>
     * The interface extends {@link JsInvokers} and is annotated with
     * {@link JsConnectorModule}, which names a module whose default export is
     * the connector class. Each time the browser creates a DOM node for this
     * element, it constructs the class with the node as its only argument. It
     * stores the instance in the property of the node that
     * {@link JsConnectorModule#name()} names, <code>$connector</code> by
     * default. A method without {@link JsExpression} calls the method of the
     * same name on the connector:
     *
     * <pre>
     * &#64;JsDefinition
     * &#64;JsConnectorModule("./my-connector.js")
     * public interface MyConnector extends JsInvokers {
     *     void doSomething(String a, int b);
     * }
     *
     * MyConnector connector = getElement()
     *         .initializeConnector(MyConnector.class);
     * connector.doSomething("foo", 42);
     * </pre>
     *
     * Call this once for each connector of the element, for example in the
     * constructor of the component, and keep the implementation it answers
     * with. The connector stays for as long as the element exists: nothing
     * removes it. Calling this again with the same property name fails in the
     * browser rather than here, as the server does not track which properties
     * are taken. The browser then logs an error and leaves the property as it
     * is, so the calls of the second implementation run on what the property
     * holds. Give each connector of an element its own
     * {@link JsConnectorModule#name()}.
     * <p>
     * The calls are owned by this element and deferred while it is not attached
     * or not visible, as for {@link #executeJs(Class)}. They run after the
     * connector is created, also when they are made in the same round trip as
     * this call.
     * <p>
     * There is no way to remove the connector. A connector that has to be
     * removed is created by an initializer of its own, declared as a snippet
     * that imports the class with {@link com.vaadin.flow.js.JsDefinitionImport}
     * and added with {@link #addJsInitializer(JsFunction)}, whose registration
     * removes it. Its calls are then made through
     * {@link #executeJs(Class, JsFunction)}, with an interface that is not
     * annotated with {@link JsConnectorModule}.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param connectorType
     *            the JavaScript definition of the connector, not
     *            <code>null</code>
     * @return an implementation of the interface, to call the connector
     *         through, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the interface is not annotated with
     *             {@link JsConnectorModule}, or for the same reasons as
     *             {@link #executeJs(Class)}, except that the annotation is
     *             required here rather than refused
     */
    public <T extends JsInvokers> T initializeConnector(
            Class<T> connectorType) {
        Objects.requireNonNull(connectorType, "Connector type cannot be null");
        // Checked before the initializer is added, so a definition that can
        // not work adds nothing
        T proxy = createContextProxy(connectorType,
                JsDefinitionProxy.Role.CONNECTOR,
                JsFunctions.elementProperty(JsConnectors
                        .requireConnectorModule(connectorType).name()));
        addJsInitializer(JsConnectors.createInitializer(connectorType));
        return proxy;
    }

    private <T extends JsInvokers> T createContextProxy(Class<T> definitionType,
            JsDefinitionProxy.Role role, JsFunction context) {
        return JsDefinitionProxy.create(definitionType, role,
                call -> scheduleJsCall(new JavaScriptInvocation(call, context,
                        call.getExpression(), call.parametersFor(this))));
    }

    @SuppressForbidden
    private PendingJavaScriptResult scheduleExecuteJs(String expression,
            @Nullable Object[] parameters) {

        // Wrap in a function that is applied with last parameter as "this"
        String wrappedExpression = "return (async function() { " + expression
                + "}).apply($" + parameters.length + ")";

        return scheduleJavaScriptInvocation(new JavaScriptInvocation(
                wrappedExpression, withElementAsLastParameter(parameters)));
    }

    /**
     * Schedules a call made through a JavaScript definition. The parameters are
     * the arguments of the call followed by this element, which the client
     * applies the generated function to, so there is no expression to wrap: the
     * function that the build generated is already the equivalent of the
     * wrapping that {@link #scheduleExecuteJs(String, Object[])} does around an
     * expression.
     */
    private PendingJavaScriptResult scheduleJsCall(JsCall call) {
        return scheduleJsCall(new JavaScriptInvocation(call,
                call.getExpression(), call.parametersFor(this)));
    }

    private PendingJavaScriptResult scheduleJsCall(
            JavaScriptInvocation invocation) {
        return PendingJavaScriptInvocation.schedule(getNode(), invocation);
    }

    private @Nullable Object[] withElementAsLastParameter(
            @Nullable Object[] parameters) {
        if (parameters.length == 0) {
            return new Object[] { this };
        }
        var withElement = Arrays.copyOf(parameters, parameters.length + 1);
        withElement[parameters.length] = this;
        return withElement;
    }

    /**
     * Asynchronously runs the given JavaScript expression in the browser in the
     * context of this element.
     *
     * @deprecated Use {@link #executeJs(String, Object...)} instead. This
     *             method exists only for binary compatibility.
     * @param expression
     *            the JavaScript expression to invoke
     * @param parameters
     *            parameters to pass to the expression, or <code>null</code> for
     *            no parameters
     * @return a pending result that can be used to get a value returned from
     *         the expression
     * @since 25.4
     */
    @Deprecated
    @SuppressForbidden
    public PendingJavaScriptResult executeJs(String expression,
            @Nullable Serializable @Nullable [] parameters) {
        return executeJs(expression, (Object[]) parameters);
    }

    /**
     * Registers a JavaScript initializer that runs in the browser each time a
     * client-side DOM node is created for this element, and whose returned
     * cleanup callback is invoked when that DOM node is discarded or the
     * returned registration is removed.
     * <p>
     * The expression is executed with this element as <code>this</code> and
     * parameters available as <code>$0</code>, <code>$1</code>, ... exactly
     * like {@link #executeJs(String, Object...)}. If the expression returns a
     * function, that function is stored and invoked when:
     * <ul>
     * <li>the client-side DOM node for this element is destroyed (real detach
     * where the client discarded its DOM), or</li>
     * <li>the returned {@link Registration} is removed on the server.</li>
     * </ul>
     * <p>
     * The initializer is re-run after any real re-attach (the browser receives
     * a fresh DOM node). It is <strong>not</strong> re-run for a server-side
     * detach + re-attach inside a single round trip, since the client never
     * discarded its DOM.
     * <p>
     * When the browser creates a new DOM node for this element, the initializer
     * runs before the element's other pending calls, including calls made
     * before the initializer was added. So the initializer must not depend on
     * them. This applies to an initializer added before the element is first
     * sent to the browser, such as in the component's constructor, and to every
     * re-run after a real re-attach. For an existing DOM node, adding the
     * initializer and removing the registration take effect in the order of the
     * Java calls, like any other call of the element.
     * <p>
     * Initializers of the same element run in the order they were added, with
     * one exception. An initializer added while the element is attached, in the
     * round trip in which the element is then detached, runs before the
     * element's other initializers after the next attach.
     * <p>
     * The return value is read synchronously. The expression must return a
     * function, {@code null}, or {@code undefined} (the latter being the
     * implicit value when there is no {@code return}). Returning any other
     * value, including a promise, is logged as an error on the client.
     * <p>
     * The browser compiles the expression from a string, which a Content
     * Security Policy without <code>unsafe-eval</code> blocks. Use
     * {@link #addJsInitializer(JsFunction)} with an initializer declared as a
     * snippet to run nothing compiled from a string.
     *
     * @param expression
     *            the JavaScript expression to invoke, not <code>null</code>
     * @param parameters
     *            parameters to pass to the expression, or <code>null</code> for
     *            no parameters
     * @return a registration that, when removed, invokes the cleanup callback
     *         on the client
     * @see #addJsInitializer(JsFunction)
     * @since 25.2
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, unless the string is declared in an
     *             interface marked with
     *             {@link com.vaadin.flow.js.JsStringFallback}
     */
    @SuppressForbidden
    public Registration addJsInitializer(String expression,
            @Nullable Object @Nullable... parameters) {
        Objects.requireNonNull(expression, "Expression cannot be null");
        return new ElementJsInitializerRegistration(getNode(), expression,
                parameters == null ? new @Nullable Object[0] : parameters);
    }

    /**
     * Registers a JavaScript initializer that runs in the browser each time a
     * client-side DOM node is created for this element, and whose returned
     * cleanup callback is invoked when that DOM node is discarded or the
     * returned registration is removed.
     * <p>
     * This works like {@link #addJsInitializer(String, Object...)}, but takes
     * the initializer as a function rather than as an expression. Declared as a
     * snippet by a {@link JsSnippets} interface, the function is in the
     * frontend bundle, so nothing is compiled from a string in the browser and
     * the initializer works under a Content Security Policy that does not allow
     * <code>unsafe-eval</code>:
     *
     * <pre>
     * &#64;JsDefinition
     * public interface ListenJs extends JsSnippets {
     *
     *     &#64;JsExpression("""
     *             const listener = () =&gt; this.classList.toggle($0);
     *             this.addEventListener('click', listener);
     *             return () =&gt; this.removeEventListener('click', listener);""")
     *     JsFunction toggleOnClick(String className);
     * }
     *
     * element.addJsInitializer(
     *         JsSnippets.of(ListenJs.class).toggleOnClick("active"));
     * </pre>
     * <p>
     * The function is called with this element as <code>this</code> and no
     * arguments, so a function that declares runtime arguments, with
     * {@link com.vaadin.flow.js.JsFunctionParameterNames} or
     * {@link JsFunction#withArguments(String...)}, is refused. The arguments of
     * the Java call that created the snippet are available as <code>$0</code>,
     * <code>$1</code>, &hellip; in its expression. The function must return a
     * cleanup function, <code>null</code> or <code>undefined</code>, and the
     * initializer is run and cleaned up at the same moments as one added with
     * {@link #addJsInitializer(String, Object...)}.
     *
     * @param initializer
     *            the function to run on the element, not <code>null</code>
     * @return a registration that, when removed, invokes the cleanup callback
     *         on the client
     * @throws IllegalArgumentException
     *             if the initializer declares runtime arguments
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN
     *             WARN} or
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT
     *             STRICT}, if the production bundle lacks the function of a
     *             snippet in the initializer, see
     *             {@link com.vaadin.flow.js.JsSnippets}
     * @since 25.4
     */
    public Registration addJsInitializer(JsFunction initializer) {
        Objects.requireNonNull(initializer, "Initializer cannot be null");
        // No separate check of the JsCall is needed: JsFunction.ofDeclaredCall
        // stores the names in @JsFunctionParameterNames as the argument
        // names, so this covers a snippet as well as JsFunction.of with
        // withArguments
        List<String> argumentNames = initializer.getArgumentNames();
        if (!argumentNames.isEmpty()) {
            throw new IllegalArgumentException("An initializer is called with"
                    + " no arguments, but the function declares "
                    + argumentNames
                    + " with @JsFunctionParameterNames or withArguments."
                    + " Declare the initializer without runtime arguments,"
                    + " and pass the values it needs as arguments of the"
                    + " snippet method or as captures.");
        }
        JsDefinitionProxy.requireSnippetsBundled(initializer);
        return new ElementJsInitializerRegistration(getNode(), initializer);
    }

    private PendingJavaScriptResult scheduleJavaScriptInvocation(
            JavaScriptInvocation invocation) {
        return PendingJavaScriptInvocation.schedule(getNode(), invocation);
    }

    /**
     * Attaches shadow root node.
     *
     * @return the attached shadow root
     */
    public ShadowRoot attachShadow() {
        if (getShadowRoot().isPresent()) {
            throw new IllegalStateException(
                    "The element already has shadow root");
        }
        return ShadowRoot.get(getStateProvider().attachShadow(getNode()));
    }

    /**
     * Gets the shadow root of the element, if any.
     *
     * @return an optional shadow root node, or an empty optional if no shadow
     *         root has been attached
     */
    public Optional<ShadowRoot> getShadowRoot() {
        StateNode shadowRoot = getStateProvider().getShadowRoot(getNode());
        if (shadowRoot == null) {
            return Optional.empty();
        }
        return Optional.of(ShadowRoot.get(shadowRoot));
    }

    /**
     * Binds a {@link Signal}'s value to the <code>visible</code> property of
     * this element. The visibility is set immediately with the current signal
     * value when the binding is created, and is kept synchronized with any
     * subsequent signal value changes while the element is in attached state.
     * When the element is in detached state, signal value changes have no
     * effect.
     * <p>
     * While a Signal is bound to a property, any attempt to set the visibility
     * manually with {@link #setVisible(boolean)} throws
     * {@link com.vaadin.flow.signals.BindingActiveException}. Same happens when
     * trying to bind a new Signal while one is already bound.
     * <p>
     * Example of usage:
     *
     * <pre>
     * ValueSignal&lt;Boolean&gt; signal = new ValueSignal&lt;&gt;(true);
     * Element element = new Element("span");
     * getElement().appendChild(element);
     * element.bindVisible(signal);
     * signal.set(false); // The element is set hidden
     * </pre>
     *
     * @param visibleSignal
     *            the signal to bind, not <code>null</code>
     * @return the binding, which can be used to react to updates
     * @throws BindingActiveException
     *             thrown when there is already an existing binding
     * @see #setVisible(boolean)
     * @since 25.1
     */
    // The signal value may be null. Signal<? extends @Nullable Boolean> would
    // say so, but it would break overrides of this method and change the
    // returned binding type, so the method is left unmarked instead
    @NullUnmarked
    public SignalBinding<Boolean> bindVisible(Signal<Boolean> visibleSignal) {
        Objects.requireNonNull(visibleSignal, "Signal cannot be null");
        return getStateProvider().bindVisibleSignal(this, visibleSignal);
    }

    /**
     * Sets the element visibility value.
     *
     * Also executes pending javascript invocations, if their execution was
     * requested while the element was not visible, and the element is now set
     * as visible.
     *
     * @param visible
     *            the element visibility value
     * @return this element
     */
    public Element setVisible(boolean visible) {
        getStateProvider().setVisible(getNode(), visible);
        return getSelf();
    }

    /**
     * Gets the element visibility value.
     *
     * @return {@code true} if the element is visible, {@code false} otherwise
     */
    public boolean isVisible() {
        return getStateProvider().isVisible(getNode());
    }

    /**
     * Binds a {@link Signal}'s value to the enabled state of this element. The
     * enabled state is set immediately with the current signal value when the
     * binding is created, and is kept synchronized with any subsequent signal
     * value changes while the element is in attached state. When the element is
     * in detached state, signal value changes have no effect.
     * <p>
     * While a Signal is bound to an enabled state, any attempt to set the state
     * manually with {@link #setEnabled(boolean)} throws
     * {@link com.vaadin.flow.signals.BindingActiveException}. Same happens when
     * trying to bind a new Signal while one is already bound.
     * <p>
     * Example of usage:
     *
     * <pre>
     * ValueSignal&lt;Boolean&gt; signal = new ValueSignal&lt;&gt;(true);
     * Element element = new Element("span");
     * getElement().appendChild(element);
     * element.bindEnabled(signal);
     * signal.set(false); // The element is disabled
     * </pre>
     *
     * @param enabledSignal
     *            the signal to bind, not <code>null</code>
     * @return the binding, which can be used to react to updates
     * @throws BindingActiveException
     *             thrown when there is already an existing binding
     * @see #setEnabled(boolean)
     * @since 25.1
     */
    // The signal value may be null. Signal<? extends @Nullable Boolean> would
    // say so, but it would break overrides of this method and change the
    // returned binding type, so the method is left unmarked instead
    @NullUnmarked
    public SignalBinding<Boolean> bindEnabled(Signal<Boolean> enabledSignal) {
        Objects.requireNonNull(enabledSignal, "Signal cannot be null");
        SignalBindingFeature feature = getNode()
                .getFeature(SignalBindingFeature.class);

        if (feature.hasBinding(SignalBindingFeature.ENABLED)) {
            throw new BindingActiveException();
        }

        SignalBinding<Boolean> binding = ElementEffect.bind(this, enabledSignal,
                (element, value) -> setEnabledInternal(value));
        feature.setBinding(SignalBindingFeature.ENABLED, enabledSignal);
        return binding;
    }

    private void setEnabledInternal(final @Nullable Boolean enabled) {
        boolean booleanEnabled = enabled != null ? enabled : false;
        getNode().setEnabled(booleanEnabled);

        informEnabledStateChange(booleanEnabled, this);
    }

    /**
     * Sets the enabled state of the element.
     *
     * @param enabled
     *            the enabled state
     * @return the element
     */
    public Element setEnabled(final boolean enabled) {
        getNode().getFeatureIfInitialized(SignalBindingFeature.class)
                .ifPresent(feature -> {
                    if (feature.hasBinding(SignalBindingFeature.ENABLED)) {
                        throw new BindingActiveException(
                                "setEnabled is not allowed while a binding for enabled state exists.");
                    }
                });
        setEnabledInternal(enabled);
        return getSelf();
    }

    /**
     * Get the enabled state of the element.
     * <p>
     * Object may be enabled by itself by but if its ascendant is disabled then
     * it's considered as (implicitly) disabled.
     *
     *
     * @return {@code true} if node is enabled, {@code false} otherwise
     */
    public boolean isEnabled() {
        return getNode().isEnabled();
    }

    @Override
    protected Element getSelf() {
        return this;
    }

    private void informEnabledStateChange(boolean enabled, Element element) {
        Optional<Component> componentOptional = element.getComponent();
        if (componentOptional.isPresent()) {
            Component component = componentOptional.get();
            component.onEnabledStateChanged(
                    enabled ? element.isEnabled() : false);
        }
        informChildrenOfStateChange(enabled, element);
    }

    private void informChildrenOfStateChange(boolean enabled, Element element) {
        element.getChildren().forEach(child -> {
            informEnabledStateChange(enabled, child);
        });
        if (element.getNode().hasFeature(VirtualChildrenList.class)) {
            element.getNode().getFeatureIfInitialized(VirtualChildrenList.class)
                    .ifPresent(list -> list.forEachChild(
                            node -> informEnabledStateChange(enabled,
                                    Element.get(node))));
        }
    }

    /**
     * Executes the similarly named DOM method on the client side.
     * <p>
     * This method can be called with no arguments for default browser behavior,
     * or with one or more {@link ScrollIntoViewOption} values to control
     * scrolling behavior:
     * <ul>
     * <li>{@link ScrollIntoViewOption.Behavior} - controls whether scrolling is
     * instant or smooth</li>
     * <li>{@link ScrollIntoViewOption.Block} - controls vertical alignment of
     * the element</li>
     * <li>{@link ScrollIntoViewOption.Inline} - controls horizontal alignment
     * of the element</li>
     * </ul>
     * <p>
     * Examples:
     *
     * <pre>
     * element.scrollIntoView(); // Default behavior
     * element.scrollIntoView(ScrollIntoViewOption.Behavior.SMOOTH); // Smooth
     *                                                               // scrolling
     * element.scrollIntoView(ScrollIntoViewOption.Block.END); // Scroll to
     *                                                         // bottom
     * element.scrollIntoView(ScrollIntoViewOption.Behavior.SMOOTH,
     *         ScrollIntoViewOption.Block.END,
     *         ScrollIntoViewOption.Inline.CENTER); // All options
     * </pre>
     *
     * @param options
     *            zero or more scroll options
     * @return the element
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/API/Element/scrollIntoView">Mozilla
     *      docs</a>
     * @since 25.0
     */
    public Element scrollIntoView(ScrollIntoViewOption... options) {
        ObjectNode json = ScrollIntoViewOption.buildOptions(options);
        ScrollIntoViewJs scroll = executeJs(ScrollIntoViewJs.class);
        // No options is not the same call as an empty options object, so the
        // browser is handed the one argument or none, as it was written here
        if (json == null) {
            scroll.scrollIntoView();
        } else {
            scroll.scrollIntoView(json);
        }
        return getSelf();
    }

    /**
     * Executes the similarly named DOM method on the client side.
     *
     * @deprecated Use {@link #scrollIntoView(ScrollIntoViewOption...)} instead
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/API/Element/scrollIntoView">Mozilla
     *      docs</a>
     * @param scrollOptions
     *            the scroll options to pass to the method
     * @return the element
     * @since 24.0
     */
    @Deprecated(since = "25.0", forRemoval = true)
    public Element scrollIntoView(@Nullable ScrollOptions scrollOptions) {
        ScrollIntoViewJs scroll = executeJs(ScrollIntoViewJs.class);
        if (scrollOptions == null) {
            scroll.scrollIntoView();
        } else {
            // The options are written as JavaScript by a class that is on its
            // way out, and what the browser is sent is a value rather than an
            // expression, so they are read back into the object they were
            // built from
            scroll.scrollIntoView(
                    JacksonUtils.readTree(scrollOptions.toJson()));
        }
        return getSelf();
    }

    /**
     * The JavaScript behind {@link #callJsFunction(String, Object...)}, as a
     * JavaScript definition for {@link #executeJs(Class)}.
     * <p>
     * One declaration serves every call, whatever the function is called and
     * however many arguments it takes, so the bundle carries a single function
     * for all of them and the browser is sent the name and the arguments of a
     * call rather than JavaScript that names the function.
     * 
     * @since 25.4
     */
    @JsDefinition
    public interface CallFunctionJs extends JsInvokers {

        /**
         * Calls the named function on the element, with the element as
         * <code>this</code> of a plain name and the property it is read from as
         * <code>this</code> of a dotted one, which is how a function reached
         * through a property is called in JavaScript.
         *
         * @param functionName
         *            the name of the function to call, which may contain dots
         *            to name a function on a property
         * @param arguments
         *            the arguments to pass to the function
         * @return the pending result of the call, which answers with what the
         *         function returned
         */
        @JsExpression("""
                const path = $0.split('.');
                const name = path.pop();
                let target = this;
                for (const step of path) {
                    target = target[step];
                }
                return target[name](...$1);
                """)
        PendingJavaScriptResult callFunction(String functionName,
                @Nullable Object... arguments);
    }

    /**
     * The JavaScript behind {@link #scrollIntoView(ScrollIntoViewOption...)},
     * as a JavaScript definition for {@link #executeJs(Class)}.
     * 
     * @since 25.4
     */
    @JsDefinition
    public interface ScrollIntoViewJs extends JsInvokers {

        /**
         * Scrolls the element into view the way the browser does by default,
         * deferred so that it also works on an element that was created in the
         * same response.
         */
        @JsExpression("setTimeout(() => this.scrollIntoView(), 0)")
        void scrollIntoView();

        /**
         * Scrolls the element into view with the given options, deferred so
         * that it also works on an element that was created in the same
         * response.
         *
         * @param options
         *            the options of the browser's <code>scrollIntoView</code>
         *            function
         */
        @JsExpression("setTimeout(() => this.scrollIntoView($0), 0)")
        void scrollIntoView(ObjectNode options);
    }

    /**
     * JavaScript that Flow runs on an element, as a JavaScript definition for
     * {@link #executeJs(Class)}.
     * 
     * @since 25.4
     */
    @JsDefinition
    public interface ElementJs extends JsInvokers {

        /**
         * Adds the CSS class to the element and removes it again when the
         * animation it starts has ended.
         *
         * @param className
         *            the CSS class name to flash
         * @see Element#flashClass(String)
         */
        @JsExpression("window.Vaadin.Flow.flashClass(this, $0)")
        void flashClass(String className);

        /**
         * Dispatches a <code>window-resize</code> event on the element whenever
         * the browser window is resized, with the new browser window width and
         * height (the viewport size, excluding scrollbars) as its
         * <code>w</code> and <code>h</code> properties, so that a resize can be
         * listened to on the element.
         */
        @JsExpression("""
                const el = this;
                window.addEventListener('resize', evt => {
                    const event = new Event("window-resize");
                    event.w = document.documentElement.clientWidth;
                    event.h = document.documentElement.clientHeight;
                    el.dispatchEvent(event);
                });
                """)
        void forwardWindowResize();
    }
}
