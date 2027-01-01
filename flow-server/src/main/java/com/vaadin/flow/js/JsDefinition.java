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

import com.vaadin.flow.component.page.JavaScriptResult;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;

/**
 * Marks an interface that declares JavaScript, so that the build and the
 * development server find it. Every annotated interface is collected into the
 * generated bundle as a function per method, so the JavaScript an application
 * can invoke from the server is known before it runs and the client does not
 * have to build a function from a string. That is what keeps a server-initiated
 * call compatible with a content security policy that does not allow
 * <code>unsafe-eval</code>. Only a call whose JavaScript the bundle lacks may
 * be sent as a string, as described below.
 * <p>
 * What the interface declares is up to the marker interface it extends: an
 * interface that extends {@link JsInvokers} declares, with
 * {@link JsExpression}, JavaScript that runs when a method is called through
 * {@link Element#executeJs(Class)}, one that extends {@link JsModuleInvokers}
 * calls what a module exports, through {@link Page#executeModuleJs(Class)}, and
 * one that extends {@link JsSnippets} declares {@link JsSnippet snippets},
 * obtained through {@link JsSnippets#of(Class)}. An interface that is used
 * through any of them without this annotation is refused, since its JavaScript
 * would be missing from the bundle.
 * <p>
 * A production build that optimizes the bundle, which is the default, collects
 * only the definitions it can reach from the entry points of the application,
 * the same way it collects {@code @JsModule}: a definition is reached when a
 * reached class refers to it, such as by passing it to
 * {@link Element#executeJs(Class)}. The definitions in the flow-server jar and
 * those annotated with {@link JsStringFallback} are always collected. Any other
 * definition that is only used through reflection, or from code that no route
 * or other entry point leads to, is left out of that bundle. Name it in
 * {@link com.vaadin.flow.component.dependency.Uses} on a class that is reached
 * to keep it. Development mode collects every definition.
 * <p>
 * When the production bundle lacks the JavaScript of a definition, what happens
 * depends on the Content Security Policy mode. In the
 * {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN WARN} and
 * {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT STRICT} modes,
 * an {@link IllegalStateException} that names the definition is thrown. For an
 * interface that extends {@link JsInvokers} or {@link JsModuleInvokers}, it is
 * thrown when an implementation is got, such as through
 * {@link Element#executeJs(Class)}. For one that extends {@link JsSnippets}, it
 * is thrown where a snippet is used, as described for {@link JsSnippets}. In
 * the {@link com.vaadin.flow.server.ContentSecurityPolicyMode#OFF OFF} mode,
 * the calls that can be sent as strings, as described next, still run. For any
 * other definition, the server logs the same message as an error once, and its
 * calls fail in the browser.
 * <p>
 * With the Content Security Policy mode
 * {@link com.vaadin.flow.server.ContentSecurityPolicyMode#OFF OFF}, some calls
 * still work when the bundle lacks their JavaScript: in production mode, and in
 * development mode without the frontend development server. Their JavaScript is
 * then sent as a string, as {@link Element#executeJs(String, Object...)} or
 * {@link JsFunction#of(String, Object...)} sends one. This applies to an
 * interface that extends {@link JsInvokers} or {@link JsSnippets}. None of the
 * interfaces that declare its methods, inherited ones included, may have a
 * {@link JsDefinitionImport}, none of its methods may set
 * {@link JsExpression#requiresBundle()}, and it may not be annotated with
 * {@link JsConnectorModule}, whose connector only the bundle creates. Otherwise
 * every call of the interface needs the bundle, and so does every call of an
 * interface that extends {@link JsModuleInvokers}. In development mode with the
 * mode {@link com.vaadin.flow.server.ContentSecurityPolicyMode#OFF OFF}, the
 * bundle check at startup does not rebuild the development bundle for
 * JavaScript that can be sent as a string. With another mode, it rebuilds the
 * bundle for it. The bundle check reads the mode from
 * {@link com.vaadin.flow.server.InitParameters#CONTENT_SECURITY_POLICY_OVERRIDE},
 * also from a servlet init parameter. The production build uses the mode of its
 * {@code contentSecurityPolicy} setting in the same way: with
 * {@link com.vaadin.flow.server.ContentSecurityPolicyMode#OFF OFF}, JavaScript
 * that can be sent as a string is no reason to build a production bundle. With
 * another mode, the production bundle has all of it.
 * <p>
 * The browser does not transpile the string. A dynamic <code>import()</code> in
 * it must use a literal URL the browser can load, such as an absolute path.
 * Mark it with <code>/* &#64;vite-ignore *&#47;</code> so that the build leaves
 * it alone in the bundle. For example:
 * <code>import(/* &#64;vite-ignore *&#47; '/my-module.js')</code>. Only the
 * build resolves another path, such as a <code>./</code> path, a package name
 * or a computed path. A string compiled by the browser can not use
 * <code>import.meta</code> either. A method with such an import or with
 * <code>import.meta</code> needs the bundle, also when they are only in a
 * comment or a string. In development mode without the frontend development
 * server, the bundle check at startup rebuilds the development bundle for such
 * a method. After a hotswap, the bundle is not rebuilt until the next start. In
 * production mode, a definition that the build leaves out, as described above,
 * is not checked. With the mode
 * {@link com.vaadin.flow.server.ContentSecurityPolicyMode#OFF OFF}, such a
 * definition is sent as a string, so such an import fails in the browser.
 * <p>
 * The annotation, rather than the marker interface, is what the interface is
 * found by, since a servlet container is not required to report the interfaces
 * that extend a type listed in <code>&#64;HandlesTypes</code>, while it does
 * report the types annotated with one listed there.
 *
 * <pre>
 * &#64;JsDefinition
 * public interface ScrollJs extends JsInvokers {
 *
 *     &#64;JsExpression("this.scrollTop = $0;")
 *     void scrollTo(int top);
 * }
 * </pre>
 * <p>
 * Prefer a public interface. A browserless test can then implement it in any
 * package to simulate the client-side behavior, and pass the implementation to
 * {@link JsCall#invokeOn(Object)}. A package-private interface works too, but
 * only an implementation in the same package can simulate it. A definition that
 * is not meant to be used by applications can still be public, with Javadoc
 * that says it is for internal use only.
 *
 * <h2>Which marker to extend</h2>
 *
 * Extend {@link JsInvokers} when the server wants JavaScript to run now,
 * optionally with a result. Its methods return <code>void</code>,
 * {@link JavaScriptResult JavaScriptResult&lt;T&gt;} or
 * {@link PendingJavaScriptResult}. For an implementation obtained from
 * {@link Element#executeJs(Class)}, <code>this</code> is the element; one
 * obtained from {@link Page#executeJs(Class)} runs on nothing in particular.
 * With {@link Element#executeJs(Class, com.vaadin.flow.dom.JsFunction)} or
 * {@link Page#executeJs(Class, com.vaadin.flow.dom.JsFunction)},
 * <code>this</code> is the object that the given function resolves. An
 * interface annotated with {@link JsConnectorModule} is obtained from
 * {@link Element#initializeConnector(Class)} instead, and <code>this</code> is
 * the connector that it creates on the element.
 * <p>
 * A method of a {@link JsInvokers} interface that is not annotated with
 * {@link JsExpression} calls the method of the same name on <code>this</code>,
 * with the arguments of the call, so <code>void showPopover();</code> runs
 * <code>return this.showPopover();</code>. See {@link JsExpression} for where
 * that applies.
 * <p>
 * Extend {@link JsModuleInvokers} to call what a JavaScript module exports,
 * such as the connector of a component. The interface names the module with a
 * {@link JsDefinitionImport} that imports no names, and its JavaScript runs
 * with that module as <code>this</code>, so a method without
 * {@link JsExpression} calls the export of the same name. The methods return
 * what those of a {@link JsInvokers} interface return, and an implementation is
 * obtained from {@link Page#executeModuleJs(Class)}. Its modules are loaded
 * with the views that use it, so its calls usually run before the calls that
 * follow them; see {@link JsModuleInvokers} for the exceptions. Such an
 * interface declares no JavaScript for an element: an element is passed to it
 * as an argument.
 * <p>
 * Extend {@link JsSnippets} when you need a function to pass on: as an argument
 * of an invoker method, as a {@link DomEventFilter} or {@link DomEventData} of
 * a listener, or as a snippet type that a component accepts. Its methods return
 * {@link JsFunction}, {@link JsSnippet}, {@link DomEventFilter},
 * {@link DomEventData} or an interface that extends {@link JsSnippet}. They run
 * nothing when called, and <code>this</code> is whatever calls the function.
 * Implementations are obtained from {@link JsSnippets#of(Class)}.
 * <p>
 * One interface can not extend more than one of them. Declare each kind in an
 * interface of its own, as in the example of {@link JsSnippets}.
 * {@link JsFunctionParameterNames} applies only to the methods of a
 * {@link JsSnippets} interface.
 *
 * <h2>Inheritance</h2>
 *
 * A definition can extend other interfaces, and the methods it inherits are
 * part of it: they are collected into the bundle with the definition and can be
 * called through its implementation, as if the definition declared them itself.
 * <p>
 * Annotations on interfaces are not inherited, so every interface that is
 * passed to {@link Element#executeJs(Class)}, {@link Page#executeJs(Class)},
 * {@link Page#executeModuleJs(Class)} or {@link JsSnippets#of(Class)} needs its
 * own {@code @JsDefinition}, even when an interface it extends has one. An
 * interface that is only extended, and never passed to any of them itself, does
 * not need the annotation:
 *
 * <pre>
 * // Only extended, so not annotated
 * public interface ScrollableJs extends JsInvokers {
 *
 *     &#64;JsExpression("this.scrollTop = $0;")
 *     void scrollTo(int top);
 * }
 *
 * &#64;JsDefinition
 * public interface ListJs extends ScrollableJs {
 *
 *     &#64;JsExpression("this.scrollTop = this.scrollHeight;")
 *     void scrollToEnd();
 * }
 *
 * element.executeJs(ListJs.class).scrollTo(100);
 * </pre>
 *
 * Imports are not inherited either: an inherited method uses the
 * {@link JsDefinitionImport imports} of the interface that declares it. So for
 * {@link Page#executeModuleJs(Class)}, each interface that declares methods of
 * the definition names the module those methods call with an import of its own,
 * and its methods run with that module as <code>this</code>.
 * <p>
 * A sub-interface can override an inherited method with another
 * {@link JsExpression}. The JavaScript of the override is what runs for that
 * method when it is called through the sub-interface; the inherited one still
 * runs through the interface that declares it.
 *
 * @see JsInvokers
 * @see JsModuleInvokers
 * @see JsSnippets
 * @see JsExpression
 * @see JsDefinitionImport
 * @see JsConnectorModule
 * @see Element#executeJs(Class)
 * @see Page#executeJs(Class)
 * @see Page#executeModuleJs(Class)
 * @see JsSnippets#of(Class)
 * @since 25.4
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface JsDefinition {
}
