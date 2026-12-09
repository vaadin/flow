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

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.dom.Element;

/**
 * Marks an element that a JavaScript call does not wait for. The call is sent
 * even while that element is hidden or not attached.
 * <p>
 * A call of a {@link JsInvokers} or {@link JsModuleInvokers} interface has an
 * owner element, and Flow holds the call on the server while its owner is not
 * attached or not visible. So the browser of a user who must not see a hidden
 * component does not get the data that a call for that component carries.
 * <ul>
 * <li>Through {@link Element#executeJs(Class)}, the owner is the element the
 * call runs on.</li>
 * <li>Through {@link Page#executeJs(Class)} and
 * {@link Page#executeModuleJs(Class)}, the owner is the first parameter of the
 * method that is an {@link Element} or a {@link Component} and is not annotated
 * with this annotation. A {@link com.vaadin.flow.dom.ShadowRoot} or another
 * {@link com.vaadin.flow.dom.Node} parameter counts as an {@link Element} here.
 * A call of a method that has no such parameter is sent with the next
 * response.</li>
 * </ul>
 * Annotating a parameter keeps it from being the owner of a call through the
 * page. Annotating a method makes the call wait for no element at all, and the
 * call is sent with the next response. A call made with
 * {@link Element#executeJs(Class)} is always owned by its element, so the
 * annotation on a parameter has no effect there, and
 * {@link Element#executeJs(Class)} refuses an interface with a method annotated
 * with it.
 * <p>
 * A call through the page that waits for no element is queued when it is made,
 * ahead of the calls of elements made in the same round trip, which are queued
 * when the response is written. It also runs ahead of the calls that waited for
 * the element to be attached again. So to install a connector before the other
 * calls of its element, annotate the element parameter of the setup method:
 *
 * <pre>
 * void initConnector(&#64;OptionalElement Element grid);
 * </pre>
 *
 * Such a call is sent while the element is hidden, so it must carry only the
 * element and settings, never component data.
 * <p>
 * When the call is sent, a hidden element is passed to the JavaScript as the
 * element itself, and an element that is not attached as <code>null</code>. If
 * the element or one of its parents has been hidden ever since it was attached,
 * the browser still receives the call with all its arguments. It runs the call
 * only once the element is made visible. Only a parameter declared as
 * {@link Element}, another {@link com.vaadin.flow.dom.Node} or a
 * {@link com.vaadin.flow.component.Component} can own a call. An element never
 * holds a call when it is passed through a parameter of another type, such as
 * <code>Object</code>, <code>Serializable</code> or
 * {@link com.vaadin.flow.component.HasElement}, or in an array, a collection or
 * a variadic parameter, or is captured by a {@link JsSnippet} or
 * {@link com.vaadin.flow.dom.JsFunction} argument. It is still sent to the
 * browser, also while it is hidden.
 *
 * <pre>
 * &#64;JsDefinition
 * &#64;JsDefinitionImport(from = "./chart-connector.js")
 * public interface ChartConnectorJs extends JsModuleInvokers {
 *
 *     // Held while chart is hidden, since it carries the data of the chart
 *     void setData(Element chart, List&lt;Point&gt; data);
 *
 *     // Held while chart is hidden, whatever state legend is in
 *     void linkLegend(Element chart, &#64;OptionalElement Element legend);
 * }
 * </pre>
 *
 * {@link Page#executeJs(Class)} and {@link Page#executeModuleJs(Class)} refuse
 * an interface with a method that has more than one such parameter without this
 * annotation, unless the method itself is annotated with it, so that which
 * element owns a call is always explicit. {@link Element#executeJs(Class)} does
 * not check this, since the element always owns its calls.
 */
@Documented
@Target({ ElementType.METHOD, ElementType.PARAMETER })
@Retention(RetentionPolicy.RUNTIME)
public @interface OptionalElement {
}
