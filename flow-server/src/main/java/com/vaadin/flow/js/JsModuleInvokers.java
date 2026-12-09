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

import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.dom.Element;

/**
 * Marks an interface whose methods run JavaScript with a module as
 * <code>this</code>. Get an instance of the interface with
 * {@link Page#executeModuleJs(Class)}. Calling a method of the instance queues
 * the call, and the browser runs it. To run a call each time the browser
 * creates the DOM node of an element, such as one that installs a connector,
 * add it with
 * {@link Element#addJsInitializer(Class, com.vaadin.flow.function.SerializableBiConsumer)}.
 * <p>
 * The module is the one that the interface imports with a
 * {@link JsDefinitionImport} that sets only <code>from</code>. The interface
 * must have exactly one such import. A method without {@link JsExpression}
 * calls the function of the module with the same name, so
 * <code>void initLazy(&#64;OptionalElement Element grid);</code> runs
 * <code>return this.initLazy($0);</code>. A method with {@link JsExpression}
 * runs that JavaScript, with the module as <code>this</code>. Other modules can
 * be imported with names, as for a {@link JsInvokers} interface.
 *
 * <pre>
 * &#64;JsDefinition
 * &#64;JsDefinitionImport(from = "./grid-connector.js")
 * public interface GridConnectorJs extends JsModuleInvokers {
 *
 *     // Runs this.initLazy($0), where this is the module. The grid does not
 *     // hold the call, so it runs before the grid calls of the same round
 *     // trip. Call it while the grid is attached, or $0 is null.
 *     void initLazy(&#64;OptionalElement Element grid);
 * }
 *
 * page.executeModuleJs(GridConnectorJs.class).initLazy(grid.getElement());
 * </pre>
 *
 * <code>this</code> is the namespace object of the module, as with
 * <code>import * as module</code>:
 * <ul>
 * <li>It has the named exports of the module.</li>
 * <li>A default export is <code>this.default</code>. For a module that only
 * exports an object as default, use
 * <code>&#64;JsExpression("this.default.initLazy($0)")</code>.</li>
 * <li>It can not be changed. Setting a property on it throws a
 * <code>TypeError</code>.</li>
 * </ul>
 * Imports are not inherited. Each interface that declares methods of the
 * definition, the definition itself or one it extends, needs its own
 * {@link JsDefinitionImport} without names, and its methods run with that
 * module as <code>this</code>. An interface that declares no methods, such as a
 * definition that only inherits them, must not have any
 * {@link JsDefinitionImport}.
 * <p>
 * A call does not run on an element. To use an element, pass it as an argument.
 * JavaScript that runs on an element goes into a separate interface that
 * extends {@link JsInvokers}. An interface can not extend both
 * {@link JsModuleInvokers} and {@link JsInvokers}, or {@link JsModuleInvokers}
 * and {@link JsSnippets}. Since this interface does not extend
 * {@link JsInvokers}, passing it to {@link Element#executeJs(Class)} does not
 * compile.
 * <p>
 * If a method has an {@link Element}, another {@link com.vaadin.flow.dom.Node}
 * or a {@link com.vaadin.flow.component.Component} parameter without
 * {@link OptionalElement}, that element is the owner of the call, unless the
 * method itself is annotated with {@link OptionalElement}. The call is held on
 * the server while its owner is not attached or not visible. So a call for a
 * hidden component does not send its data to the browser. See
 * {@link OptionalElement} for elements that do not own a call. An
 * {@link Element} argument that does not own the call is <code>null</code> in
 * the browser when the element is not attached when the call is sent. If a
 * method has to check for that, declare its JavaScript with
 * {@link JsExpression}, such as
 * <code>&#64;JsExpression("if ($1) this.linkLegend($0, $1)")</code>.
 * <p>
 * The modules that the interface imports are loaded with the views that use the
 * interface, like a {@link JsModule} of a component. In a production build that
 * optimizes the bundle, the build puts them into the chunk of each route that
 * reaches the interface, and a route that is loaded when the application starts
 * loads them then. So a call does not wait for its modules. A call that is held
 * for an element is queued like a call made on that element, in the order the
 * calls of that element were made. To run a setup call before the other calls
 * of the element, such as one that installs a connector, annotate its element
 * parameter with {@link OptionalElement}. The call is then queued when it is
 * made. It runs ahead of the element calls of the same round trip and of the
 * calls that waited for the element to be attached again. It is not held while
 * the element is hidden, so it must not carry component data.
 * <p>
 * In development mode, and in a production build that does not optimize the
 * bundle, the build does not tell the views apart. Then it loads the modules of
 * every such interface on the class path when the application starts, also
 * those that no view uses, so their top-level code runs then. A call does not
 * wait for its modules there either.
 * <p>
 * Some cases are different:
 * <ul>
 * <li>A call made with {@link Element#executeJs(Class)} before a module call
 * that is not held for an element, in the same round trip, still runs after it.
 * The calls of an element are queued when the response is written, but such a
 * call is queued when it is made, as for {@link Page#executeJs(Class)}. For the
 * same reason, a call held for an element runs after the page calls for no
 * element made in the same round trip, also those made after it.</li>
 * <li>A call made before any view that reaches the interface has been shown
 * loads the modules first. Its JavaScript then runs after the calls that follow
 * it, and the browser logs a warning the first time for each module. The calls
 * after it use the loaded module without waiting. This also happens when a
 * definition is reached only from one route, but is called while another route
 * is shown, for example from a listener that the first route added to the
 * UI.</li>
 * <li>The browser waits for the chunks it needs before it runs the calls of a
 * response, as it waits for a {@link JsModule}. If a chunk takes longer than
 * the <code>maxMessageSuspendTimeout</code> setting, a newer message from the
 * server can be handled before the calls of the response that waits.</li>
 * </ul>
 * A {@link JsModule} on the interface only loads a module for its side effects,
 * when the application starts. The calls do not get anything from it.
 * <p>
 * When the build can not find the file of the module that is <code>this</code>,
 * the build fails; see {@link Page#executeModuleJs(Class)}.
 *
 * @see JsDefinition
 * @see JsDefinitionImport
 * @see Page#executeModuleJs(Class)
 * @since 25.4
 */
public interface JsModuleInvokers extends Serializable {
}
