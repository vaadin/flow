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
 * Marks an interface whose methods call what one JavaScript module exports,
 * with the module as <code>this</code>. An implementation is obtained from
 * {@link Page#executeModuleJs(Class)}, and calling a method of it schedules the
 * call to run on the client.
 * <p>
 * The module is the one that the interface imports with a
 * {@link JsDefinitionImport} that names nothing: exactly one such import binds
 * <code>this</code>. A method without {@link JsExpression} calls the export of
 * the same name, so <code>void initLazy(Element grid);</code> runs
 * <code>return this.initLazy($0);</code>. A method with {@link JsExpression}
 * runs its JavaScript with the module as <code>this</code>. More modules can be
 * imported with names, as for a {@link JsInvokers} interface.
 * <p>
 * <code>this</code> is the namespace object of the module, as with
 * <code>import * as module</code>: it has the named exports, a default export
 * is <code>this.default</code>, so a module that only exports an object as
 * default is called with
 * <code>&#64;JsExpression("this.default.initLazy($0)")</code>, and it can not
 * be changed, so setting a property on it throws a <code>TypeError</code>.
 *
 * <pre>
 * &#64;JsDefinition
 * &#64;JsDefinitionImport(from = "./grid-connector.js")
 * public interface GridConnectorJs extends JsModuleInvokers {
 *
 *     // Runs this.initLazy($0), where this is the module
 *     void initLazy(Element grid);
 * }
 *
 * page.executeModuleJs(GridConnectorJs.class).initLazy(grid.getElement());
 * </pre>
 *
 * Imports are not inherited. Each interface that declares methods of the
 * definition, the definition itself or one it extends, needs its own
 * {@link JsDefinitionImport} without names, and its methods run with that
 * module as <code>this</code>. An interface that declares no methods, such as a
 * definition that only inherits them, must not have any
 * {@link JsDefinitionImport}.
 * <p>
 * An {@link Element} argument is <code>null</code> in the browser when the
 * element is not attached at the time the call is sent. A method that has to
 * guard against that declares its JavaScript with {@link JsExpression}, such as
 * <code>&#64;JsExpression("if ($0) this.initLazy($0)")</code>.
 * <p>
 * A call runs on no element, so the interface declares no JavaScript for one:
 * an element is passed as an argument instead, and JavaScript that runs on an
 * element goes into a separate interface that extends {@link JsInvokers}. This
 * interface does not extend {@link JsInvokers}, so passing it to
 * {@link Element#executeJs(Class)} does not compile. An interface can not
 * extend both, nor this one and {@link JsSnippets}.
 * <p>
 * The modules that the interface imports are loaded with the views that use it,
 * like a {@link JsModule} of a component: the build puts them into the chunk of
 * every route that reaches the interface, or into what the application loads
 * when it starts, for a route that is loaded eagerly and in development mode.
 * So a call does not wait for its modules, and its JavaScript runs before that
 * of the calls made after it in the same round trip. That is what connector
 * code needs, which sets up an element that the calls after it use.
 * <p>
 * A call made through {@link Element#executeJs(Class)} before it in the same
 * round trip still runs after it: the calls of an element are queued when the
 * response is written, while a call through the page is queued when it is made,
 * as for {@link Page#executeJs(Class)}. So code that resets an element and then
 * sets it up through this interface makes the reset in an earlier round trip,
 * or through the page.
 * <p>
 * A call that is made while no view that reaches the interface has been shown,
 * such as from code that no route leads to, loads the modules first, as for
 * {@link JsDefinitionImport}, and logs a warning in the browser the first time
 * it does for a module: its JavaScript then runs after that of the calls that
 * follow it. The calls after it use the module it loaded, without waiting.
 * Which chunks get the modules follows what the build reaches from each route,
 * so a definition that is reached only from one route, but called while another
 * one is shown, such as from a listener that the first route added to the UI,
 * is called that way too.
 * <p>
 * The browser holds back the calls of a response until the chunks it needs are
 * loaded, for as long as it holds back a message for a {@link JsModule}: a
 * chunk that takes longer than the <code>maxMessageSuspendTimeout</code>
 * setting lets the calls run without it.
 * <p>
 * A {@link JsModule} on the interface only loads a module for its side effects,
 * when the application starts, and gives the calls nothing.
 * <p>
 * When the build can not find the file of the module that is <code>this</code>,
 * every method that the interface declares is left out of the bundle and of the
 * chunks, and each call of one throws an {@link IllegalStateException}; see
 * {@link Page#executeModuleJs(Class)}.
 *
 * @see JsDefinition
 * @see JsDefinitionImport
 * @see Page#executeModuleJs(Class)
 */
public interface JsModuleInvokers extends Serializable {
}
