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

import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.dom.Element;

/**
 * Names the JavaScript module that holds a connector class. The calls of the
 * annotated {@link JsInvokers} definition run on an instance of that class. Use
 * the definition through {@link Element#initializeConnector(Class)}.
 *
 * <pre>
 * &#64;JsDefinition
 * &#64;JsConnectorModule("./my-connector.js")
 * public interface MyConnector extends JsInvokers {
 *     // Runs this.doSomething($0, $1) on the connector
 *     void doSomething(String a, int b);
 * }
 *
 * MyConnector connector = getElement().initializeConnector(MyConnector.class);
 * connector.doSomething("foo", 42);
 * </pre>
 *
 * The module exports the connector class as its default export. Each time the
 * browser creates a DOM node for the element, the class is constructed with
 * that DOM node as its only argument, and the instance is stored in the
 * property {@link #name()} of the DOM node:
 *
 * <pre>
 * export default class MyConnector {
 *     constructor(element) {
 *         this.element = element;
 *     }
 *
 *     doSomething(a, b) {
 *         // ...
 *     }
 * }
 * </pre>
 *
 * {@link #value()} is resolved the way {@link JsModule#value()} is, and the
 * module is loaded with the views that use the definition, the same way as a
 * module imported with {@link JsDefinitionImport}.
 * <p>
 * The annotation applies to the definition itself, not to an interface it
 * extends. A definition with this annotation can not be used through
 * {@link Element#executeJs(Class)} or the other <code>executeJs</code> methods,
 * only through {@link Element#initializeConnector(Class)}.
 *
 * @see Element#initializeConnector(Class)
 * @see JsDefinition
 * @see JsInvokers
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface JsConnectorModule {

    /**
     * The name of the property that the connector is stored in when
     * {@link #name()} is not given.
     */
    String DEFAULT_NAME = "$connector";

    /**
     * The module whose default export is the connector class, resolved the way
     * {@link JsModule#value()} is.
     *
     * @return the path of the module
     */
    String value();

    /**
     * The name of the property of the DOM node that the connector is stored in.
     * Give each connector of the same element its own name. If the DOM node
     * already has a property with the name, the connector is not created and an
     * error is logged in the browser.
     *
     * @return the name of the property, not empty
     */
    String name() default DEFAULT_NAME;
}
