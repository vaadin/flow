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
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.vaadin.flow.component.dependency.JsModule;

/**
 * Gives the {@link JsExpression JavaScript} of a {@link JsDefinition} that
 * extends {@link JsInvokers} or {@link JsModuleInvokers} names from a
 * JavaScript module, so an expression can call what the module exports without
 * the module publishing it on <code>window</code>.
 *
 * <pre>
 * &#64;JsDefinition
 * &#64;JsDefinitionImport(from = "./highlight.js", exports = "highlight")
 * public interface HighlightJs extends JsInvokers {
 *
 *     &#64;JsExpression("highlight(this, $0)")
 *     void highlight(String term);
 * }
 * </pre>
 *
 * The attributes name what is imported, like the parts of a JavaScript
 * <code>import</code> statement:
 * <code>&#64;JsDefinitionImport(from = "./my.js", defaultExport = "a", namespace = "b", exports = { "c", "d" })</code>
 * gives the expressions what
 * <code>import a, { c, d }, * as b from "./my.js"</code> would. Each attribute
 * is optional and they can be combined, but at least one name is needed: a
 * module that is only loaded for its side effects is declared with
 * {@link JsModule} instead. The exception is an interface that extends
 * {@link JsModuleInvokers}, whose one import without names is the module its
 * JavaScript runs on as <code>this</code>.
 * <p>
 * The default export is reached through {@link #defaultExport()}, or as
 * <code>default</code> of the {@link #namespace()}. A named export keeps its
 * name and can not be renamed. When two modules export the same name, import
 * one of them as a {@link #namespace()} instead.
 * <p>
 * The module is loaded the first time a method of the definition that declares
 * the import is called, not when the application starts, so a module that only
 * some views need does not slow down the others. Later calls use the loaded
 * module. A {@link JsModule} on the same interface is still loaded eagerly.
 * <p>
 * Since the call waits for its modules, even ones that are already loaded, its
 * JavaScript runs after the JavaScript of the calls that follow it in the same
 * round trip, rather than in the order of the calls, and two calls that import
 * different modules may run in either order. When a later call depends on what
 * this one does, make the later call from the result of this one, for example
 * by returning {@link com.vaadin.flow.component.page.PendingJavaScriptResult}
 * and making the next call in its handler. Code that a later call relies on,
 * like the connector that a component sets up, is called through an interface
 * that extends {@link JsModuleInvokers} instead, whose modules are loaded with
 * the view.
 * <p>
 * {@link #from()} is resolved the way {@link JsModule#value()} is: a path
 * starting with <code>./</code> names a file in the frontend folder of the
 * project or in <code>META-INF/frontend</code> of a jar, and any other path
 * names an npm package or a file in one. When the build can not find the file
 * that a path starting with <code>./</code> names, it leaves the methods that
 * the annotated interface declares out of the bundle and logs an error naming
 * them, and the rest of the application keeps working. Each call of such a
 * method then throws an {@link IllegalStateException} on the server, naming the
 * module. An npm package is not looked for: when it is not installed, the
 * frontend build fails on it.
 * <p>
 * The imports belong to the interface they are declared on. A method inherited
 * from another interface sees the imports of the interface that declares it,
 * not those of the interface it is called through. Several annotations can
 * import from the same module; they are loaded as one module.
 * <p>
 * The names are given to the expression as parameters, so each one has to be a
 * JavaScript identifier that is not a reserved word, such as
 * <code>default</code> or <code>this</code>, and not <code>$0</code>,
 * <code>$1</code>, &hellip;, which name the arguments of the call, or
 * <code>$executionContext</code>, which Flow reserves. A name can be declared
 * only once by the imports of an interface. The expression runs in a function
 * of its own, so <code>arguments</code> in it holds the imported values rather
 * than the arguments of the call: use <code>$0</code>, <code>$1</code>,
 * &hellip; instead.
 * <p>
 * The annotation applies to an interface whose methods are called through a
 * definition that extends {@link JsInvokers} or {@link JsModuleInvokers}, the
 * definition itself or an interface it extends, and is ignored, with an error
 * in the log of the build, on a class. The functions of a {@link JsSnippets}
 * interface are not asynchronous and can not wait for a module to load, and an
 * interface annotated with {@link JsStringFallback} stands in for JavaScript
 * that names nothing of a module, so both are refused, as is an annotation that
 * names nothing. The imports are given only to the methods the annotated
 * interface declares itself, so an interface that declares no method of its
 * own, such as a definition that only inherits its methods, is refused too:
 * annotate the interface that declares the methods instead.
 *
 * @see JsDefinition
 * @see JsInvokers
 * @see JsModuleInvokers
 * @see JsModule
 * @since 25.5
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(JsDefinitionImport.Container.class)
public @interface JsDefinitionImport {

    /**
     * The module to import from, resolved the way {@link JsModule#value()} is.
     *
     * @return the path of the module
     */
    String from();

    /**
     * The name the default export of the module is given, like <code>a</code>
     * in <code>import a from "./my.js"</code>. Empty for none.
     *
     * @return the name of the default export, or an empty string
     */
    String defaultExport() default "";

    /**
     * The name the whole module is given, like <code>b</code> in
     * <code>import * as b from "./my.js"</code>. Empty for none.
     *
     * @return the name of the module, or an empty string
     */
    String namespace() default "";

    /**
     * The named exports of the module to import, each under its own name, like
     * <code>c</code> and <code>d</code> in
     * <code>import { c, d } from "./my.js"</code>.
     *
     * @return the names of the exports, empty for none
     */
    String[] exports() default {};

    /**
     * Internal annotation to enable use of multiple {@link JsDefinitionImport}
     * annotations.
     */
    @Documented
    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @interface Container {

        /**
         * Internally used to enable use of multiple {@link JsDefinitionImport}
         * annotations.
         *
         * @return the imports
         */
        JsDefinitionImport[] value();
    }
}
