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
package com.vaadin.flow.component.dependency;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.shared.ui.LoadMode;

/**
 * Defines JavaScript dependencies on a {@link Component} class. For adding
 * multiple JavaScript files for a single component, you can use this annotation
 * multiple times.
 * <p>
 * It is guaranteed that dependencies will be loaded only once. The files loaded
 * will be in the same order as the annotations were on the class. However,
 * loading order is only guaranteed on a class level; Annotations from different
 * classes may appear in different order, grouped by the annotated class. Also,
 * files identified by {@code @JavaScript} will be loaded after
 * {@link com.vaadin.flow.component.dependency.JsModule} and before
 * {@link com.vaadin.flow.component.dependency.CssImport}.
 * <p>
 * NOTE: Bundled frontend resources are combined into one big bundle. This
 * means, that a bundled JavaScript file loaded by one class will be present on
 * a view constructed by another class. For example, if there are two classes
 * {@code RootRoute} annotated with {@code @Route("")}, and another class
 * {@code RouteA} annotated with {@code @Route("route-a")} and
 * {@code @JavaScript("./src/javascript.js")}, the {@code javascript.js} will be
 * run on the root route as well. This does not apply to resources loaded at
 * runtime, such as a {@code @JavaScript} with {@link #type()} set to
 * {@link Type#MODULE}, which are loaded per page and never bundled.
 * <p>
 * Values with a runtime prefix ({@code http://}, {@code https://}, {@code //},
 * {@code context://}, {@code base://} or a leading {@code /}) are never bundled
 * and are loaded at runtime instead, in the same way as
 * {@link Page#addJavaScript(String)}. The same applies to a URL with any other
 * scheme (a value containing {@code ://}). Whether the resulting {@code script}
 * element is a classic script or a module is decided by {@link #type()}. On an
 * {@link com.vaadin.flow.component.page.AppShellConfigurator}, such values are
 * added to the initial page as {@code script} elements; {@link LoadMode#INLINE}
 * is not supported there. Values on an interface are loaded at runtime for the
 * components that implement it. On any other class that is not a component,
 * such as a {@code VaadinServiceInitListener}, such values are not loaded at
 * all. Files loaded at runtime are served by the servlet container from the
 * same locations as {@link StyleSheet} files.
 * <p>
 * Other paths used in the {@link JavaScript#value()} method are considered as
 * relative to {@code frontend} directory and they are bundled and added to the
 * page as a JavaScript module (a {@code script} element with
 * {@code type="module"}). In this case a {@link JavaScript} annotation behaves
 * exactly as a {@link JsModule} annotation. This bundled interpretation is
 * deprecated: use {@link JsModule} with the same value to keep bundling the
 * file, or serve the file as a static resource and reference it with a runtime
 * prefix (or {@link Type#MODULE}) to load it at runtime.
 * <p>
 * Setting {@link #type()} to {@link Type#MODULE} opts out of that bundling: the
 * file is then always loaded at runtime as a {@code script} element with
 * {@code type="module"}, even when the value is a bare relative path, which is
 * resolved against the servlet context root. Use it for hand-authored or
 * CDN-hosted ES modules that should not go through Vite; for build-time bundled
 * ES modules use {@link JsModule} instead.
 * <p>
 * It's not possible to execute a function defined in JavaScript module via
 *
 * <pre>
 *
 * <code>
 * UI.getCurrent().getPage().executeJs("some_function_definied_in_module()");
 * </code>
 * </pre>
 *
 * because the function is private there (unless it's explicitly exposed). The
 * JavaScript where the function is defined should be loaded at runtime with the
 * default {@link Type#SCRIPT} (for example {@code context://foo.js} or an
 * external URL) or added using {@link Page#addJavaScript(String)}: in this case
 * all declared functions become available in the global scope.
 *
 *
 * @author Vaadin Ltd
 * @since 1.0
 * @see Page#addJavaScript(String)
 * @see Page#addJavaScript(String, LoadMode, Type)
 * @see JsModule
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Inherited
@Documented
@Repeatable(JavaScript.Container.class)
public @interface JavaScript {

    /**
     * The kind of {@code <script>} tag to render for the dependency.
     * 
     * @since 25.4
     */
    enum Type {
        /**
         * Render a classic {@code <script>} tag. Functions declared in the
         * loaded file become available in the global scope.
         */
        SCRIPT,
        /**
         * Render a {@code <script type="module">} tag. The loaded file is
         * treated as an ES module: functions and variables declared in it are
         * private to the module unless explicitly exported. The file is loaded
         * at runtime and is not bundled, even when the URL is a bare relative
         * path. Use this for hand-authored or CDN-hosted modules that should
         * not go through Vite. For build-time bundled ES modules use
         * {@link JsModule} instead.
         * <p>
         * {@link LoadMode#EAGER} and {@link LoadMode#LAZY} are supported;
         * {@link LoadMode#INLINE} is not, as the browser cannot be given the
         * contents of a module without also losing the module's identity. Use
         * {@link #SCRIPT} if the contents must be inlined into the page.
         */
        MODULE
    }

    /**
     * JavaScript file URL to load before using the annotated {@link Component}
     * in the browser.
     * <p>
     * URL resolution rules, in order:
     * <ul>
     * <li>{@code http://...}, {@code https://...}, {@code //...} — used
     * unchanged.</li>
     * <li>{@code context://foo.js} — resolved against the servlet context root
     * (independent of the Vaadin servlet mapping).</li>
     * <li>{@code base://foo.js} — resolved against the page's {@code <base>}
     * URI, i.e. the Vaadin servlet mapping path.</li>
     * <li>{@code /foo.js} — used unchanged as an absolute server path. A value
     * with a leading {@code /} that contains a path traversal ({@code ..}) is
     * rejected with a warning and not loaded.</li>
     * <li>A URL with any other scheme (a value containing {@code ://}) — used
     * unchanged.</li>
     * <li>Any other value (bare relative, {@code "./foo.js"},
     * {@code "../foo.js"}) is currently treated as a bundle source for
     * backwards compatibility — see the class Javadoc on bundled values.
     * Migrate to {@code @JavaScript("context://foo.js")} for runtime loading or
     * to {@link JsModule} for bundling.</li>
     * </ul>
     * <p>
     * When {@link #type()} is {@link Type#MODULE}, the value is loaded at
     * runtime regardless of whether it has a URL prefix; bare relative paths
     * are normalized to {@code context://<value>} and served as static
     * resources by the servlet container. A value that is not an external URL
     * (no scheme and no leading {@code //}) and contains a path traversal
     * ({@code ..}), such as {@code ../foo.js}, is rejected with a warning and
     * not loaded.
     *
     * @return a JavaScript file URL
     */
    String value();

    /**
     * The kind of {@code <script>} tag to use when loading the file. Defaults
     * to {@link Type#SCRIPT} (a classic {@code <script>} element). Set to
     * {@link Type#MODULE} to render a {@code <script type="module">} element
     * instead, e.g. for hand-authored or CDN-hosted ES modules that should not
     * go through Vite. For build-time bundled ES modules use {@link JsModule}
     * instead.
     *
     * @return the kind of script tag to render
     * @since 25.4
     */
    Type type() default Type.SCRIPT;

    /**
     * Defines if the JavaScript should be loaded only when running in
     * development mode (for development tooling etc.) or if it should always be
     * loaded.
     * <p>
     * By default, scripts are always loaded.
     *
     * @return {@code true} to load the script only in development mode,
     *         {@code false} to always load it
     * @since 24.2
     */
    boolean developmentOnly() default false;

    /**
     * Determines the dependency load mode. Refer to {@link LoadMode} for the
     * details.
     * <p>
     * {@link LoadMode#INLINE} cannot be combined with {@link Type#MODULE}; such
     * a combination is rejected with an {@link IllegalArgumentException} when
     * the dependency is added to the page.
     *
     * @return load mode for the dependency
     */
    LoadMode loadMode() default LoadMode.EAGER;

    /**
     * Internal annotation to enable use of multiple {@link JavaScript}
     * annotations.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @Inherited
    @Documented
    public @interface Container {

        /**
         * Internally used to enable use of multiple {@link JavaScript}
         * annotations.
         *
         * @return an array of the JavaScript annotations
         */
        JavaScript[] value();
    }

}
