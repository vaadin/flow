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

import com.vaadin.flow.dom.Element;

/**
 * The JavaScript that a method of a JavaScript definition runs, as a constant
 * expression.
 * <p>
 * The annotated method is called through {@link Element#executeJs(Class)}. Its
 * arguments are the parameters of the expression, referenced positionally as
 * <code>$0</code>, <code>$1</code>, &hellip;, and the element the definition
 * was obtained from is <code>this</code> — the same contract as
 * {@link Element#executeJs(String, Object...)}, except that the expression is a
 * constant of the interface instead of a string built at the call site.
 * <p>
 * A method that returns a {@link JsSnippet} is called through
 * {@link JsSnippets#of(Class)} instead, and runs nothing when it is called. Its
 * arguments are still <code>$0</code>, <code>$1</code>, &hellip;, but the
 * expression is evaluated later by what the snippet is passed to, and
 * <code>this</code> is whatever that invoker supplies. See
 * {@link JsFunctionParameterNames} for the parameters it is called with.
 * <p>
 * A method of an interface that extends {@link JsInvokers} or
 * {@link JsModuleInvokers} can leave the annotation out to call the method of
 * the same name on <code>this</code>, the element or the module, with the
 * arguments of the call, and answer with what it returns. The two methods below
 * declare the same JavaScript:
 *
 * <pre>
 * &#64;JsExpression("return this.showPopover($0);")
 * void showPopover(JsonNode options);
 *
 * void showPopover(JsonNode options);
 * </pre>
 *
 * The last argument of a variadic method is spread into the call. What counts
 * is the interface that declares the method: a method that a definition
 * inherits from an interface that extends neither {@link JsInvokers} nor
 * {@link JsModuleInvokers}, and a method of a {@link JsSnippets} interface,
 * need the annotation. So does a method of an interface annotated with
 * {@link JsStringFallback}, which is matched by the JavaScript it declares, and
 * a method called through
 * {@link com.vaadin.flow.component.page.Page#executeJs(Class)}, which runs on
 * no element.
 * <p>
 * The build resolves a dynamic import whose literal path starts with
 * <code>./</code>, such as <code>import('./my-addon/editor.js')</code>, as it
 * resolves {@link JsDefinitionImport#from()}. The path names a file in the
 * frontend folder of the project or in <code>META-INF/frontend</code> of a jar.
 * The build fails when no such file is found. The build does not rewrite any
 * other path. Such a path still needs the bundle unless the browser loads it by
 * itself, as described for {@link JsDefinition}. The build does not recognize
 * regular expression literals, so a quote or <code>//</code> inside one can
 * hide an import that follows it.
 * <p>
 * When the bundle lacks the JavaScript of a method, it may be sent to the
 * browser as a string instead, as described for {@link JsDefinition}. The
 * browser then runs the expression as it is written. Set
 * {@link #requiresBundle()} for an expression that the build has to process,
 * such as one that reads a constant that the build replaces.
 *
 * @see Element#executeJs(Class)
 * @see JsSnippets#of(Class)
 * @since 25.4
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface JsExpression {

    /**
     * The JavaScript expression to run.
     *
     * @return the expression
     */
    String value();

    /**
     * Whether the expression only works as the build writes it into the bundle,
     * so that it is never sent to the browser as a string. Set it for an
     * expression that the build has to process, such as one that reads a global
     * constant that the Vite configuration replaces with <code>define</code>.
     * The browser does not know such a constant.
     * <p>
     * It applies to the whole definition, not only to the method, since the
     * server decides per definition whether its calls can be sent as strings.
     * So when one method sets it, every method of the interface needs the
     * bundle, and so does every method of an interface that extends it. The
     * bundle is rebuilt for the marked method anyway, and it then has the other
     * methods too.
     * <p>
     * An interface annotated with {@link JsStringFallback} can not set it. On
     * an interface that extends {@link JsModuleInvokers}, it has no effect, as
     * every call of such an interface needs the bundle. An
     * {@link com.vaadin.flow.component.EventData} value or a
     * {@link com.vaadin.flow.component.DomEvent#filter()} can not be marked.
     * <p>
     * The attribute is not needed for <code>import.meta</code> or for a dynamic
     * <code>import()</code> that the browser can not load by itself, as
     * described for {@link JsDefinition}. The build finds these, and then only
     * that method needs the bundle.
     *
     * @return <code>true</code> if the expression always runs from the bundle,
     *         <code>false</code> by default
     */
    boolean requiresBundle() default false;
}
