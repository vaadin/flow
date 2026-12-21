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

import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.dom.Element;

/**
 * Marks an interface whose methods declare, with {@link JsExpression}, the
 * JavaScript they run when they are called. A method without the annotation
 * calls the method of the same name on <code>this</code>: the element, or the
 * object that the function given to
 * {@link Element#executeJs(Class, com.vaadin.flow.dom.JsFunction)} or
 * {@link Page#executeJs(Class, com.vaadin.flow.dom.JsFunction)} resolves, or
 * the connector that {@link Element#initializeConnector(Class)} creates for an
 * interface annotated with {@link JsConnectorModule}. An implementation is
 * obtained from one of these methods, {@link Element#executeJs(Class)} or
 * {@link Page#executeJs(Class)}, or for such an interface only from
 * {@link Element#initializeConnector(Class)}. Calling a method of it schedules
 * the declared JavaScript to run on the client.
 * <p>
 * A call through {@link Page#executeJs(Class)} runs on no element, so it can
 * not call a method on one. An interface that has a method without
 * {@link JsExpression}, declared in the interface itself or inherited from
 * another interface that extends {@link JsInvokers}, can not be used with
 * {@link Page#executeJs(Class)}, which throws an
 * {@link IllegalArgumentException} for it. See
 * {@link JsCall#declaredExpression(java.lang.reflect.Method)} for which methods
 * call the element method.
 * <p>
 * A call through {@link Element#executeJs(Class)} is owned by its element. A
 * call through {@link Page#executeJs(Class)} is owned by its {@link Element},
 * other {@link com.vaadin.flow.dom.Node} or
 * {@link com.vaadin.flow.component.Component} parameter that has no
 * {@link OptionalElement}. A method annotated with {@link OptionalElement} has
 * no owner. A call is held on the server while its owner is not attached or not
 * visible. So a call for a hidden component does not send its data to the
 * browser. A call through the page that has no owner is sent with the next
 * response. {@link Page#executeJs(Class)} throws an
 * {@link IllegalArgumentException} for an interface with a method that has more
 * than one owner parameter, since the owner would be ambiguous.
 * {@link Element#executeJs(Class)} throws one for an interface with a method
 * annotated with {@link OptionalElement}. See {@link OptionalElement} and
 * {@link Page#executeModuleJs(Class)} for the details.
 * <p>
 * An interface that is passed to {@link Element#executeJs(Class)} or
 * {@link Page#executeJs(Class)} must itself be annotated with
 * {@link JsDefinition}, since annotations on interfaces are not inherited. The
 * annotation is what makes the interface findable during the build: its
 * JavaScript is collected into the generated bundle, so the client does not
 * have to build a function from a string. That is what keeps a server-initiated
 * call compatible with a content security policy that does not allow
 * <code>unsafe-eval</code>. See {@link JsDefinition} for how a definition that
 * extends another interface is declared.
 * <p>
 * An interface whose methods only answer with {@link JsSnippet snippets}
 * extends {@link JsSnippets} instead, and one whose methods call what a
 * JavaScript module exports extends {@link JsModuleInvokers}. An interface can
 * extend only one of them. All of them are {@link Serializable}, so an
 * implementation can be kept in a field of a component.
 *
 * <pre>
 * &#64;JsDefinition
 * public interface ScrollJs extends JsInvokers {
 *
 *     &#64;JsExpression("this.scrollTop = $0;")
 *     void scrollTo(int top);
 *
 *     // Runs this.scrollIntoView($0) on the element
 *     void scrollIntoView(JsonNode options);
 * }
 *
 * element.executeJs(ScrollJs.class).scrollTo(100);
 * </pre>
 *
 * @see JsDefinition
 * @see JsExpression
 * @see Element#executeJs(Class)
 * @see Page#executeJs(Class)
 * @see JsSnippets
 * @see JsModuleInvokers
 * @since 25.4
 */
public interface JsInvokers extends Serializable {
}
