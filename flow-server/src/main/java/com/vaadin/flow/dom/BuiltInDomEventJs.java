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

import org.jspecify.annotations.NullMarked;

import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsSnippets;

/**
 * The JavaScript of the built-in filters of {@link DomEventFilter} and the
 * built-in event data of {@link DomEventData}. Only the static methods of those
 * classes are API, so that these expressions can change.
 * <p>
 * The expressions that take a selector walk <code>event.composedPath()</code>
 * from the target up to the listener's <code>element</code>, so they look into
 * open shadow roots and never match an ancestor of the listener's element.
 * <p>
 * The interface is public so that a driver of the client side that cannot run
 * JavaScript can implement it and run a filter or event data with
 * {@link JsCall#invokeOn(Object)}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
@NullMarked
@JsDefinition
public interface BuiltInDomEventJs extends JsSnippets {

    /**
     * Passes a mouse or pointer event whose <code>button</code> is the given
     * one. Backs {@link DomEventFilter#isButton(int)}.
     *
     * @param button
     *            the button to pass events for
     * @return the filter, not <code>null</code>
     */
    @JsExpression("return event.button === $0;")
    DomEventFilter isButton(int button);

    /**
     * Passes a keyboard event whose <code>key</code> is one of the given
     * values. Backs {@link DomEventFilter#isKey(String...)}.
     *
     * @param keys
     *            the <code>key</code> values to pass events for
     * @return the filter, not <code>null</code>
     */
    @JsExpression("return $0.includes(event.key);")
    DomEventFilter isKey(String... keys);

    /**
     * Passes a keyboard event whose <code>code</code> is one of the given
     * values. Backs {@link DomEventFilter#isCode(String...)}.
     *
     * @param codes
     *            the <code>code</code> values to pass events for
     * @return the filter, not <code>null</code>
     */
    @JsExpression("return $0.includes(event.code);")
    DomEventFilter isCode(String... codes);

    /**
     * Passes a click whose click count, the <code>detail</code> of the event,
     * is within the given range. A comparison with an undefined
     * <code>detail</code> is false, so such an event does not pass. Backs
     * {@link DomEventFilter#isClickCountBetween(int, int)}.
     *
     * @param min
     *            the lowest click count to pass, inclusive
     * @param max
     *            the highest click count to pass, inclusive
     * @return the filter, not <code>null</code>
     */
    @JsExpression("return event.detail >= $0 && event.detail <= $1;")
    DomEventFilter isClickCountBetween(int min, int max);

    /**
     * Passes an event whose first node in <code>composedPath()</code> is the
     * listener's element, so the event was not dispatched to a child, not even
     * one in the shadow DOM. Backs {@link DomEventFilter#isTargetSelf()}.
     *
     * @return the filter, not <code>null</code>
     */
    @JsExpression("return event.composedPath()[0] === element;")
    DomEventFilter isTargetSelf();

    /**
     * Passes an event when a node of <code>composedPath()</code>, from the
     * target up to the listener's element, matches the selector. Backs
     * {@link DomEventFilter#isTargetMatching(String)}.
     *
     * @param selector
     *            the CSS selector to match
     * @return the filter, not <code>null</code>
     */
    @JsExpression("""
            for (const node of event.composedPath()) {
                if (node instanceof Element && node.matches($0)) {
                    return true;
                }
                if (node === element) {
                    break;
                }
            }
            return false;""")
    DomEventFilter isTargetMatching(String selector);

    /**
     * Passes an event when no node of <code>composedPath()</code> is an
     * <code>input</code>, a <code>textarea</code> or editable content. Backs
     * {@link DomEventFilter#isOutsideEditableField()}.
     *
     * @return the filter, not <code>null</code>
     */
    @JsExpression("""
            return !event.composedPath().some(e => e.tagName
                    && (e.tagName === 'INPUT' || e.tagName === 'TEXTAREA'
                            || e.isContentEditable === true));""")
    DomEventFilter isOutsideEditableField();

    /**
     * Reads the attribute of the first node of <code>composedPath()</code>,
     * from the target up to the listener's element, that matches the selector.
     * Gives <code>null</code> when no node matches. Backs
     * {@link DomEventData#closestAttribute(String, String)}.
     *
     * @param selector
     *            the CSS selector of the element to read
     * @param attribute
     *            the name of the attribute to read
     * @return the event data, not <code>null</code>
     */
    @JsExpression("""
            for (const node of event.composedPath()) {
                if (node instanceof Element && node.matches($0)) {
                    return node.getAttribute($1);
                }
                if (node === element) {
                    break;
                }
            }
            return null;""")
    DomEventData<String> closestAttribute(String selector, String attribute);

    /**
     * Reads the clipboard data of the given type from the event. Gives
     * <code>null</code> when the event has no clipboard data or the data is
     * empty. Backs {@link DomEventData#clipboardData(String)}.
     *
     * @param mimeType
     *            the MIME type of the data to send
     * @return the event data, not <code>null</code>
     */
    @JsExpression("return event.clipboardData?.getData($0) || null;")
    DomEventData<String> clipboardData(String mimeType);
}
