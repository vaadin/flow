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

import java.util.Objects;

import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;

/**
 * A declared JavaScript expression that decides if a DOM event is sent to a
 * listener. Use it with
 * {@link DomListenerRegistration#setFilterExpression(DomEventFilter)}.
 * <p>
 * The static methods of this class create filters for common cases, such as
 * {@link #isKey(String...)} and {@link #isPrimaryButton()}. To declare another
 * filter, add a method that returns this type to a {@link JsSnippets}
 * interface. To create a filter, call that method on the object that
 * {@link JsSnippets#of(Class)} returns.
 * <p>
 * The expression is the body of a function. The function gets two parameters:
 * the DOM <code>event</code>, and the <code>element</code> that the listener is
 * added to. It returns <code>true</code> if the event should be sent. The
 * arguments of the method call are captured, and the expression uses them as
 * <code>$0</code>, <code>$1</code>, and so on:
 *
 * <pre>
 * &#64;JsDefinition
 * public interface KeyFilters extends JsSnippets {
 *
 *     &#64;JsExpression("return event.ctrlKey &amp;&amp; event.key === $0;")
 *     DomEventFilter isCtrlKey(String key);
 * }
 *
 * static final KeyFilters FILTERS = JsSnippets.of(KeyFilters.class);
 *
 * field.getElement().addEventListener("keydown", event -&gt; submit())
 *         .setFilterExpression(FILTERS.isCtrlKey("Enter"));
 * </pre>
 * <p>
 * The build adds the expression to the bundle, so the browser does not compile
 * any JavaScript from a string. Filters from the same method share one function
 * in the browser, also when the arguments are different. Each one still checks
 * its own arguments: one listener can have <code>isCtrlKey("Enter")</code> and
 * another listener of the same element <code>isCtrlKey("s")</code>. The first
 * listener then gets only Ctrl+Enter, and the second only Ctrl+S.
 * <p>
 * When all arguments are plain values (strings, numbers, booleans, characters,
 * enums or <code>null</code>), the settings of the listener are stored in a
 * cache that the server and the browser keep for the lifetime of the UI. Each
 * different value adds one entry to this cache, and entries are never removed.
 * So avoid a captured value that is different for each element, such as a row
 * id on every row of a long list. Read such a value from the element instead,
 * for example from an attribute.
 * <p>
 * The captured values are checked when the filter is created. If a value cannot
 * be sent to the browser, creating the filter fails.
 * <p>
 * The captured values are encoded each time the settings of the listener are
 * sent to the browser. This happens when the listeners of the element change,
 * and when the whole UI is sent again, for example after a page refresh with
 * <code>@PreserveOnRefresh</code>. A captured element or component is sent with
 * the id that it has at that time.
 * <p>
 * So a captured element or component must be attached before the settings are
 * sent: in the same round trip in which the filter is set on a listener, or
 * earlier. If it is not attached at that time, the browser gets
 * <code>null</code> for it until the settings are sent again. The browser also
 * gets <code>null</code> for a captured element or component while it is
 * detached. A declared expression that uses such a captured value must handle
 * <code>null</code>.
 *
 * @see JsSnippets#of(Class)
 * @see DomEventData
 * @since 25.4
 */
@JsFunctionParameterNames({ "event", "element" })
public final class DomEventFilter implements JsSnippet {

    private final JsCall declaredCall;
    private final String snippetKey;

    private DomEventFilter(JsCall declaredCall) {
        this.declaredCall = declaredCall;
        this.snippetKey = declaredCall.createSnippetKey();
    }

    /**
     * Creates a filter that passes a mouse or pointer event only when the given
     * button is the one that changed state. The <code>button</code> property of
     * the event tells which: <code>0</code> is the primary button, usually the
     * left one. <code>1</code> is the middle one and <code>2</code> the
     * secondary one. A secondary click fires no <code>click</code> event, so
     * use <code>mousedown</code>, <code>mouseup</code> or <code>auxclick</code>
     * for buttons other than the primary one.
     *
     * @param button
     *            the button to pass events for
     * @return a new filter, not <code>null</code>
     * @see #isPrimaryButton()
     * @since 25.5
     */
    public static DomEventFilter isButton(int button) {
        return builtIns().isButton(button);
    }

    /**
     * Creates a filter that passes a mouse or pointer event only when the
     * primary button, usually the left one, is the one that changed state:
     *
     * <pre>
     * button.getElement().addEventListener("mousedown", event -&gt; save())
     *         .setFilterExpression(DomEventFilter.isPrimaryButton());
     * </pre>
     *
     * @return a new filter, not <code>null</code>
     * @see #isButton(int)
     * @since 25.5
     */
    public static DomEventFilter isPrimaryButton() {
        return isButton(0);
    }

    /**
     * Creates a filter that passes a keyboard event only when its
     * <code>key</code> property is one of the given values, such as
     * <code>"Enter"</code>, <code>"Escape"</code> or <code>"a"</code>. The
     * <code>key</code> is the character or action that the key produces, so it
     * depends on the keyboard layout. Use this filter for keys with a meaning,
     * such as submitting on Enter. The values are case-sensitive. Events that
     * the browser repeats while a key is held down pass too.
     *
     * <pre>
     * field.getElement().addEventListener("keydown", event -&gt; submit())
     *         .setFilterExpression(DomEventFilter.isKey("Enter"));
     * </pre>
     *
     * @param keys
     *            the <code>key</code> values to pass events for, not
     *            <code>null</code> and not empty
     * @return a new filter, not <code>null</code>
     * @throws IllegalArgumentException
     *             if no values are given
     * @see #isCode(String...)
     * @since 25.5
     */
    public static DomEventFilter isKey(String... keys) {
        return builtIns().isKey(requireValues(keys, "keys"));
    }

    /**
     * Creates a filter that passes a keyboard event only when its
     * <code>code</code> property is one of the given values, such as
     * <code>"KeyW"</code> or <code>"NumpadEnter"</code>. The <code>code</code>
     * names the physical key after its place on a US keyboard, and it does not
     * change with the keyboard layout. Use this filter when the position of the
     * key matters, such as for moving with W, A, S and D. Events that the
     * browser repeats while a key is held down pass too.
     *
     * @param codes
     *            the <code>code</code> values to pass events for, not
     *            <code>null</code> and not empty
     * @return a new filter, not <code>null</code>
     * @throws IllegalArgumentException
     *             if no values are given
     * @see #isKey(String...)
     * @since 25.5
     */
    public static DomEventFilter isCode(String... codes) {
        return builtIns().isCode(requireValues(codes, "codes"));
    }

    private static String[] requireValues(String[] values, String name) {
        Objects.requireNonNull(values, name);
        if (values.length == 0) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        for (String value : values) {
            Objects.requireNonNull(value, name + " must not contain null");
        }
        return values;
    }

    /**
     * Creates a filter that passes a mouse event only when its click count, the
     * <code>detail</code> property of the event, is within the given range. For
     * example, <code>isClickCountBetween(2, 2)</code> passes the second click
     * of a double click. A click that is not made with a pointing device, such
     * as one from the keyboard or from the <code>click()</code> method, has a
     * click count of <code>0</code>.
     *
     * @param min
     *            the lowest click count to pass, inclusive
     * @param max
     *            the highest click count to pass, inclusive
     * @return a new filter, not <code>null</code>
     * @since 25.5
     */
    public static DomEventFilter isClickCountBetween(int min, int max) {
        return builtIns().isClickCountBetween(min, max);
    }

    /**
     * Creates a filter that passes an event only when it was dispatched to the
     * listener's element itself, not to one of its children. A child in the
     * shadow DOM of the element counts as a child, even though the
     * <code>target</code> of the event is the element there.
     *
     * @return a new filter, not <code>null</code>
     * @since 25.5
     */
    public static DomEventFilter isTargetSelf() {
        return builtIns().isTargetSelf();
    }

    /**
     * Creates a filter that passes an event only when its target, or an
     * ancestor of the target up to and including the listener's element,
     * matches the given CSS selector. The search looks into open shadow roots
     * and never goes past the listener's element:
     *
     * <pre>
     * list.getElement().addEventListener("click", event -&gt; remove())
     *         .setFilterExpression(DomEventFilter.isTargetMatching(".remove"));
     * </pre>
     * <p>
     * The selector is checked only in the browser. An invalid selector throws
     * there, which stops the event for every listener of the same event type on
     * the element.
     *
     * @param selector
     *            the CSS selector to match, not <code>null</code>
     * @return a new filter, not <code>null</code>
     * @since 25.5
     */
    public static DomEventFilter isTargetMatching(String selector) {
        return builtIns()
                .isTargetMatching(Objects.requireNonNull(selector, "selector"));
    }

    /**
     * Creates a filter that passes an event only when it does not come from a
     * form field: an <code>input</code>, a <code>textarea</code> or an editable
     * element. This includes a field inside the open shadow DOM of a web
     * component. Use it, for example, for a keyboard shortcut that should not
     * fire while the user is typing.
     *
     * @return a new filter, not <code>null</code>
     * @since 25.5
     */
    public static DomEventFilter isOutsideEditableField() {
        return builtIns().isOutsideEditableField();
    }

    private static BuiltInDomEventJs builtIns() {
        // Not kept in a constant: creating the implementation checks the
        // production bundle of the current service
        return JsSnippets.of(BuiltInDomEventJs.class);
    }

    /**
     * Creates a filter for the given call of a {@link JsSnippets} method. The
     * method must return a filter.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     * Create a filter by calling the relevant method on the implementation
     * returned by {@link JsSnippets#of(Class)}.
     *
     * @param call
     *            the call of a method that returns a filter, not
     *            <code>null</code>
     * @return a new filter, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the called method does not declare a {@link JsSnippet}
     * @throws RuntimeException
     *             if any argument of the call cannot be encoded to be sent to
     *             the client
     */
    public static DomEventFilter ofDeclaredCall(JsCall call) {
        return new DomEventFilter(Objects.requireNonNull(call, "call"));
    }

    /**
     * Gets the call of the {@link JsSnippets} method that declared this filter.
     * The call tells which function of the bundle to run.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @return the declaring call, not <code>null</code>
     */
    public JsCall getDeclaredCall() {
        return declaredCall;
    }

    /**
     * Gets the key that identifies this snippet: its function and its captured
     * values. It does not change after the snippet is created. See
     * {@link JsCall#createSnippetKey()}.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @return the key of the snippet, not <code>null</code>
     */
    public String getSnippetKey() {
        return snippetKey;
    }
}
