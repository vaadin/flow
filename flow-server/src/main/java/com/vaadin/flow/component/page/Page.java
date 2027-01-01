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
package com.vaadin.flow.component.page;

import java.io.Serializable;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.Direction;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.internal.DependencyList;
import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import com.vaadin.flow.component.internal.UIInternals.JavaScriptInvocation;
import com.vaadin.flow.dom.DomListenerRegistration;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.Element.ElementJs;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.ContentSecurityPolicyViolationReporter;
import com.vaadin.flow.internal.CssBundler;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.SuppressForbidden;
import com.vaadin.flow.internal.UrlUtil;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.js.OptionalElement;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.js.internal.JsWithExecutionContext;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.ContentSecurityPolicyViolationException;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.shared.ui.Dependency;
import com.vaadin.flow.shared.ui.Dependency.Type;
import com.vaadin.flow.shared.ui.LoadMode;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;

/**
 * Represents the web page open in the browser, containing the UI it is
 * connected to.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class Page implements Serializable {

    private static final Logger LOGGER = LoggerFactory.getLogger(Page.class);

    private final UI ui;
    private final History history;
    private DomListenerRegistration resizeReceiver;
    private ArrayList<BrowserWindowResizeListener> resizeListeners;
    private ValueSignal<WindowSize> windowSizeSignal;
    private final ValueSignal<PageVisibility> pageVisibilitySignal = new ValueSignal<>(
            PageVisibility.UNKNOWN);
    private final Signal<PageVisibility> pageVisibilityReadOnly = pageVisibilitySignal
            .asReadonly();

    /**
     * Creates a page instance for the given UI.
     *
     * @param ui
     *            the UI that this page instance is connected to
     */
    public Page(UI ui) {
        this.ui = ui;
        history = new History(ui);
        ui.getElement()
                .addEventListener("vaadin-page-visibility-change",
                        e -> setPageVisibility(e.getEventDetail(String.class)))
                .addEventDetail().debounce(100).allowInert();
    }

    /**
     * Sets the page title. The title is displayed by the browser e.g. as the
     * title of the browser window or tab.
     * <p>
     * To clear the page title, use an empty string.
     *
     * @param title
     *            the page title to set, not <code>null</code>
     */
    public void setTitle(String title) {
        if (title == null) {
            throw new IllegalArgumentException("Cannot set a null page title.");
        }

        ui.getInternals().setTitle(title);
    }

    /**
     * Sets the color scheme for the page.
     * <p>
     * The color scheme is applied via both a theme attribute and the
     * color-scheme CSS property on the html element. The theme attribute allows
     * CSS to target different color schemes (e.g.,
     * {@code html[theme~="dark"]}), while the color-scheme property ensures
     * browser UI adaptation works even for custom themes that don't define
     * their own color-scheme CSS rules.
     *
     * @param colorScheme
     *            the color scheme to set (e.g., ColorScheme.Value.DARK,
     *            ColorScheme.Value.LIGHT), or {@code null} to reset to NORMAL
     * @since 25.0
     */
    public void setColorScheme(ColorScheme.Value colorScheme) {
        if (colorScheme == null || colorScheme == ColorScheme.Value.NORMAL) {
            executeJs(PageJs.class).resetColorScheme();
            getExtendedClientDetails().setColorScheme(ColorScheme.Value.NORMAL);
        } else {
            executeJs(PageJs.class).setColorScheme(colorScheme.getThemeValue(),
                    colorScheme.getValue());
            getExtendedClientDetails().setColorScheme(colorScheme);
        }
    }

    /**
     * Gets the color scheme for the page.
     * <p>
     * Note that this method returns the server-side cached value and will not
     * detect color scheme changes made directly via JavaScript or browser
     * developer tools.
     *
     * @return the color scheme value, never {@code null}
     * @since 25.0
     */
    public ColorScheme.Value getColorScheme() {
        return getExtendedClientDetails().getColorScheme();
    }

    /**
     * Adds the given style sheet to the page and ensures that it is loaded
     * successfully.
     * <p>
     * Relative URLs are resolved against the page's base URI, which is the
     * Vaadin servlet mapping path. So if the {@code url} value is
     * {@code "some.js"}, the servlet is mapped to the context root and
     * {@code src/main/webapp} is used as a location for static web resources
     * (which is the default location), then the file system path for the
     * resource should be {@code src/main/webapp/some.js}.
     * <p>
     * You can prefix the URL with {@code context://} to make it relative to the
     * context path or use an absolute URL to refer to files outside the
     * frontend directory. The {@code context://} and {@code base://} rules of
     * {@link StyleSheet#value()} apply here as well.
     * <p>
     * For component related style sheet dependencies, you should use the
     * {@link StyleSheet @StyleSheet} annotation.
     * <p>
     * Is is guaranteed that style sheet will be loaded before the first page
     * load. For more options, refer to {@link #addStyleSheet(String, LoadMode)}
     *
     * @param url
     *            the URL to load the style sheet from, not <code>null</code>
     * @return a registration object that can be used to remove the style sheet
     */
    public Registration addStyleSheet(String url) {
        return addStyleSheet(url, LoadMode.EAGER);
    }

    /**
     * Adds the given style sheet to the page and ensures that it is loaded
     * successfully.
     * <p>
     * Relative URLs are resolved against the page's base URI, which is the
     * Vaadin servlet mapping path. So if the {@code url} value is
     * {@code "some.js"}, the servlet is mapped to the context root and
     * {@code src/main/webapp} is used as a location for static web resources
     * (which is the default location), then the file system path for the
     * resource should be {@code src/main/webapp/some.js}.
     * <p>
     * You can prefix the URL with {@code context://} to make it relative to the
     * context path or use an absolute URL to refer to files outside the
     * frontend directory. The {@code context://} and {@code base://} rules of
     * {@link StyleSheet#value()} apply here as well.
     * <p>
     * For component related style sheet dependencies, you should use the
     * {@link StyleSheet @StyleSheet} annotation.
     *
     * @param url
     *            the URL to load the style sheet from, not <code>null</code>
     * @param loadMode
     *            determines dependency load mode, refer to {@link LoadMode} for
     *            details
     * @return a registration object that can be used to remove the style sheet
     * @see #addStyleSheet(String, LoadMode, String)
     */
    public Registration addStyleSheet(String url, LoadMode loadMode) {
        return addStyleSheet(url, loadMode, null);
    }

    /**
     * Adds the given style sheet to the page into a CSS cascade layer and
     * ensures that it is loaded successfully.
     * <p>
     * Styles in a layer have lower priority than styles outside of any layer,
     * regardless of selector specificity.
     * <p>
     * Relative URLs and the {@code context://} prefix are handled as in
     * {@link #addStyleSheet(String, LoadMode)}.
     * <p>
     * A style sheet is loaded only once per URL. Adding a URL that is already
     * on the page keeps it in the layer it was first added to, and logs a
     * warning if the layers differ.
     * <p>
     * For component related style sheet dependencies, you should use the
     * {@link StyleSheet#layer() layer} attribute of the
     * {@link StyleSheet @StyleSheet} annotation.
     *
     * @param url
     *            the URL to load the style sheet from, not <code>null</code>
     * @param loadMode
     *            determines dependency load mode, refer to {@link LoadMode} for
     *            details
     * @param layer
     *            the name of the cascade layer, such as {@code theme} or
     *            {@code theme.base}, or {@code null} to not use a layer
     * @return a registration object that can be used to remove the style sheet
     * @throws IllegalArgumentException
     *             if {@code layer} is not a valid cascade layer name
     * @since 25.4
     */
    public Registration addStyleSheet(String url, LoadMode loadMode,
            String layer) {
        if (layer != null) {
            CssBundler.validateLayerName(layer);
        }
        DependencyList dependencyList = ui.getInternals().getDependencyList();

        // Check if dependency already exists with this URL
        Dependency existing = dependencyList.getDependencyByUrl(url,
                Type.STYLESHEET);
        if (existing != null && !Objects.equals(existing.getLayer(), layer)
                && LOGGER.isWarnEnabled()) {
            // The browser has already loaded the URL and keeps it as it is
            LOGGER.warn(
                    "Style sheet {} is already added {}, so it is not added"
                            + " again {}",
                    url, describeLayer(existing.getLayer()),
                    describeLayer(layer));
        }
        String dependencyId;

        if (existing != null && existing.getId() != null) {
            // Reuse the existing dependency's ID for duplicates
            dependencyId = existing.getId();
        } else {
            // Create new ID for new dependencies
            dependencyId = UUID.randomUUID().toString();
        }

        Dependency dependency = new Dependency(Type.STYLESHEET, url, loadMode,
                dependencyId, layer);
        dependencyList.add(dependency);

        // Return Registration for removal
        return () -> ui.getInternals().removeStyleSheet(dependencyId);
    }

    private static String describeLayer(String layer) {
        return layer == null ? "without a layer" : ("to layer '" + layer + "'");
    }

    /**
     * Adds the given JavaScript to the page and ensures that it is loaded
     * successfully.
     * <p>
     * Relative URLs are resolved against the page's base URI, which is the
     * Vaadin servlet mapping path. So if the {@code url} value is
     * {@code "some.js"}, the servlet is mapped to the context root and
     * {@code src/main/webapp} is used as a location for static web resources
     * (which is the default location), then the file system path for the
     * resource should be {@code src/main/webapp/some.js}.
     * <p>
     * You can prefix the URL with {@code context://} to make it relative to the
     * context path or use an absolute URL to refer to files outside the
     * frontend directory. The {@code context://} and {@code base://} rules of
     * {@link JavaScript#value()} apply here as well.
     * <p>
     * For component related JavaScript dependencies, you should use the
     * {@link JavaScript @JavaScript} annotation.
     * <p>
     * Is is guaranteed that script will be loaded before the first page load.
     * For more options, refer to {@link #addJavaScript(String, LoadMode)}
     *
     * @param url
     *            the URL to load the JavaScript from, not <code>null</code>
     */
    public void addJavaScript(String url) {
        addJavaScript(url, LoadMode.EAGER);
    }

    /**
     * Adds the given JavaScript to the page and ensures that it is loaded
     * successfully.
     * <p>
     * Relative URLs are resolved against the page's base URI, which is the
     * Vaadin servlet mapping path. So if the {@code url} value is
     * {@code "some.js"}, the servlet is mapped to the context root and
     * {@code src/main/webapp} is used as a location for static web resources
     * (which is the default location), then the file system path for the
     * resource should be {@code src/main/webapp/some.js}.
     * <p>
     * You can prefix the URL with {@code context://} to make it relative to the
     * context path or use an absolute URL to refer to files outside the
     * frontend directory. The {@code context://} and {@code base://} rules of
     * {@link JavaScript#value()} apply here as well.
     * <p>
     * For component related JavaScript dependencies, you should use the
     * {@link JavaScript @JavaScript} annotation.
     *
     * @param url
     *            the URL to load the JavaScript from, not <code>null</code>
     * @param loadMode
     *            determines dependency load mode, refer to {@link LoadMode} for
     *            details
     */
    public void addJavaScript(String url, LoadMode loadMode) {
        addJavaScript(url, loadMode, JavaScript.Type.SCRIPT);
    }

    /**
     * Adds the given JavaScript to the page and ensures that it is loaded
     * successfully.
     * <p>
     * Relative URLs are resolved against the page's base URI, which is the
     * Vaadin servlet mapping path. You can prefix the URL with
     * {@code context://} to make it relative to the context path or use an
     * absolute URL to refer to files outside the frontend directory. The
     * {@code context://} and {@code base://} rules of
     * {@link JavaScript#value()} apply here as well.
     * <p>
     * The {@code type} parameter selects the kind of {@code <script>} tag the
     * browser receives: {@link JavaScript.Type#SCRIPT} renders a classic
     * {@code <script>} element (the default of {@link #addJavaScript(String)});
     * {@link JavaScript.Type#MODULE} renders a {@code <script type="module">}
     * element, which is the recommended way to load runtime ES modules
     * (replaces the deprecated {@link #addJsModule(String)}).
     * <p>
     * {@link JavaScript.Type#MODULE} supports {@link LoadMode#EAGER} and
     * {@link LoadMode#LAZY}, but not {@link LoadMode#INLINE}: the browser
     * cannot be given the contents of a module without also losing the module's
     * identity, so use {@link JavaScript.Type#SCRIPT} if the contents must be
     * inlined into the page.
     * <p>
     * For component related JavaScript dependencies, you should use the
     * {@link JavaScript @JavaScript} annotation.
     *
     * @param url
     *            the URL to load the JavaScript from, not <code>null</code>
     * @param loadMode
     *            determines dependency load mode, refer to {@link LoadMode} for
     *            details
     * @param type
     *            the kind of {@code <script>} tag to render; {@code null} is
     *            treated as {@link JavaScript.Type#SCRIPT}
     * @throws IllegalArgumentException
     *             if {@code type} is {@link JavaScript.Type#MODULE} and
     *             {@code loadMode} is {@link LoadMode#INLINE}
     * @since 25.4
     */
    public void addJavaScript(String url, LoadMode loadMode,
            JavaScript.Type type) {
        if (type == JavaScript.Type.MODULE && loadMode == LoadMode.INLINE) {
            throw new IllegalArgumentException(
                    "Inline load mode is not supported for JavaScript.Type.MODULE ("
                            + url
                            + "). Use LoadMode.EAGER or LoadMode.LAZY, or JavaScript.Type.SCRIPT if the contents must be inlined into the page.");
        }
        Type dependencyType = type == JavaScript.Type.MODULE ? Type.JS_MODULE
                : Type.JAVASCRIPT;
        addDependency(new Dependency(dependencyType, url, loadMode));
    }

    /**
     * Adds the given external JavaScript module to the page and ensures that it
     * is loaded successfully.
     * <p>
     * If the JavaScript modules do not need to be added dynamically, you should
     * use the {@link JsModule @JsModule} annotation instead.
     *
     * @param url
     *            the URL to load the JavaScript module from, not
     *            <code>null</code>
     * @deprecated use {@link #addJavaScript(String, LoadMode, JavaScript.Type)}
     *             with {@link JavaScript.Type#MODULE} instead. The new overload
     *             also accepts a {@link LoadMode}.
     * @since 2.0
     */
    @Deprecated(since = "25.4")
    public void addJsModule(String url) {
        if (UrlUtil.isExternal(url) || url.startsWith("/")) {
            addDependency(new Dependency(Type.JS_MODULE, url, LoadMode.EAGER));
        } else {
            throw new IllegalArgumentException(
                    "url argument must contains either a protocol (eg. starts with \"http://\" or \"//\"), or starts with \"/\".");
        }
    }

    /**
     * Adds a dynamic import using a JavaScript {@code expression} which is
     * supposed to return a JavaScript {@code Promise}.
     * <p>
     * No change will be applied on the client side until resulting
     * {@code Promise} of the {@code expression} is completed. It behaves like
     * other dependencies ({@link #addJavaScript(String)},
     * {@link #addJsModule(String)}, etc.)
     * <p>
     * The browser compiles the expression from a string, which a Content
     * Security Policy without {@code unsafe-eval} blocks. Use
     * {@link #addDynamicImport(JsFunction)} with a function declared by a
     * {@link JsSnippets} interface to keep the JavaScript in the bundle.
     *
     * @param expression
     *            the JavaScript expression which return a Promise
     * @see #addDynamicImport(JsFunction)
     * @since 2.1
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, unless the string is declared in an
     *             interface marked with
     *             {@link com.vaadin.flow.js.JsStringFallback}
     */
    public void addDynamicImport(String expression) {
        JsCall fallback = JsStringFallbacks.findDeclaredFunction(expression,
                new Object[0]);
        if (fallback != null) {
            addDynamicImport(JsFunction.ofDeclaredCall(fallback));
            return;
        }
        ContentSecurityPolicyViolationReporter
                .reportStringDynamicImport(expression);
        addDependency(new Dependency(Type.DYNAMIC_IMPORT, expression));
    }

    /**
     * Adds a dynamic import that calls the given function, which is supposed to
     * return a JavaScript {@code Promise}.
     * <p>
     * No change will be applied on the client side until the resulting
     * {@code Promise} is completed, as with {@link #addDynamicImport(String)}.
     * Unlike that method, which sends an expression that the browser compiles,
     * this one sends a function value, so a function declared by a
     * {@link JsSnippets} interface and obtained from
     * {@link JsSnippets#of(Class)} loads without anything being compiled in the
     * browser:
     *
     * <pre>
     * &#64;JsDefinition
     * public interface ReportEditorJs extends JsSnippets {
     *     &#64;JsExpression("return import('./report-editor/report-editor.js');")
     *     JsFunction loadEditor();
     * }
     *
     * page.addDynamicImport(JsSnippets.of(ReportEditorJs.class).loadEditor());
     * // Defined by the time it is attached, as the import blocks later changes
     * layout.add(new ReportEditor());
     * </pre>
     *
     * The build puts the expression into the bundle, where the bundler can
     * split a module imported with a literal path into a file of its own that
     * is loaded only when the import runs. A path starting with {@code ./}
     * names a file in the frontend folder or in {@code META-INF/frontend} of a
     * jar, as for {@link com.vaadin.flow.component.dependency.JsModule}.
     * <p>
     * A function that is added again with the same captured values is loaded
     * only once. The function cannot capture an element or a component,
     * attached or not, as the browser loads dependencies before it applies the
     * changes of the same round trip, and a detached element cannot be
     * referenced. This is checked for a capture itself and for what a
     * collection, a map, an array or a captured function holds. Bean properties
     * are only checked for attached elements; a detached one in a bean is sent
     * as {@code null}, as it is for any other value sent to the browser.
     *
     * @param dynamicImport
     *            the function that returns a Promise, not {@code null}
     * @throws IllegalArgumentException
     *             if the function captures an element or a component, as
     *             described above
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN
     *             WARN} or
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT
     *             STRICT}, if the production bundle lacks the function of a
     *             snippet in the function, see
     *             {@link com.vaadin.flow.js.JsSnippets}
     * @since 25.4
     */
    public void addDynamicImport(JsFunction dynamicImport) {
        JsDefinitionProxy.requireSnippetsBundled(dynamicImport);
        addDependency(new Dependency(dynamicImport));
    }

    /**
     * Asynchronously runs the JavaScript that the given interface declares in
     * the browser, through an implementation of the interface that this method
     * answers with: calling a method of the implementation runs the JavaScript
     * that the method declares, with the arguments of the call as its
     * parameters.
     * <p>
     * The interface is annotated with {@link JsDefinition}, which is what the
     * build finds it by, extends {@link JsInvokers}, and each of its methods
     * declares the JavaScript it runs with {@link JsExpression}:
     *
     * <pre>
     * &#64;JsDefinition
     * public interface ClipboardJs extends JsInvokers {
     *     &#64;JsExpression("return navigator.clipboard.readText()")
     *     PendingJavaScriptResult readText();
     * }
     *
     * page.executeJs(ClipboardJs.class).readText().then(String.class,
     *         text -&gt; ...);
     * </pre>
     *
     * The declared JavaScript runs the way an expression given to
     * {@link #executeJs(String, Object...)} does: in an <code>async</code>
     * JavaScript method, with the arguments of the call as <code>$0</code>,
     * <code>$1</code>, and so on, and a method that returns
     * {@link PendingJavaScriptResult} can be used to retrieve the
     * <code>return</code> value the same way. It runs on nothing in particular
     * - page JavaScript works on globals - where the JavaScript of
     * {@link Element#executeJs(Class)} runs on the element it was obtained
     * from. So every method of the interface is annotated with
     * {@link JsExpression}, even when {@link Element#executeJs(Class)} would
     * call the method of the same name on the element for a method without it.
     * Use {@link #executeJs(Class, JsFunction)} to call the methods of an
     * object such as <code>window</code> that way.
     * <p>
     * What differs from an expression is that nothing about the JavaScript is
     * decided at the call site: the build collects the declarations of the
     * JavaScript definitions into the bundle, and the client runs the collected
     * function after looking it up by an identifier of the JavaScript itself.
     * An optimized production build collects only the definitions it can reach
     * from the entry points of the application; see {@link JsDefinition} for
     * how to keep one that it does not reach. No expression is sent and none is
     * compiled in the browser, so the call works under a content security
     * policy without <code>unsafe-eval</code>, and what declared the JavaScript
     * in Java is not sent to a production browser either. When the bundle lacks
     * the JavaScript, it may be sent as a string instead, as described for
     * {@link JsDefinition}.
     * <p>
     * A call of a method that has an {@link Element}, another
     * {@link com.vaadin.flow.dom.Node} or a
     * {@link com.vaadin.flow.component.Component} parameter without
     * {@link OptionalElement} is held while that element is not attached or not
     * visible, as described for {@link #executeModuleJs(Class)}. This method
     * refuses an interface with a method that has more than one such parameter,
     * since the owner of a call would be ambiguous. Neither applies to a method
     * annotated with {@link OptionalElement}, whose calls have no owner.
     * {@link Element#executeJs(Class)} accepts such an interface, since the
     * element always owns its calls.
     * <p>
     * To call the functions of a JavaScript module, use
     * {@link #executeModuleJs(Class)}.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @return an implementation of the interface, to call the declared
     *         JavaScript through, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the type is not an interface, is not annotated with
     *             {@link JsDefinition}, also extends another marker interface,
     *             has a method that returns something other than
     *             <code>void</code>, <code>JavaScriptResult</code> or
     *             <code>PendingJavaScriptResult</code>, has a method that is
     *             not annotated with {@link JsExpression}, has a method that is
     *             not annotated with {@link OptionalElement} and has more than
     *             one element parameter without it, or is annotated with
     *             {@link com.vaadin.flow.js.JsConnectorModule}, which is used
     *             through {@link Element#initializeConnector(Class)}
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN
     *             WARN} or
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT
     *             STRICT}, if the production bundle lacks the JavaScript of the
     *             interface
     * @since 25.4
     */
    public <T extends JsInvokers> T executeJs(Class<T> definitionType) {
        return JsDefinitionProxy.create(definitionType,
                JsDefinitionProxy.Role.PAGE, this::scheduleJsCall);
    }

    /**
     * Asynchronously runs the JavaScript that the given interface declares in
     * the browser, on the object that the given function resolves, through an
     * implementation of the interface that this method answers with.
     * <p>
     * This is for calling a global object, such as <code>window</code>, the way
     * {@link Element#executeJs(Class, JsFunction)} calls an object that belongs
     * to an element. The function is called with <code>null</code> right before
     * each call runs, and the object it returns is <code>this</code> in the
     * declared JavaScript. So, unlike with {@link #executeJs(Class)}, a method
     * without {@link JsExpression} is allowed, and calls the method of the same
     * name on that object:
     *
     * <pre>
     * &#64;JsDefinition
     * public interface WindowJs extends JsInvokers {
     *     // Runs return this.alert($0) on the window
     *     void alert(String message);
     * }
     *
     * &#64;JsDefinition
     * public interface WindowContextJs extends JsSnippets {
     *     &#64;JsExpression("return window;")
     *     JsFunction window();
     * }
     *
     * JsFunction window = JsSnippets.of(WindowContextJs.class).window();
     * page.executeJs(WindowJs.class, window).alert("Hello!");
     * </pre>
     *
     * A call fails if the function returns <code>null</code> or
     * <code>undefined</code>: the error is logged in the browser and sent to a
     * handler of the result of the call.
     * <p>
     * Everything else works as described for {@link #executeJs(Class)},
     * including which element argument owns a call.
     * <p>
     * A function that is compiled from a string, as from
     * {@link JsFunction#of(String, Object...)}, is reported or refused by the
     * {@link ContentSecurityPolicyMode} of the application. A function declared
     * by a method of a {@link JsSnippets} interface is not. When the bundle
     * lacks such a function, it may be sent as a string instead, as described
     * for {@link JsDefinition}. In production mode with the mode
     * {@link ContentSecurityPolicyMode#WARN WARN} or
     * {@link ContentSecurityPolicyMode#STRICT STRICT}, each call through the
     * returned implementation throws an {@link IllegalStateException} instead.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @param context
     *            the function that resolves the object to run the calls on, not
     *            <code>null</code>
     * @return an implementation of the interface, to call the declared
     *         JavaScript through, not <code>null</code>
     * @throws IllegalArgumentException
     *             for the same reasons as {@link #executeJs(Class)}, except
     *             that a method without {@link JsExpression} is allowed
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN
     *             WARN} or
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT
     *             STRICT}, if the production bundle lacks the JavaScript of the
     *             interface
     */
    public <T extends JsInvokers> T executeJs(Class<T> definitionType,
            JsFunction context) {
        Objects.requireNonNull(context, "Context cannot be null");
        return JsDefinitionProxy.create(definitionType,
                JsDefinitionProxy.Role.PAGE_WITH_CONTEXT,
                call -> scheduleJsCall(new JavaScriptInvocation(call, context,
                        call.getExpression(), call.parametersFor(null))));
    }

    /**
     * Returns an instance of the given interface that queues calls to the
     * functions of a JavaScript module. In the JavaScript of a call, the module
     * is <code>this</code>.
     * <p>
     * Use this method when the JavaScript you call is in a module, for example
     * the connector of a component. Use {@link #executeJs(Class)} when the
     * JavaScript works on global objects, such as <code>document</code> or
     * <code>navigator</code>. The differences between the two methods are:
     * <ul>
     * <li>Here, <code>this</code> is the module. With
     * {@link #executeJs(Class)}, <code>this</code> is not a particular
     * object.</li>
     * <li>Here, a method without {@link JsExpression} calls the function of the
     * module with the same name. {@link #executeJs(Class)} refuses such a
     * method.</li>
     * <li>The interface extends {@link JsModuleInvokers} here, and
     * {@link JsInvokers} for {@link #executeJs(Class)}. One interface can not
     * be used with both methods.</li>
     * </ul>
     * Everything else works the same way: the arguments, the return types, how
     * the build collects the JavaScript, and that no JavaScript is compiled in
     * the browser.
     * <p>
     * Calling a method of the instance adds a call to the queue. The queued
     * calls are sent to the browser with the response to the current request,
     * and run there, unless they are held for a hidden element as described
     * below. In the JavaScript, <code>this</code> is the module, and the
     * arguments of the method are <code>$0</code>, <code>$1</code> and so on. A
     * method without {@link JsExpression} calls the function of the module that
     * has the same name, as <code>this.name(...)</code>. A method with
     * {@link JsExpression} runs that JavaScript instead, for example to call a
     * function with other arguments, or more than one function.
     *
     * <pre>
     * &#64;JsDefinition
     * // The module: this in the JavaScript of each method
     * &#64;JsDefinitionImport(from = "./grid-connector.js")
     * // Another module: formatRow can be used by name
     * &#64;JsDefinitionImport(from = "./grid-format.js", exports = "formatRow")
     * public interface GridConnectorJs extends JsModuleInvokers {
     *
     *     // runs this.initLazy($0) before the grid calls of the same round
     *     // trip; call it while the grid is attached, or $0 is null
     *     void initLazy(&#64;OptionalElement Element grid);
     *
     *     &#64;JsExpression("this.setRowFormatter($0, formatRow)")
     *     void useRowFormatter(Element grid);
     * }
     *
     * page.executeModuleJs(GridConnectorJs.class).initLazy(grid.getElement());
     * </pre>
     *
     * The interface must:
     * <ul>
     * <li>be annotated with {@link JsDefinition},</li>
     * <li>extend {@link JsModuleInvokers}, and no other marker interface,</li>
     * <li>when it declares methods, name its module with
     * {@link JsDefinitionImport}<code>(from = ...)</code>, without
     * <code>defaultExport</code>, <code>namespace</code> or
     * <code>exports</code>. This import is required, and only one import of the
     * interface can be written this way.</li>
     * <li>not be annotated with {@link JsStringFallback}.</li>
     * </ul>
     * Imports are not inherited. When methods are declared in an interface that
     * the definition extends, that interface needs its own import without
     * names, and its methods run with that module as <code>this</code>. An
     * interface that declares no methods, such as a definition that only
     * inherits them, must not have any {@link JsDefinitionImport}.
     * <p>
     * If a method has an {@link Element}, another
     * {@link com.vaadin.flow.dom.Node} or a
     * {@link com.vaadin.flow.component.Component} parameter without
     * {@link OptionalElement}, that element is the owner of the call, unless
     * the method itself is annotated with {@link OptionalElement}. The call is
     * held on the server while its owner is not attached or not visible, so a
     * call for a hidden component does not send its data to the browser. The
     * call is queued when the response is written while the owner is attached.
     * If the owner is detached before that, the call waits until the owner is
     * attached again. Once queued, the call is held while the owner is hidden,
     * and discarded if the owner is detached. It is queued like a call made on
     * the owner with {@link Element#executeJs(Class)}, in the order the calls
     * of the owner were made, and its answer is ignored while the owner is
     * disabled, as for such a call. An interface with a method that has more
     * than one such parameter is refused, since the owner would be ambiguous.
     * <p>
     * Whether a call survives a detach of its owner thus depends on whether a
     * response was written between the call and the detach, which the
     * application cannot tell. So after the owner is attached again, do not
     * rely on the calls made before it was detached: set the owner up again on
     * attach. A call that waited for the owner to be attached again is queued
     * ahead of the owner calls that the component of the owner makes from its
     * attach listeners or from
     * {@link com.vaadin.flow.component.Component#onAttach(com.vaadin.flow.component.AttachEvent)}.
     * A setup call made there and owned by the same element therefore runs
     * after it, and a call that needs that setup can fail in the browser. A
     * call made while the owner is detached is queued by an attach listener of
     * the element of the owner, so the owner calls made by the attach listeners
     * that were added to that element before the call are queued ahead of it.
     * <p>
     * To run a setup call before the other calls of an element, such as one
     * that installs a connector, annotate its element parameter with
     * {@link OptionalElement}. If no other parameter owns it, the call has no
     * owner. It is then queued when it is made. It runs ahead of the element
     * calls of the same round trip and of the calls that waited for the element
     * to be attached again. It is not held while the element is hidden, so it
     * must not carry component data. See {@link OptionalElement} for an element
     * parameter that does not own the call, and for a method whose calls have
     * no owner.
     * <p>
     * An {@link Element} argument that does not own the call is sent as
     * <code>null</code> when the element is not attached at the time the call
     * is sent. A method without {@link JsExpression} passes that
     * <code>null</code> on, so when the module function can not take it,
     * declare the method with {@link JsExpression} and check the argument
     * there, for example
     * <code>&#64;JsExpression("if ($1) this.linkLegend($0, $1)")</code>.
     * <p>
     * The interface can import other modules too. Each of these imports must
     * set <code>defaultExport</code>, <code>namespace</code> or
     * <code>exports</code>, and the JavaScript of a method uses what it imports
     * by those names. See {@link JsModuleInvokers} for when the modules are
     * loaded.
     * <p>
     * When the build can not find the file of a module that the interface
     * imports, including the module that is <code>this</code>, the build fails.
     * See {@link JsDefinitionImport} for which files the build checks.
     *
     * @param <T>
     *            the type of the interface
     * @param definitionType
     *            the interface that describes the module, not <code>null</code>
     * @return an instance of the interface, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the interface does not follow the rules above, if a method
     *             returns something other than <code>void</code>,
     *             <code>JavaScriptResult</code> or
     *             <code>PendingJavaScriptResult</code>, or if a method that is
     *             not annotated with {@link OptionalElement} has more than one
     *             element parameter without it
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#WARN
     *             WARN} or
     *             {@link com.vaadin.flow.server.ContentSecurityPolicyMode#STRICT
     *             STRICT}, if the production bundle lacks the JavaScript of the
     *             interface
     * @since 25.4
     */
    public <T extends JsModuleInvokers> T executeModuleJs(
            Class<T> definitionType) {
        return JsDefinitionProxy.createModuleInvokers(definitionType,
                this::scheduleJsCall);
    }

    /**
     * Schedules a call made through a JavaScript definition. A call that has an
     * owner element is scheduled the way a call made on that element is, so it
     * is held while the element is not attached or not visible. Any other call
     * is queued the way an expression given to the page is, so that the two
     * reach the client in the order they were made.
     */
    private PendingJavaScriptResult scheduleJsCall(JsCall call) {
        return scheduleJsCall(new JavaScriptInvocation(call,
                call.getExpression(), call.parametersFor(null)));
    }

    private PendingJavaScriptResult scheduleJsCall(
            JavaScriptInvocation invocation) {
        JsCall call = Objects.requireNonNull(invocation.getJsCall());
        StateNode owner = JsDefinitionProxy.findCallOwner(call);
        if (owner == null) {
            return ui.getInternals().addJavaScriptInvocation(invocation);
        }
        return PendingJavaScriptInvocation.schedule(owner, invocation);
    }

    // When updating JavaDocs here, keep in sync with Element.executeJavaScript
    /**
     * Asynchronously runs the given JavaScript expression in the browser.
     * <p>
     * The expression is executed in an <code>async</code> JavaScript method, so
     * you can utilize <code>await</code> syntax when consuming JavaScript API
     * returning a <code>Promise</code>. The returned
     * <code>PendingJavaScriptResult</code> can be used to retrieve the
     * <code>return</code> value from the JavaScript expression. If a
     * <code>Promise</code> is returned in the JavaScript expression,
     * <code>PendingJavaScriptResult</code> will report the resolved value once
     * it becomes available. If no return value handler is registered, the
     * return value will be ignored.
     * <p>
     * Return values from JavaScript can be automatically deserialized into Java
     * objects. All types supported by Jackson for JSON deserialization are
     * supported as return values, including custom bean classes.
     * <p>
     * The given parameters will be available to the expression as variables
     * named <code>$0</code>, <code>$1</code>, and so on. All types supported by
     * Jackson for JSON serialization are supported as parameters. Special
     * cases:
     * <ul>
     * <li>{@link Element} (will be sent as a DOM element reference to the
     * browser if the server-side element instance is attached when the
     * invocation is sent to the client, or as <code>null</code> if not
     * attached)
     * <li>{@link tools.jackson.databind.node.BaseJsonNode} (sent as-is without
     * additional wrapping)
     * <li>{@link JsFunction} (manifested as a callable JavaScript function with
     * its captured parameters pre-bound)
     * <li>A snippet declared by a {@link JsSnippets} interface, also inside a
     * JSON tree, a map, a list or a bean (manifested as a callable JavaScript
     * function). A {@link JsFunction} with a body is only supported as a
     * parameter of its own, not inside one of these. If the session is
     * serialized before the call is sent, a JSON tree inside a bean loses its
     * snippets.
     * </ul>
     * Note that the parameter variables can only be used in contexts where a
     * JavaScript variable can be used. You should for instance do
     * <code>'prefix' + $0</code> instead of <code>'prefix$0'</code> and
     * <code>value[$0]</code> instead of <code>value.$0</code> since JavaScript
     * variables aren't evaluated inside strings or property names.
     * <p>
     * The invocation belongs to the UI, not to an element, so an
     * {@link Element} parameter does not hold it: it is sent with the next
     * response, with all its parameters, even while that element is hidden.
     * Send the data of a component that can be hidden in a call that its
     * element owns instead, such as one made with
     * {@link Element#executeJs(Class)}, or with {@link #executeJs(Class)} or
     * {@link #executeModuleJs(Class)} with the element as an argument. Such a
     * call is held while the element is hidden.
     * <p>
     * The expression is sent to the browser and compiled there, which a content
     * security policy without <code>unsafe-eval</code> does not allow, so the
     * {@link ContentSecurityPolicyMode} of the application reports or refuses
     * the call. {@link #executeJs(Class)} runs JavaScript that is declared in
     * Java and collected into the bundle instead, and sends no expression.
     *
     * @param expression
     *            the JavaScript expression to invoke
     * @param parameters
     *            parameters to pass to the expression, or <code>null</code> for
     *            no parameters
     * @return a pending result that can be used to get a value returned from
     *         the expression
     * @see #executeJs(Class)
     * @since 25.0
     * @throws IllegalArgumentException
     *             if a parameter has a type that can not be sent to the
     *             browser, such as a {@link JsFunction} with a body inside a
     *             map
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, unless the string is declared in an
     *             interface marked with
     *             {@link com.vaadin.flow.js.JsStringFallback}
     */
    @SuppressForbidden
    public PendingJavaScriptResult executeJs(String expression,
            Object... parameters) {
        Object[] arguments = parameters == null ? new Object[0] : parameters;
        JsCall fallback = JsStringFallbacks.findDeclaredCall(expression,
                arguments);
        if (fallback != null) {
            return ui.getInternals().addJavaScriptInvocation(fallback);
        }
        ContentSecurityPolicyViolationReporter.reportStringExecuteJs(expression,
                arguments.length);
        return ui.getInternals().addJavaScriptInvocation(
                new JavaScriptInvocation(expression, arguments));
    }

    /**
     * Executes the given JavaScript expression in the browser.
     *
     * @deprecated Use {@link #executeJs(String, Object...)} instead. This
     *             method exists only for binary compatibility.
     * @param expression
     *            the JavaScript expression to execute
     * @param parameters
     *            parameters to pass to the expression, or <code>null</code> for
     *            no parameters
     * @return a pending result that can be used to get a value returned from
     *         the expression
     * @since 2.0
     */
    @Deprecated
    @SuppressForbidden
    public PendingJavaScriptResult executeJs(String expression,
            Serializable[] parameters) {
        return executeJs(expression, (Object[]) parameters);
    }

    /**
     * Gets a representation of <code>window.history</code> for this page.
     *
     * @return the history representation
     */
    public History getHistory() {
        return history;
    }

    /**
     * Reloads the page in the browser.
     */
    public void reload() {
        executeJs(PageJs.class).reload();
    }

    /**
     * Returns a signal that tracks the current browser window size.
     * <p>
     * The signal is lazily initialized on first access and automatically
     * updates when the browser window is resized. The initial value uses
     * dimensions from {@link ExtendedClientDetails} if available, otherwise
     * defaults to 0x0.
     * <p>
     * The returned signal is read-only.
     *
     * @return a read-only signal with the current window size
     * @since 25.1
     */
    public Signal<WindowSize> windowSizeSignal() {
        ensureWindowSizeSignal();
        return windowSizeSignal.asReadonly();
    }

    /**
     * Sets the window size in the signal. Used by {@link ExtendedClientDetails}
     * to feed bootstrap data into the signal.
     *
     * @param width
     *            the window inner width
     * @param height
     *            the window inner height
     */
    void setWindowSize(int width, int height) {
        ensureWindowSizeSignal();
        windowSizeSignal
                .set(new WindowSize(Math.max(width, 0), Math.max(height, 0)));
    }

    private void ensureWindowSizeSignal() {
        if (windowSizeSignal == null) {
            windowSizeSignal = new ValueSignal<>(new WindowSize(0, 0));
        }
        ensureResizeListener();
    }

    /**
     * Adds a new {@link BrowserWindowResizeListener} to this UI. The listener
     * will be notified whenever the browser window within which this UI resides
     * is resized.
     *
     * @param resizeListener
     *            the listener to add, not {@code null}
     * @return a registration object for removing the listener
     *
     * @see BrowserWindowResizeListener#browserWindowResized(BrowserWindowResizeEvent)
     * @see Registration
     * @since 1.2
     */
    public Registration addBrowserWindowResizeListener(
            BrowserWindowResizeListener resizeListener) {
        Objects.requireNonNull(resizeListener);
        ensureResizeListener();
        if (resizeListeners == null) {
            resizeListeners = new ArrayList<>(1);
        }
        resizeListeners.add(resizeListener);
        return () -> resizeListeners.remove(resizeListener);
    }

    private void ensureResizeListener() {
        if (resizeReceiver == null) {
            // "republish" on the UI element, so can be listened with core APIs
            ui.getElement().executeJs(ElementJs.class).forwardWindowResize();
            resizeReceiver = ui.getElement()
                    .addEventListener("window-resize", e -> {
                        int w = e.getEventData().get("event.w").intValue();
                        int h = e.getEventData().get("event.h").intValue();
                        if (windowSizeSignal != null) {
                            windowSizeSignal.set(new WindowSize(w, h));
                        }
                        if (resizeListeners != null) {
                            var evt = new BrowserWindowResizeEvent(this, w, h);
                            new ArrayList<>(resizeListeners)
                                    .forEach(l -> l.browserWindowResized(evt));
                        }
                    }).addEventDataPath("event.w").addEventDataPath("event.h")
                    .debounce(300).allowInert();
        }
    }

    /**
     * Returns a read-only signal that tracks the browser tab's visibility and
     * focus state.
     * <p>
     * The signal distinguishes between {@link PageVisibility#VISIBLE VISIBLE}
     * (tab shown and focused), {@link PageVisibility#VISIBLE_NOT_FOCUSED
     * VISIBLE_NOT_FOCUSED} (tab shown but behind another window or another
     * application has focus), {@link PageVisibility#HIDDEN HIDDEN} (tab in
     * background, minimized, or on a different virtual desktop), and
     * {@link PageVisibility#UNKNOWN UNKNOWN} (the initial value, replaced with
     * a real one before any user code observes the signal).
     * <p>
     * The signal value is seeded from the initial client bootstrap, so user
     * code always sees a real value. Subscribe with
     * {@code Signal.effect(owner, ...)} to react to changes; call
     * {@code pageVisibilitySignal().peek()} for a snapshot outside a reactive
     * context, and {@code .get()} inside one.
     * <p>
     * <b>Reliability caveats.</b> The value is best-effort:
     * <ul>
     * <li>Firefox defers the {@code visibilitychange} event while the window is
     * blurred, so transitions from {@link PageVisibility#VISIBLE VISIBLE} to
     * {@link PageVisibility#HIDDEN HIDDEN} may take up to half a second longer
     * than on Chromium or Safari.</li>
     * <li>The {@link PageVisibility#VISIBLE_NOT_FOCUSED VISIBLE_NOT_FOCUSED}
     * distinction relies on {@code document.hasFocus()}, which is accurate in
     * all supported browsers but depends on the OS reporting focus changes
     * promptly — some window-manager configurations can delay it briefly.</li>
     * <li>Rapid focus/blur bursts are intentionally coalesced
     * ({@code debounce(100)}) so the signal settles once the sequence ends
     * instead of firing on each intermediate state.</li>
     * </ul>
     *
     * @return the read-only visibility signal
     * @since 25.2
     */
    public Signal<PageVisibility> pageVisibilitySignal() {
        return pageVisibilityReadOnly;
    }

    /**
     * Sets the page visibility from a raw client-side value (e.g. from the
     * bootstrap parameters or from a {@code vaadin-page-visibility-change} DOM
     * event). {@code null} and unknown values are ignored — the latter is
     * logged at debug level so a forward-compatible client value does not
     * silently disappear.
     *
     * @param value
     *            the raw value, or {@code null}
     */
    void setPageVisibility(String value) {
        if (value == null) {
            return;
        }
        try {
            pageVisibilitySignal.set(PageVisibility.valueOf(value));
        } catch (IllegalArgumentException e) {
            LOGGER.debug("Unknown page visibility value from client: {}",
                    value);
        }
    }

    /**
     * Opens the given url in a new tab.
     *
     * @param url
     *            the URL to open.
     * @throws IllegalArgumentException
     *             if {@code url} is {@code null}, or if the URL uses a scheme
     *             that is not considered safe; see {@link #openUnsafe(String)}
     *             and the {@value InitParameters#URL_SAFE_SCHEMES}
     *             configuration property
     * @since 2.0
     */
    public void open(String url) {
        open(url, "_blank");
    }

    /**
     * Opens the given URL in a window with the given name.
     * <p>
     * The supplied {@code windowName} is used as the target name in a
     * window.open call in the client. This means that special values such as
     * "_blank", "_self", "_top", "_parent" have special meaning. An empty or
     * <code>null</code> window name is also a special case.
     * <p>
     * "", null and "_self" as {@code windowName} all causes the URL to be
     * opened in the current window, replacing any old contents. For
     * downloadable content you should avoid "_self" as "_self" causes the
     * client to skip rendering of any other changes as it considers them
     * irrelevant (the page will be replaced by the response from the URL). This
     * can speed up the opening of a URL, but it might also put the client side
     * into an inconsistent state if the window content is not completely
     * replaced e.g., if the URL is downloaded instead of displayed in the
     * browser.
     * <p>
     * "_blank" as {@code windowName} causes the URL to always be opened in a
     * new window or tab (depends on the browser and browser settings).
     * <p>
     * "_top" and "_parent" as {@code windowName} works as specified by the HTML
     * standard.
     * <p>
     * Any other {@code windowName} will open the URL in a window with that
     * name, either by opening a new window/tab in the browser or by replacing
     * the contents of an existing window with that name.
     *
     * @param url
     *            the URL to open.
     * @param windowName
     *            the name of the window.
     * @throws IllegalArgumentException
     *             if {@code url} is {@code null}, or if the URL uses a scheme
     *             that is not considered safe; see
     *             {@link #openUnsafe(String, String)} and the
     *             {@value InitParameters#URL_SAFE_SCHEMES} configuration
     *             property
     * @since 2.2
     */
    public void open(String url, String windowName) {
        if (url == null) {
            throw new IllegalArgumentException("URL must not be null");
        }
        UrlUtil.validateUrl(ui, "URL", url, "openUnsafe(String, String)");
        openInternal(url, windowName);
    }

    /**
     * Opens the given url in a new tab without validating its scheme.
     * <p>
     * Unlike {@link #open(String)}, this method does not reject URLs based on
     * the {@value InitParameters#URL_SAFE_SCHEMES} configuration. Use it only
     * for URLs that are fully under your control and known to be safe. Passing
     * untrusted input here can expose the application to cross-site scripting
     * (XSS) attacks.
     *
     * @see #open(String)
     *
     * @param url
     *            the URL to open.
     * @since 25.1.12
     */
    public void openUnsafe(String url) {
        openInternal(url, "_blank");
    }

    /**
     * Opens the given URL in a window with the given name without validating
     * its scheme.
     * <p>
     * Unlike {@link #open(String, String)}, this method does not reject URLs
     * based on the {@value InitParameters#URL_SAFE_SCHEMES} configuration. Use
     * it only for URLs that are fully under your control and known to be safe.
     * Passing untrusted input here can expose the application to cross-site
     * scripting (XSS) attacks.
     *
     * @see #open(String, String)
     *
     * @param url
     *            the URL to open.
     * @param windowName
     *            the name of the window.
     * @since 25.1.12
     */
    public void openUnsafe(String url, String windowName) {
        openInternal(url, windowName);
    }

    private void openInternal(String url, String windowName) {
        // The vaadin-redirect-pending event might be useful to block other
        // client side
        // reload/redirection triggered by other components, for example Vite.
        executeJs(NavigationJs.class).open(url, windowName);
    }

    /**
     * Navigates this page to the given URI. The contents of this page in the
     * browser is replaced with whatever is returned for the given URI.
     *
     * @param uri
     *            the URI to show
     * @throws IllegalArgumentException
     *             if {@code uri} is {@code null}, or if the URI uses a scheme
     *             that is not considered safe; call
     *             {@code openUnsafe(uri, "_self")} to bypass scheme validation,
     *             and see the {@value InitParameters#URL_SAFE_SCHEMES}
     *             configuration property
     * @since 2.0
     */
    public void setLocation(String uri) {
        open(uri, "_self");
    }

    /**
     * Navigates this page to the given URI. The contents of this page in the
     * browser is replaced with whatever is returned for the given URI.
     *
     * @param uri
     *            the URI to show
     * @throws IllegalArgumentException
     *             if {@code uri} is {@code null}, or if the URI uses a scheme
     *             that is not considered safe; call
     *             {@code openUnsafe(uri.toString(), "_self")} to bypass scheme
     *             validation, and see the
     *             {@value InitParameters#URL_SAFE_SCHEMES} configuration
     *             property
     * @since 2.0
     */
    public void setLocation(URI uri) {
        setLocation(uri.toString());
    }

    private void addDependency(Dependency dependency) {
        assert dependency != null;
        ui.getInternals().getDependencyList().add(dependency);
    }

    /**
     * Callback for receiving extended client-side details.
     * 
     * @since 2.0
     */
    @FunctionalInterface
    public interface ExtendedClientDetailsReceiver extends Serializable {

        /**
         * Invoked when the client-side details are available.
         *
         * @param extendedClientDetails
         *            object containing extended client details
         */
        void receiveDetails(ExtendedClientDetails extendedClientDetails);
    }

    /**
     * Gets the extended client details, such as screen resolution and time zone
     * information.
     * <p>
     * Browser details are automatically collected and sent during UI
     * initialization, making them immediately available. In normal operation,
     * this method returns complete details right after the UI is created.
     * <p>
     * If details are not yet available, this method returns a placeholder
     * instance with default values (dimensions set to -1). If you need to fetch
     * the actual values in such cases, use
     * {@link ExtendedClientDetails#refresh(SerializableConsumer)} to explicitly
     * retrieve updated values from the browser.
     * <p>
     * To refresh the cached values with updated data from the browser at any
     * time, use {@link ExtendedClientDetails#refresh(SerializableConsumer)}.
     *
     * @return the extended client details (never {@code null})
     * @since 25.0
     */
    public ExtendedClientDetails getExtendedClientDetails() {
        return ui.getInternals().getExtendedClientDetails();
    }

    /**
     * Obtain extended client side details, such as time screen and time zone
     * information, via callback. If already obtained, the callback is called
     * directly. Otherwise, a client-side roundtrip will be carried out.
     *
     * @param receiver
     *            the callback to which the details are provided
     * @deprecated Use {@link #getExtendedClientDetails()} to get the cached
     *             details, or
     *             {@link ExtendedClientDetails#refresh(SerializableConsumer)}
     *             to refresh the cached values.
     * @since 2.0
     */
    @Deprecated
    public void retrieveExtendedClientDetails(
            ExtendedClientDetailsReceiver receiver) {
        ExtendedClientDetails details = getExtendedClientDetails();
        if (details.getScreenWidth() != -1) {
            // Already fetched and complete, call receiver immediately
            receiver.receiveDetails(details);
        } else {
            // Placeholder with default values, trigger refresh
            details.refresh(receiver::receiveDetails);
        }
    }

    /**
     * Retrieves the current url from the browser. The URL is fetched from the
     * browser in another request asynchronously and passed to the callback. The
     * URL is the full URL that the user sees in the browser (including hash #)
     * and works even when client side routing is used or there is a reverse
     * proxy between the client and the server.
     * <p>
     * In case you need more control over the execution you can use
     * {@link #executeJs(String, Object...)} by passing
     * {@code return window.location.href}.
     * <p>
     * <em>NOTE: </em> the URL is not escaped, use {@link URL#toURI()} to escape
     * it.
     *
     * @param callback
     *            to be notified when the url is resolved.
     * @since 7.0
     */
    public void fetchCurrentURL(SerializableConsumer<URL> callback) {
        Objects.requireNonNull(callback,
                "Url consumer callback should not be null.");
        executeJs(PageJs.class).getHref().then(String.class, urlString -> {
            try {
                callback.accept(new URL(urlString));
            } catch (MalformedURLException e) {
                throw new IllegalStateException(
                        "Error while encoding the URL from client", e);
            }
        });
    }

    /**
     * What this page asks of the browser, as a JavaScript definition for
     * {@link #executeJs(Class)}: the build collects it into the bundle, so none
     * of it needs an expression and all of it works under a content security
     * policy without <code>unsafe-eval</code>.
     * 
     * @since 25.4
     */
    @JsDefinition
    public interface PageJs extends JsInvokers {

        /**
         * The address the browser is at.
         *
         * @return the pending address
         */
        @JsExpression("return window.location.href")
        PendingJavaScriptResult getHref();

        /**
         * Lets the document follow the color scheme the user asked the browser
         * for.
         */
        @JsExpression("""
                document.documentElement.removeAttribute('theme');
                document.documentElement.style.colorScheme = '';
                """)
        void resetColorScheme();

        /**
         * Pins the document to a color scheme.
         *
         * @param theme
         *            the theme to set on the document
         * @param colorScheme
         *            the color scheme to set on the document
         */
        @JsExpression("""
                document.documentElement.setAttribute('theme', $0);
                document.documentElement.style.colorScheme = $1;
                """)
        void setColorScheme(String theme, String colorScheme);

        /**
         * Loads the page again.
         */
        @JsExpression("window.location.reload();")
        void reload();

        /**
         * Reads the direction the document is read in.
         *
         * @return the pending direction
         */
        @JsExpression("return document.dir")
        PendingJavaScriptResult readDirection();
    }

    /**
     * What this page runs to open a URL, as a JavaScript definition for
     * {@link #executeJs(Class)}. Kept apart from {@link PageJs} since it
     * reaches the execution context of the client and does not check the URL,
     * which {@link #open(String, String)} does before calling it.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     * 
     * @since 25.4
     */
    @JsDefinition
    public interface NavigationJs extends JsInvokers {

        /**
         * Opens a URL in the window with the given name, after telling the
         * client that a redirect is pending. Opening it in this window stops
         * the application first, so that the client does not try to talk to the
         * server while the page unloads.
         *
         * @param url
         *            the URL to open
         * @param windowName
         *            the name of the window to open it in, or
         *            <code>_self</code> for this window
         */
        @JsExpression("""
                window.dispatchEvent(new CustomEvent('vaadin-redirect-pending', {detail: {url: $0}}));
                if ($1 == '_self') $executionContext.stopApplication();
                window.open($0, $1);
                """)
        @JsWithExecutionContext
        void open(String url, String windowName);
    }

    /**
     * Retrieves {@code document.dir} of the current UI from the browser and
     * passes it to the {@code callback} parameter. If the {@code document.dir}
     * has not been set explicitly, then {@code Direction.LEFT_TO_RIGHT} will be
     * the fallback value.
     * <p>
     * Note that direction is fetched from the browser in an asynchronous
     * request and passed to the callback.
     * <p>
     * In case you need more control over the execution you can use
     * {@link #executeJs(String, Object...)} by passing
     * {@code return document.dir}.
     *
     * @param callback
     *            to be notified when the direction is resolved.
     * @since 24.0
     */
    public void fetchPageDirection(SerializableConsumer<Direction> callback) {
        executeJs(PageJs.class).readDirection().then(String.class, dir -> {
            Direction direction = getDirectionByClientName(dir);
            callback.accept(direction);
        });
    }

    private Direction getDirectionByClientName(String directionClientName) {
        return Arrays.stream(Direction.values())
                .filter(direction -> direction.getClientName()
                        .equals(directionClientName))
                .findFirst().orElse(Direction.LEFT_TO_RIGHT);
    }
}
