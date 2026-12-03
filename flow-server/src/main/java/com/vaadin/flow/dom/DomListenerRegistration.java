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

import java.beans.IntrospectionException;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import tools.jackson.core.type.TypeReference;

import com.vaadin.flow.function.SerializableRunnable;
import com.vaadin.flow.internal.BeanUtil;
import com.vaadin.flow.internal.SuppressForbidden;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.ContentSecurityPolicyViolationException;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.shared.Registration;

/**
 * A registration for configuring or removing a DOM event listener added to an
 * element.
 *
 * @see Element#addEventListener(String, DomEventListener)
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public interface DomListenerRegistration extends Registration {

    /**
     * Add a JavaScript expression for extracting event data. When an event is
     * fired in the browser, the expression is evaluated and its value is sent
     * back to the server. The expression is evaluated in a context where
     * <code>element</code> refers to this element and <code>event</code> refers
     * to the fired event. If multiple expressions are defined for the same
     * event, their order of execution is undefined.
     * <p>
     * The result of the evaluation is available in
     * {@link DomEvent#getEventData()} with the expression as the key in the
     * JSON object. An expression might be e.g.
     *
     * <ul>
     * <li><code>element.value</code> the get the value of an input element for
     * a change event.
     * <li><code>event.button === 0</code> to get true for click events
     * triggered by the primary mouse button.
     * </ul>
     * <p>
     * A property path, which is <code>event</code> or <code>element</code>
     * followed by property names separated with <code>.</code> or
     * <code>?.</code>, such as <code>event.detail.value</code>, is read in the
     * browser without compiling it. Any other expression is compiled by the
     * browser from a string, so it does not work with a Content Security Policy
     * that does not allow <code>unsafe-eval</code>. To get such event data
     * without that, declare it in a {@link com.vaadin.flow.js.JsSnippets}
     * interface and use {@link #addEventData(DomEventData)}.
     *
     * @param eventData
     *            definition for data that should be passed back to the server
     *            together with the event, not <code>null</code>
     * @return this registration, for chaining
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, unless the expression is a property
     *             path or is listed in
     *             {@link com.vaadin.flow.js.JsStringFallback#eventData()}
     * @see #addEventDataElementPath(String) for mapping an element
     * @see #mapEventTargetElement() to map the {@code event.target} to an
     *      element
     * @deprecated JavaScript that is sent as a string is compiled by the
     *             browser. Use {@link #addEventDataPath(String)} for a property
     *             path, a {@link DomEventData} with
     *             {@link #addEventData(DomEventData)} for any other expression,
     *             and {@link #preventDefault()} or {@link #stopPropagation()}
     *             instead of calling them in an expression.
     */
    @Deprecated(since = "25.4")
    DomListenerRegistration addEventData(String eventData);

    /**
     * Adds a property path for extracting event data. When an event is fired in
     * the browser, the browser reads the value at the path and sends it back to
     * the server. The path is <code>event</code>, which refers to the fired
     * event, or <code>element</code>, which refers to this element, followed by
     * property names that each start with <code>.</code> or <code>?.</code>,
     * for example <code>event.detail.value</code> or
     * <code>event.detail?.originalEvent.pageX</code>.
     * <p>
     * The value is available in {@link DomEvent#getEventData()} with the path
     * as the key in the JSON object. The browser reads the path without
     * compiling anything, so this also works with a Content Security Policy
     * that does not allow <code>unsafe-eval</code>. To get data that is not a
     * property path, declare it in a {@link com.vaadin.flow.js.JsSnippets}
     * interface and use {@link #addEventData(DomEventData)}.
     *
     * @param path
     *            the property path of the data to send to the server together
     *            with the event, not <code>null</code>
     * @return this registration, for chaining
     * @throws IllegalArgumentException
     *             if the path is not a property path
     * @see #addEventDataElementPath(String) for mapping an element
     * @since 25.4
     */
    default DomListenerRegistration addEventDataPath(String path) {
        return addEventDataEntry(requirePropertyPath(path));
    }

    /**
     * Adds declared JavaScript that gets data from the event. When the event
     * occurs in the browser, the browser runs the declared expression with the
     * DOM <code>event</code> and this <code>element</code>. It sends the value
     * to the server together with the event. Read the value with
     * {@link DomEvent#getEventData(DomEventData)}:
     *
     * <pre>
     * DomEventData&lt;String&gt; label = JS.attribute("data-label");
     * button.getElement()
     *         .addEventListener("click",
     *                 event -&gt; show(event.getEventData(label)))
     *         .addEventData(label);
     * </pre>
     * <p>
     * The browser does not compile any JavaScript from a string, unlike with
     * {@link #addEventData(String)}. So this also works with a Content Security
     * Policy that does not allow <code>unsafe-eval</code>.
     * <p>
     * Event data of type <code>DomEventData&lt;Element&gt;</code> returns a DOM
     * node. The browser sends the closest element that the server knows, and
     * {@link DomEvent#getEventDataElement(DomEventData)} returns it, like
     * {@link #addEventDataElement(String)} does for an expression.
     *
     * @param eventData
     *            the event data to send, not <code>null</code>
     * @return this registration, for chaining
     * @see DomEventData
     * @since 25.4
     */
    default DomListenerRegistration addEventData(DomEventData<?> eventData) {
        /*
         * Dummy backwards compatibility implementation to keep old custom code
         * compiling.
         */
        throw new UnsupportedOperationException();
    }

    /**
     * Sets a JavaScript expression that is used for filtering events to this
     * listener. When an event is fired in the browser, the expression is
     * evaluated and an event is sent to the server only if the expression value
     * is <code>true</code>-ish according to JavaScript type coercion rules. The
     * expression is evaluated in a context where <code>element</code> refers to
     * this element and <code>event</code> refers to the fired event.
     * <p>
     * An expression might be e.g. <code>event.button === 0</code> to only
     * forward events triggered by the primary mouse button.
     * <p>
     * Any previous filter for this registration is discarded, also one set with
     * {@link #setFilterExpression(DomEventFilter)}.
     * <p>
     * A property path, which is <code>event</code> or <code>element</code>
     * followed by property names separated with <code>.</code> or
     * <code>?.</code>, such as <code>event.isTrusted</code>, is read in the
     * browser without compiling it. Any other expression is compiled by the
     * browser from a string, so it does not work with a Content Security Policy
     * that does not allow <code>unsafe-eval</code>. Many filters can be written
     * as a path, as the value only has to be truthy: for example
     * <code>event.key?.length</code> passes the same events as
     * <code>typeof(event.key) === 'string' &amp;&amp; event.key.length &gt;
     * 0</code>. To filter events in other ways, declare the filter in a
     * {@link com.vaadin.flow.js.JsSnippets} interface and use
     * {@link #setFilterExpression(DomEventFilter)}. The
     * {@link com.vaadin.flow.component.DomEvent#filter()} of a component event
     * is put into the frontend bundle when the application is built instead.
     *
     * @param filter
     *            the JavaScript filter expression, or <code>null</code> to
     *            clear the filter
     * @return this registration, for chaining
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, unless the filter is a property path or
     *             is listed in
     *             {@link com.vaadin.flow.js.JsStringFallback#filters()}
     * @deprecated JavaScript that is sent as a string is compiled by the
     *             browser. Use {@link #setFilterPath(String)} for a property
     *             path, such as <code>event.isTrusted</code>. For any other
     *             filter, such as <code>event.button === 0</code>, declare a
     *             {@link DomEventFilter} in a
     *             {@link com.vaadin.flow.js.JsSnippets} interface and set it
     *             with {@link #setFilterExpression(DomEventFilter)}.
     */
    @Deprecated(since = "25.5")
    DomListenerRegistration setFilter(String filter);

    /**
     * Sets a property path that is used for filtering events to this listener.
     * When an event is fired in the browser, the browser reads the value at the
     * path and sends the event to the server only if the value is truthy. The
     * path is <code>event</code>, which refers to the fired event, or
     * <code>element</code>, which refers to this element, followed by property
     * names that each start with <code>.</code> or <code>?.</code>, for example
     * <code>event.isTrusted</code> or <code>event.key?.length</code>.
     * <p>
     * The browser reads the path without compiling anything, so this also works
     * with a Content Security Policy that does not allow
     * <code>unsafe-eval</code>. To filter events in other ways, declare the
     * filter in a {@link com.vaadin.flow.js.JsSnippets} interface and use
     * {@link #setFilterExpression(DomEventFilter)}.
     * <p>
     * Any previous filter for this registration is discarded, also one set with
     * {@link #setFilterExpression(DomEventFilter)}. {@link #getFilter()}
     * returns the path.
     *
     * @param path
     *            the property path of the filter, or <code>null</code> to clear
     *            the filter
     * @return this registration, for chaining
     * @throws IllegalArgumentException
     *             if the path is not a property path
     */
    @SuppressForbidden
    default DomListenerRegistration setFilterPath(String path) {
        return setFilter(path == null ? null
                : requirePropertyPath(path, "Event filter path",
                        "Declare other filters in a JsSnippets interface and set them as a DomEventFilter."));
    }

    /**
     * Sets declared JavaScript that filters the events for this listener. When
     * the event occurs in the browser, the browser runs the declared expression
     * with the DOM <code>event</code> and this <code>element</code>. It sends
     * the event to the server only if the expression returns a truthy value:
     *
     * <pre>
     * field.getElement().addEventListener("keydown", event -&gt; submit())
     *         .setFilterExpression(JS.isKey("Enter"));
     * </pre>
     * <p>
     * The browser does not compile any JavaScript from a string, unlike with
     * {@link #setFilter(String)}. So this also works with a Content Security
     * Policy that does not allow <code>unsafe-eval</code>.
     * <p>
     * Any previous filter for this registration is discarded, also one set with
     * {@link #setFilterPath(String)} or {@link #setFilter(String)}.
     *
     * @param filter
     *            the filter, or <code>null</code> to clear the filter
     * @return this registration, for chaining
     * @see DomEventFilter
     * @since 25.4
     */
    default DomListenerRegistration setFilterExpression(DomEventFilter filter) {
        /*
         * Dummy backwards compatibility implementation to keep old custom code
         * compiling.
         */
        throw new UnsupportedOperationException();
    }

    /**
     * Gets the currently set filter expression.
     * <p>
     * Returns <code>null</code> for a filter set with
     * {@link #setFilterExpression(DomEventFilter)}, because such a filter has
     * no expression.
     *
     * @see #setFilterPath(String)
     * @see #setFilter(String)
     *
     * @return the current filter expression, or <code>null</code> if no filter
     *         is in use
     */
    String getFilter();

    /**
     * Configure whether this listener will be called even in cases when the
     * element is disabled.
     * <p>
     * When used in combination with {@link #synchronizeProperty(String)}, the
     * most permissive update mode for the same property will be effective. This
     * means that there might be unexpected property updates for a disabled
     * component if multiple parties independently configure different aspects
     * for the same component. This is based on the assumption that if a
     * property is explicitly safe to update for disabled components in one
     * context, then the nature of that property is probably such that it's also
     * safe to update in other contexts.
     *
     * @param disabledUpdateMode
     *            controls RPC communication from the client side to the server
     *            side when the element is disabled, not {@code null}
     *
     * @return this registration, for chaining
     */
    DomListenerRegistration setDisabledUpdateMode(
            DisabledUpdateMode disabledUpdateMode);

    /**
     * Configures the debouncing phases for which this listener should be
     * triggered. Debouncing is disabled and the set phases are ignored if
     * <code>timeout</code> is set to 0 (the default).
     * <p>
     * This methods overrides the settings previously set through
     * {@link #debounce(int)}, {@link #throttle(int)} or
     * {@link #debounce(int, DebouncePhase, DebouncePhase...)}.
     * <p>
     * The tested and supported combinations of phases are:
     *
     * <dl>
     * <dt>DebouncePhase.TRAILING</dt>
     * <dd>The server side is notified once after the event hasn't been
     * triggered within the timeout. For example only the last keydown event is
     * fired if a person continuously types without pauses longer than the
     * timeout. This is the most commonly used mode. There is
     * {@link #debounce(int)} shorthand for this mode.</dd>
     * <dt>DebouncePhase.LEADING</dt>
     * <dd>In this case you only get notified of this event once right away on
     * the server side. Other events of the same type will be ignored until the
     * timeout has passed.</dd>
     * <dt>DebouncePhase.LEADING + DebouncePhase.TRAILING</dt>
     * <dd>This works like with the basic DebouncePhase.TRAILING, but in
     * addition the first event of the burst gets reported rightaway. This is
     * good if your want normal debouncing, but you are also interested to know
     * if the user input has started.</dd>
     * <dt>DebouncePhase.TIMEOUT</dt>
     * <dd>In this case the listener is triggered only after the given timeout.
     * If there are multiple events during that period, only the last one is
     * reported.</dd>
     * <dt>DebouncePhase.LEADING + DebouncePhase.TIMEOUT</dt>
     * <dd>In this case the listener is triggered when an event burst starts,
     * but afterwards only after the given timeout has passed. There is
     * {@link #throttle(int)} shorthand for this mode.</dd>
     * </dl>
     * <p>
     * In case another event in the UI triggers a "server roundtrip" from the
     * client-side, events possibly queued by the debouncer are fired before
     * that. Thus, events may occur before than expected. Also in the otherway
     * around, due to the client-server nature of the web apps, events may
     * arrive bit late. Do not expect debouncing to be perfectly deterministic!
     * <p>
     * Also note that due to the client-side implementation, de-bounce settings
     * are global for keys formed of "element-to-event-type-to-timeout".
     * Behavior is unspecified if you configure multiple debouncing rules for
     * the same event on the same element.
     *
     * @see DebouncePhase
     *
     * @param timeout
     *            the debounce timeout in milliseconds, or 0 to disable
     *            debouncing
     * @param firstPhase
     *            the first phase to use. If you are interested about the first
     *            event in the burst, you should give DebouncePhase.TRAILING as
     *            a parameter here. Otherwise either DebouncePhase.TRAILING or
     *            DebouncePhase.INTERMEDIATE.
     * @param rest
     *            any remaining phases to use. In practice, only either
     *            DebouncePhase.TRAILING and DebouncePhase.INTERMEDIATE should
     *            be given here, if DebouncePhase.LEADING is given as a
     *            firstPhase.
     * @return this registration, for chaining
     */
    // (first, ... rest) looks slightly weird, but is needed for EnumSet.of
    DomListenerRegistration debounce(int timeout, DebouncePhase firstPhase,
            DebouncePhase... rest);

    /**
     * Configures this listener to be notified only when at least
     * <code>timeout</code> milliseconds has passed since the last time the
     * event was triggered. This is useful for cases such as text input where
     * it's only relevant to know the result once the user stops typing.
     * <p>
     * This is a shorthand for
     * {@link #debounce(int, DebouncePhase, DebouncePhase...)} with only
     * DebouncePhase.TRAILING specified. See
     * {@link #debounce(int, DebouncePhase, DebouncePhase...)} for complete
     * documentation!
     *
     * @param timeout
     *            the debounce timeout in milliseconds, or 0 to disable
     *            debouncing
     * @return this registration, for chaining
     */
    default DomListenerRegistration debounce(int timeout) {
        return debounce(timeout, DebouncePhase.TRAILING);
    }

    /**
     * Configures this listener to not be notified more often than
     * <code>period</code> milliseconds.
     * <p>
     * Throttling is disabled if the <code>period</code> is set to 0.
     * <p>
     * This is a shorthand for
     * {@link #debounce(int, DebouncePhase, DebouncePhase...)} with
     * DebouncePhase.LEADING and DebouncePhase.INTERMEDIATE specified. See
     * {@link #debounce(int, DebouncePhase, DebouncePhase...)} for complete
     * documentation!
     *
     * @param period
     *            the minimum period between listener invocations, or 0 to
     *            disable throttling
     * @return this registration, for chaining
     */
    default DomListenerRegistration throttle(int period) {
        return debounce(period, DebouncePhase.LEADING,
                DebouncePhase.INTERMEDIATE);
    }

    /**
     * Gets the debounce timeout that is configured by debounce or throttle.
     *
     * @see #debounce(int, DebouncePhase, DebouncePhase...)
     * @see #debounce(int)
     * @see #throttle(int)
     *
     * @return timeout in milliseconds, or <code>0</code> if debouncing is
     *         disabled
     * @since 2.0
     */
    default int getDebounceTimeout() {
        /*
         * Dummy backwards compatibility implementation to keep old custom code
         * compiling.
         */
        throw new UnsupportedOperationException();
    }

    /**
     * Gets the debouncing phases for which this listener should be triggered.
     *
     * @see #debounce(int, DebouncePhase, DebouncePhase...)
     * @see #debounce(int)
     * @see #throttle(int)
     *
     * @return debounce phases
     * @since 2.0
     */
    default Set<DebouncePhase> getDebouncePhases() {
        /*
         * Dummy backwards compatibility implementation to keep old custom code
         * compiling.
         */
        throw new UnsupportedOperationException();
    }

    /**
     * Gets the event type that the listener is registered for.
     *
     * @return DOM event type of the listener
     * @since 2.0
     */
    default String getEventType() {
        /*
         * Dummy backwards compatibility implementation to keep old custom code
         * compiling.
         */
        throw new UnsupportedOperationException();
    }

    /**
     * Adds a handler that will be run when this registration is removed.
     *
     * @param unregisterHandler
     *            the handler to run when the registration is removed, not
     *            <code>null</code>
     * @return this registration, for chaining
     *
     * @since 1.3
     */
    default DomListenerRegistration onUnregister(
            SerializableRunnable unregisterHandler) {
        /*
         * Dummy backwards compatibility implementation to keep old custom code
         * compiling, even though custom implementations won't work with the new
         * addPropertyListener overload that uses this method.
         */
        throw new UnsupportedOperationException();
    }

    /**
     * Marks that the DOM event of this registration should trigger
     * synchronization for the given property.
     *
     * @param propertyName
     *            the name of the property to synchronize, not <code>null</code>
     *            or <code>""</code>
     * @return this registration, for chaining
     * @since 1.3
     */
    default DomListenerRegistration synchronizeProperty(String propertyName) {
        if (propertyName == null || propertyName.isEmpty()) {
            throw new IllegalArgumentException("Property name must be given");
        }
        return addEventDataEntry(
                JsonConstants.SYNCHRONIZE_PROPERTY_TOKEN + propertyName);
    }

    /**
     * Marks that the DOM event should map the {@code event.target} to the
     * closest corresponding {@link Element} on the server side, to be returned
     * by {@link DomEvent#getEventTarget()}.
     *
     * @return this registration, for chaining
     * @since 9.0
     */
    default DomListenerRegistration mapEventTargetElement() {
        return addEventDataEntry(JsonConstants.MAP_STATE_NODE_EVENT_DATA);
    }

    /**
     * Add a JavaScript expression for extracting an element as event data. When
     * an event is fired in the browser, the expression is evaluated and if it
     * returns an element from DOM, the server side element or closest parent
     * element is sent to server side. The expression is evaluated in a context
     * where <code>element</code> refers to this element and <code>event</code>
     * refers to the fired event. If multiple expressions are defined for the
     * same event, their order of execution is undefined.
     * <p>
     * The result of the evaluation is available in
     * {@link DomEvent#getEventDataElement(String)} with the expression as the
     * key in the JSON object.
     * <p>
     * In case you want to get the {@code event.target} element to the server
     * side, use the {@link #mapEventTargetElement()} method to get it mapped
     * and the {@link DomEvent#getEventTarget()} to fetch the element.
     * <p>
     * A property path, which is <code>event</code> or <code>element</code>
     * followed by property names separated with <code>.</code> or
     * <code>?.</code>, such as <code>event.target.parentElement</code>, is read
     * in the browser without compiling it. Any other expression is compiled by
     * the browser from a string, so it does not work with a Content Security
     * Policy that does not allow <code>unsafe-eval</code>. To get such an
     * element without that, declare <code>DomEventData&lt;Element&gt;</code> in
     * a {@link com.vaadin.flow.js.JsSnippets} interface and use
     * {@link #addEventData(DomEventData)}.
     *
     * @param eventData
     *            definition for element that should be passed back to the
     *            server together with the event, not <code>null</code>
     * @return this registration, for chaining
     * @since 9.0
     * @see #mapEventTargetElement() to map the {@code event.target} to an
     *      element
     * @deprecated JavaScript that is sent as a string is compiled by the
     *             browser. Use {@link #addEventDataElementPath(String)} for a
     *             property path, such as
     *             <code>event.target.parentElement</code>. For any other
     *             expression, such as <code>event.composedPath()[0]</code>,
     *             declare <code>DomEventData&lt;Element&gt;</code> in a
     *             {@link com.vaadin.flow.js.JsSnippets} interface, add it with
     *             {@link #addEventData(DomEventData)} and read it with
     *             {@link DomEvent#getEventDataElement(DomEventData)}.
     */
    @Deprecated(since = "25.4")
    default DomListenerRegistration addEventDataElement(String eventData) {
        Objects.requireNonNull(eventData);
        return addEventDataElementEntry(eventData);
    }

    /**
     * Adds a property path for extracting an element as event data. When an
     * event is fired in the browser, the browser reads the value at the path
     * and if it is an element from DOM, the server side element or closest
     * parent element is sent to server side. The path is <code>event</code>,
     * which refers to the fired event, or <code>element</code>, which refers to
     * this element, followed by property names that each start with
     * <code>.</code> or <code>?.</code>, for example
     * <code>event.target.parentElement</code>.
     * <p>
     * The element is available in {@link DomEvent#getEventDataElement(String)}
     * with the path as the key. The browser reads the path without compiling
     * anything, so this also works with a Content Security Policy that does not
     * allow <code>unsafe-eval</code>.
     * <p>
     * In case you want to get the {@code event.target} element to the server
     * side, use the {@link #mapEventTargetElement()} method to get it mapped
     * and the {@link DomEvent#getEventTarget()} to fetch the element.
     *
     * @param path
     *            the property path of the element to send to the server
     *            together with the event, not <code>null</code>
     * @return this registration, for chaining
     * @throws IllegalArgumentException
     *             if the path is not a property path
     * @see #mapEventTargetElement() to map the {@code event.target} to an
     *      element
     * @since 25.4
     */
    default DomListenerRegistration addEventDataElementPath(String path) {
        return addEventDataElementEntry(requirePropertyPath(path));
    }

    /**
     * Adds an element to map to its server-side element as event data.
     *
     * @param eventData
     *            the property path or expression of the element, not
     *            <code>null</code>
     * @return this registration, for chaining
     */
    private DomListenerRegistration addEventDataElementEntry(String eventData) {
        // ComponentEventBusUtil has a copy of this mapping for component event
        // data, update it as well when changing the mapping here
        // optimizing this case as it is quite trivial
        if (Objects.equals(eventData, "event.target")) {
            return mapEventTargetElement();
        } else {
            return addEventDataEntry(
                    JsonConstants.MAP_STATE_NODE_EVENT_DATA + eventData);
        }
    }

    /**
     * Adds an internal token or a property path as event data. Not through
     * {@link #addEventData(String)}, which is deprecated for JavaScript
     * expressions, since the browser reads these without compiling anything.
     *
     * @param eventData
     *            the token or property path, not <code>null</code>
     * @return this registration, for chaining
     */
    // Also gets the expressions of the deprecated addEventDataElement(String)
    @SuppressForbidden
    private DomListenerRegistration addEventDataEntry(String eventData) {
        ElementListenerMap.addEventData(this, List.of(eventData));
        return this;
    }

    /**
     * Checks that the given string is a property path of event data.
     *
     * @param path
     *            the string to check, not <code>null</code>
     * @return the given path
     * @throws IllegalArgumentException
     *             if the string is not a property path
     */
    private static String requirePropertyPath(String path) {
        return requirePropertyPath(path, "Event data path",
                "Declare other event data in a JsSnippets interface and add it as a DomEventData.");
    }

    /**
     * Checks that the given string is a property path that the browser reads
     * without compiling it.
     *
     * @param path
     *            the string to check, not <code>null</code>
     * @param name
     *            what the path is, for the message when it is <code>null</code>
     * @param alternative
     *            what to do instead, for the message when it is not a property
     *            path
     * @return the given path
     * @throws IllegalArgumentException
     *             if the string is not a property path
     */
    private static String requirePropertyPath(String path, String name,
            String alternative) {
        Objects.requireNonNull(path, name + " cannot be null");
        if (!ElementListenerMap.isPropertyPath(path)) {
            throw new IllegalArgumentException("'" + path
                    + "' is not a property path, which is 'event' or 'element' followed by property names that each start with '.' or '?.'. "
                    + alternative);
        }
        return path;
    }

    /**
     * Stops propagation of the event to upper level DOM elements.
     * <p>
     * When used with {@link #setFilterPath(String)},
     * {@link #setFilterExpression(DomEventFilter)} or
     * {@link #setFilter(String)}, stopPropagation will only be called when the
     * filter condition is met. For example, if you set a filter for specific
     * keys, stopPropagation will only apply to those keys.
     * <p>
     * Nothing is compiled from a string in the browser, unless the filter is
     * set with {@link #setFilter(String)}. So without a filter, or with a
     * property path or a {@link DomEventFilter}, this works under a Content
     * Security Policy without <code>unsafe-eval</code>.
     *
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/API/Event/stopPropagation">MDN
     *      docs for related JS DOM API</a>
     *
     * @return the DomListenerRegistration for further configuration
     * @since 24.2
     */
    default public DomListenerRegistration stopPropagation() {
        addEventDataEntry(JsonConstants.EVENT_DATA_STOP_PROPAGATION);
        return this;
    };

    /**
     * Tries to prevent the default behavior of the event in the browser, such
     * as shortcut action on key press or context menu on "right click". This
     * might not be possible for some events.
     * <p>
     * When used with {@link #setFilterPath(String)},
     * {@link #setFilterExpression(DomEventFilter)} or
     * {@link #setFilter(String)}, preventDefault will only be called when the
     * filter condition is met. For example, if you set a filter for specific
     * keys, preventDefault will only apply to those keys.
     * <p>
     * Nothing is compiled from a string in the browser, unless the filter is
     * set with {@link #setFilter(String)}. So without a filter, or with a
     * property path or a {@link DomEventFilter}, this works under a Content
     * Security Policy without <code>unsafe-eval</code>.
     *
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/API/Event/preventDefault">MDN
     *      docs for related JS DOM API</a>
     *
     * @return the DomListenerRegistration for further configuration
     * @since 24.2
     */
    default public DomListenerRegistration preventDefault() {
        addEventDataEntry(JsonConstants.EVENT_DATA_PREVENT_DEFAULT);
        return this;
    }

    /**
     * Automatically adds event data expressions for all properties of the given
     * class. This method uses Java Bean introspection to discover the
     * properties of the class and adds event data expressions for each field
     * path.
     * <p>
     * This is particularly useful with Java records that mirror the JavaScript
     * event structure. For example:
     *
     * <pre>
     * record MouseEventData(EventDetails event) {
     *     record EventDetails(int button, int clientX, int clientY) {
     *     }
     * }
     *
     * element.addEventListener("click", e -&gt; {
     *     MouseEventData data = e.getEventData(MouseEventData.class);
     *     System.out.println("Button: " + data.event().button());
     * }).addEventData(MouseEventData.class);
     * </pre>
     *
     * The above will automatically add event data expressions for
     * {@code event.button}, {@code event.clientX} and {@code event.clientY}.
     * {@link DomEvent#getEventData(Class)} decodes the values of these
     * expressions back into the nested structure of the class.
     * <p>
     * Each property path is evaluated as a JavaScript expression in the
     * browser, where {@code event} and {@code element} are the only local
     * variables besides the browser's global objects such as {@code window}. If
     * a top-level property is none of these, such as {@code type}, its
     * expression throws an error in the browser and the event is not sent to
     * the server at all. The event type does not need an expression, it is
     * available through {@link DomEvent#getType()}. A path that is not a
     * property path that {@link #addEventDataPath(String)} accepts, such as one
     * with a non-ASCII property name, is compiled by the browser, so it does
     * not work with a Content Security Policy that does not allow
     * <code>unsafe-eval</code>.
     *
     * @param type
     *            the class whose properties should be captured from the event
     *            data, not <code>null</code>
     * @return this registration, for chaining
     * @see #addEventDataPath(String)
     * @since 25.0
     */
    @SuppressForbidden
    default DomListenerRegistration addEventData(Class<?> type) {
        if (type == null) {
            throw new IllegalArgumentException("Type cannot be null");
        }
        try {
            // Not checked as property paths, see addEventDetail(Class)
            ElementListenerMap.addEventData(this,
                    BeanUtil.getBeanPropertyPaths(type));
        } catch (IntrospectionException e) {
            throw new IllegalArgumentException(
                    "Failed to introspect type: " + type.getName(), e);
        }
        return this;
    }

    /**
     * Automatically adds event data expressions for all properties of the type
     * specified by the given type reference. This method uses Java Bean
     * introspection to discover the properties and adds event data expressions
     * for each field path.
     * <p>
     * For generic types like {@code List<MyBean>}, this method will attempt to
     * extract the raw class type for introspection.
     *
     * @param typeReference
     *            the type reference whose properties should be captured from
     *            the event data, not <code>null</code>
     * @return this registration, for chaining
     * @see #addEventDataPath(String)
     * @since 25.0
     */
    default DomListenerRegistration addEventData(
            TypeReference<?> typeReference) {
        if (typeReference == null) {
            throw new IllegalArgumentException("Type reference cannot be null");
        }
        // Extract raw class from TypeReference
        Class<?> rawType = extractRawType(typeReference);

        if (rawType != null) {
            addEventData(rawType);
        }
        return this;
    }

    /**
     * Helper method to extract the raw class from a TypeReference.
     *
     * @param typeReference
     *            the type reference to extract from
     * @return the raw class, or null if it cannot be extracted
     */
    private static Class<?> extractRawType(TypeReference<?> typeReference) {
        if (typeReference.getType() instanceof Class) {
            return (Class<?>) typeReference.getType();
        } else if (typeReference
                .getType() instanceof java.lang.reflect.ParameterizedType) {
            java.lang.reflect.ParameterizedType paramType = (java.lang.reflect.ParameterizedType) typeReference
                    .getType();
            if (paramType.getRawType() instanceof Class) {
                return (Class<?>) paramType.getRawType();
            }
        }
        return null;
    }

    /**
     * Adds the {@code event.detail} property to the event data. This is a
     * convenience method equivalent to
     * {@code addEventDataPath("event.detail")}.
     * <p>
     * The {@code event.detail} property is commonly used in custom events to
     * pass event-specific data. The returned detail object can be retrieved on
     * the server side using {@link DomEvent#getEventDetail(Class)} or
     * {@link DomEvent#getEventDetail(TypeReference)}.
     * <p>
     * Example usage:
     *
     * <pre>
     * record RgbColor(int r, int g, int b) {
     * }
     *
     * element.addEventListener("color-change", e -&gt; {
     *     RgbColor newValue = e.getEventDetail(RgbColor.class);
     *     setModelValue(newValue, true);
     * }).addEventDetail();
     * </pre>
     *
     * @return this registration, for chaining
     * @see DomEvent#getEventDetail(Class)
     * @see DomEvent#getEventDetail(TypeReference)
     * @since 25.0
     */
    default DomListenerRegistration addEventDetail() {
        return addEventDataPath("event.detail");
    }

    /**
     * Adds specific properties from the {@code event.detail} object to the
     * event data based on the given class structure. Only the properties
     * defined in the class will be included, reducing data transfer.
     * <p>
     * This method uses Java Bean introspection to discover the properties of
     * the class and adds event data expressions for each property path within
     * {@code event.detail}.
     * <p>
     * Example usage:
     *
     * <pre>
     * record RgbColor(int r, int g, int b) {
     * }
     *
     * element.addEventListener("color-change", e -&gt; {
     *     RgbColor color = e.getEventDetail(RgbColor.class);
     *     setModelValue(color, true);
     * }).addEventDetail(RgbColor.class);
     * </pre>
     *
     * This will add expressions for {@code event.detail.r},
     * {@code event.detail.g}, and {@code event.detail.b}, rather than sending
     * the entire {@code event.detail} object. Nested properties get nested
     * paths, e.g. {@code event.detail.color.r} for a {@code color} property of
     * type {@code RgbColor}, and {@link DomEvent#getEventDetail(Class)} decodes
     * them back into the nested structure of the class.
     *
     * @param type
     *            the class whose properties should be captured from
     *            event.detail, not <code>null</code>
     * @return this registration, for chaining
     * @see DomEvent#getEventDetail(Class)
     * @see DomEvent#getEventDetail(TypeReference)
     * @since 25.0
     */
    @SuppressForbidden
    default DomListenerRegistration addEventDetail(Class<?> type) {
        if (type == null) {
            throw new IllegalArgumentException("Type cannot be null");
        }
        try {
            // Not checked as property paths: the bean may come from code
            // that the application can't change, and a property name that is
            // not an ASCII identifier works as a compiled expression
            ElementListenerMap.addEventData(this,
                    BeanUtil.getBeanPropertyPaths(type).stream()
                            .map(path -> "event.detail." + path).toList());
        } catch (IntrospectionException e) {
            throw new IllegalArgumentException(
                    "Failed to introspect type: " + type.getName(), e);
        }
        return this;
    }

    /**
     * Configures the event listener to bypass the server side security checks
     * for modality. Handle with care! Can be ok when transferring data from
     * "non-ui" component events through the Element API, like e.g. geolocation
     * events.
     *
     * @return the DomListenerRegistration for further configuration
     * @since 24.4
     */
    public DomListenerRegistration allowInert();

}
