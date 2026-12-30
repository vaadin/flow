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
package com.vaadin.flow.shared;

import java.io.Serializable;

import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.dom.DebouncePhase;

/**
 * A utility class providing constants for JSON related features.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class JsonConstants implements Serializable {

    /**
     * The content type for JSON requests/responses.
     */
    public static final String JSON_CONTENT_TYPE = "application/json; charset=UTF-8";

    /**
     * Key holding id of the node affected by a change.
     */
    public static final String CHANGE_NODE = "node";

    /**
     * Key holding the type of a change.
     */
    public static final String CHANGE_TYPE = "type";

    /**
     * Change type for empty change (populate the feature on the client side
     * only).
     */
    public static final String CHANGE_TYPE_NOOP = "empty";

    /**
     * Change type for attaching nodes.
     */
    public static final String CHANGE_TYPE_ATTACH = "attach";

    /**
     * Change type for detaching nodes.
     */
    public static final String CHANGE_TYPE_DETACH = "detach";

    /**
     * Change type for list splice changes.
     */
    public static final String CHANGE_TYPE_SPLICE = "splice";

    /**
     * Change type for map put changes.
     */
    public static final String CHANGE_TYPE_PUT = "put";

    /**
     * Change type for map remove changes.
     */
    public static final String CHANGE_TYPE_REMOVE = "remove";

    /**
     * Change type for list clear changes.
     */
    public static final String CHANGE_TYPE_CLEAR = "clear";

    /**
     * Key holding the feature of a change.
     */
    public static final String CHANGE_FEATURE = "feat";

    /**
     * Key holding the feature type.
     */
    public static final String CHANGE_FEATURE_TYPE = "featType";

    /**
     * Key holding the map key of the change.
     */
    public static final String CHANGE_MAP_KEY = "key";

    /**
     * Key holding nodes to add for a splice.
     */
    public static final String CHANGE_SPLICE_ADD_NODES = "addNodes";

    /**
     * Key holding values to add for a splice.
     */
    public static final String CHANGE_SPLICE_ADD = "add";

    /**
     * Key holding the number of items to remove for a splice.
     */
    public static final String CHANGE_SPLICE_REMOVE = "remove";

    /**
     * Key holding the index of a splice.
     */
    public static final String CHANGE_SPLICE_INDEX = "index";

    /**
     * Key holding the value of a put change.
     */
    public static final String CHANGE_PUT_VALUE = "value";

    /**
     * Key holder the node value of a put change.
     */
    public static final String CHANGE_PUT_NODE_VALUE = "nodeValue";

    /**
     * Key holding the type in of messages sent from the client.
     */
    public static final String RPC_TYPE = "type";

    /**
     * Type value for events sent from the client.
     */
    public static final String RPC_TYPE_EVENT = "event";

    /**
     * Type value for navigation events from the client.
     */
    public static final String RPC_TYPE_NAVIGATION = "navigation";

    /**
     * Key holding the node in messages sent from the client.
     */
    public static final String RPC_NODE = "node";

    /**
     * Key holding the event type in event messages sent from the client.
     */
    public static final String RPC_EVENT_TYPE = "event";

    /**
     * Type value for model map synchronizations sent from the client.
     */
    public static final String RPC_TYPE_MAP_SYNC = "mSync";

    /**
     * Key holding the event data in event messages sent from the client.
     */
    public static final String RPC_EVENT_DATA = "data";

    /**
     * Key used for data related to {@link Page#executeJs(String, Object...)} in
     * UIDL messages.
     */
    public static final String UIDL_KEY_EXECUTE = "execute";

    /**
     * Key of the function to run in the constant that an invocation of declared
     * JavaScript names, in place of the expression that an invocation of an
     * expression names. The value identifies the JavaScript that the bundle
     * holds, and says nothing about the Java that declared it.
     * 
     * @since 25.4
     */
    public static final String UIDL_KEY_JS_FUNCTION = "f";

    /**
     * Key of the number of arguments an invocation of declared JavaScript
     * carries, present only when the function collects them into a rest
     * parameter and the client therefore cannot read their number off the
     * function it looks up.
     * 
     * @since 25.4
     */
    public static final String UIDL_KEY_JS_ARGUMENT_COUNT = "n";

    /**
     * Key of the flag in the constant that an invocation of declared JavaScript
     * names, present only when the invocation carries a function between the
     * arguments and the element. The client calls that function with the
     * element and runs the declared function on what it returns instead of on
     * the element.
     */
    public static final String UIDL_KEY_JS_CONTEXT = "c";

    /**
     * Key used to hold the feature id when synchronizing node values.
     */
    public static final String RPC_FEATURE = "feature";

    /**
     * Key used to hold the name of the synchronized property.
     */
    public static final String RPC_PROPERTY = "property";

    /**
     * Key used to hold the value of the synchronized property.
     */
    public static final String RPC_PROPERTY_VALUE = "value";

    /**
     * Key used to hold the location in a navigation message.
     */
    public static final String RPC_NAVIGATION_LOCATION = "location";

    /**
     * Key used to hold the state in a navigation message.
     */
    public static final String RPC_NAVIGATION_STATE = "state";

    /**
     * Key used in navigation messages triggered by a router link.
     */
    public static final String RPC_NAVIGATION_ROUTERLINK = "link";

    /**
     * Type value for events sent from the client to an event handler published
     * on the server.
     */
    public static final String RPC_PUBLISHED_SERVER_EVENT_HANDLER = "publishedEventHandler";

    /**
     * Key used to hold the server side method name in template event messages
     * sent from the client.
     */
    public static final String RPC_TEMPLATE_EVENT_METHOD_NAME = "templateEventMethodName";

    /**
     * Key used to hold the argument values for server side method call.
     *
     * @see #RPC_TEMPLATE_EVENT_METHOD_NAME
     * @see #RPC_PUBLISHED_SERVER_EVENT_HANDLER
     */
    public static final String RPC_TEMPLATE_EVENT_ARGS = "templateEventMethodArgs";

    /**
     * Key used to hold the promise id for a server side method call.
     * 
     * @since 2.2
     */
    public static final String RPC_TEMPLATE_EVENT_PROMISE = "promise";

    /**
     * Name of the $server property that is used to track pending promises. The
     * name is chosen to avoid conflicts with genuine $server method names.
     * 
     * @since 2.2
     */
    public static final String RPC_PROMISE_CALLBACK_NAME = "}p";

    /**
     * Type value for attach existing element server callback.
     *
     * @see #RPC_ATTACH_ASSIGNED_ID
     * @see #RPC_ATTACH_REQUESTED_ID
     * @see #RPC_ATTACH_TAG_NAME
     * @see #RPC_ATTACH_INDEX
     */
    public static final String RPC_ATTACH_EXISTING_ELEMENT = "attachExistingElement";

    /**
     * Type value for attach existing element server callback.
     *
     * @see #RPC_ATTACH_ASSIGNED_ID
     * @see #RPC_ATTACH_REQUESTED_ID
     * @see #RPC_ATTACH_TAG_NAME
     * @see #RPC_ATTACH_ID
     */
    public static final String RPC_ATTACH_EXISTING_ELEMENT_BY_ID = "attachExistingElementById";

    /**
     * Key used to hold requested state node identifier for attach existing
     * element request.
     */
    public static final String RPC_ATTACH_REQUESTED_ID = "attachReqId";

    /**
     * Key used to hold assigned state node identifier for attach existing
     * element request.
     */
    public static final String RPC_ATTACH_ASSIGNED_ID = "attachAssignedId";

    /**
     * Key used to hold tag name for attach existing element request.
     */
    public static final String RPC_ATTACH_TAG_NAME = "attachTagName";

    /**
     * Key used to hold index of server side element for attach existing element
     * request.
     */
    public static final String RPC_ATTACH_INDEX = "attachIndex";

    /**
     * Key used to hold id of the element for attach existing element request.
     */
    public static final String RPC_ATTACH_ID = "attachId";

    /**
     * Key used when informing the client side that the session has expired.
     */
    public static final String META_SESSION_EXPIRED = "sessionExpired";

    /**
     * Key used when the message is sent asynchronously via push channel.
     * 
     * @since 2.1.1
     */
    public static final String META_ASYNC = "async";

    /**
     * Key used to request that the client applies the changes in the message
     * within a view transition.
     * 
     * @since 25.4.1
     */
    public static final String META_VIEW_TRANSITION = "viewTransition";

    /**
     * Key holding the debounce phase for an event data map from the client.
     */
    // "for" is a reserved keyword, which means that this cannot be a valid JS
    // expression, thus eliminating the risk for an accidental collision with a
    // genuine data expression
    public static final String EVENT_DATA_PHASE = "for";

    /**
     * Character used for representing {@link DebouncePhase#LEADING}.
     */
    public static final String EVENT_PHASE_LEADING = "leading";

    /**
     * Character used for representing {@link DebouncePhase#INTERMEDIATE}.
     */
    public static final String EVENT_PHASE_INTERMEDIATE = "intermediate";

    /**
     * Character used for representing {@link DebouncePhase#TRAILING}.
     */
    public static final String EVENT_PHASE_TRAILING = "trailing";

    /**
     * Token used as an event data expression to represent that properties
     * should be synchronized. The token is chosen to avoid collisions with
     * regular event data expressions by using a character that cannot be the
     * start of a valid JS expression.
     * 
     * @since 1.3
     */
    public static final String SYNCHRONIZE_PROPERTY_TOKEN = "}";

    /**
     * Token used as an event data expression or prefix to an event data
     * expression to represent that the state node ID should be fetched for the
     * element, or its closest parent, that corresponds to {@code event.target}
     * or the element returned by the evaluated expression.
     * <p>
     * The token is chosen to avoid collisions with regular event data
     * expressions by using a character that cannot be the start of a valid JS
     * expression.
     *
     * @since 9.0
     */
    public static final String MAP_STATE_NODE_EVENT_DATA = "]";

    /**
     * Event filter that always passes. Flow sends it for a listener that has a
     * debounce but no filter, and when an element has both filtered and
     * unfiltered listeners for one event type. The client runs it without
     * compiling it, so it works under a Content Security Policy without
     * <code>unsafe-eval</code>.
     * 
     * @since 25.4
     */
    public static final String EVENT_FILTER_ALWAYS_TRUE = "1";

    /**
     * Event data expression that calls <code>preventDefault()</code> on the
     * event. The client runs it without compiling it.
     * 
     * @since 25.4
     */
    public static final String EVENT_DATA_PREVENT_DEFAULT = "event.preventDefault()";

    /**
     * Event data expression that calls <code>stopPropagation()</code> on the
     * event. The client runs it without compiling it.
     * 
     * @since 25.4
     */
    public static final String EVENT_DATA_STOP_PROPAGATION = "event.stopPropagation()";

    /**
     * Key in the settings of a declared snippet that the client runs when an
     * event occurs. The value is the id of the declared function. The settings
     * of a JavaScript expression are only its debounce settings, so they are
     * not an object and have no such key.
     * 
     * @since 25.4
     */
    public static final String EVENT_SETTINGS_FUNCTION = "f";

    /**
     * Key in the settings of a declared snippet that the client runs when an
     * event occurs, in place of {@link #EVENT_SETTINGS_FUNCTION}. The value is
     * the source of the function that the bundle would register for the
     * snippet, which the client compiles. It is sent only when the bundle lacks
     * the function and the Content Security Policy mode lets the browser
     * compile a string.
     * 
     * @since 25.5
     */
    public static final String EVENT_SETTINGS_SOURCE = "j";

    /**
     * Key in the settings of a declared snippet that the client runs when an
     * event occurs. The value is the debounce settings: <code>false</code>,
     * <code>true</code> or <code>[[timeout, phase, ...], ...]</code>.
     * 
     * @since 25.4
     */
    public static final String EVENT_SETTINGS_DEBOUNCE = "d";

    /**
     * Key in the settings of a declared snippet that the client runs when an
     * event occurs. The value is the array of captured values that the function
     * is called with. A snippet without captures does not have this key.
     * 
     * @since 25.4
     */
    public static final String EVENT_SETTINGS_CAPTURES = "c";

    /**
     * Key in the settings of a declared snippet that the client runs when an
     * event occurs. The value is the name of a method of the event:
     * <code>preventDefault</code> or <code>stopPropagation</code>. The client
     * calls the method when the snippet returns a truthy value.
     * 
     * @since 25.4
     */
    public static final String EVENT_SETTINGS_SIDE_EFFECT = "s";

    /**
     * Starts the key of a declared snippet that the client runs when an event
     * occurs. No JavaScript expression starts with <code>@</code>, so the key
     * of a snippet is never equal to the key of an expression. An
     * {@link com.vaadin.flow.component.EventData} value or a
     * {@link com.vaadin.flow.component.DomEvent#filter()} that the build puts
     * into the bundle has snippet settings too, but its key is the expression,
     * which the client compiles when the bundle has no function for it.
     * 
     * @since 25.4
     */
    public static final String EVENT_SNIPPET_KEY_PREFIX = "@";

    /**
     * Key in the settings of a declared snippet that the client runs when an
     * event occurs. The value is <code>true</code> when the snippet returns a
     * DOM node that the client sends as the id of the closest state node, like
     * for the keys that start with {@link #MAP_STATE_NODE_EVENT_DATA}. A
     * snippet that returns any other value does not have this key.
     * 
     * @since 25.4
     */
    public static final String EVENT_SETTINGS_MAP_ELEMENT = "e";

    /**
     * RPC type value used for return channel messages.
     * 
     * @since 2.0
     */
    public static final String RPC_TYPE_CHANNEL = "channel";

    /**
     * Key for the channel id in return channel messages.
     * 
     * @since 2.0
     */
    public static final String RPC_CHANNEL = "channel";

    /**
     * Key for the arguments array in return channel messages.
     * 
     * @since 2.0
     */
    public static final String RPC_CHANNEL_ARGUMENTS = "args";

}
