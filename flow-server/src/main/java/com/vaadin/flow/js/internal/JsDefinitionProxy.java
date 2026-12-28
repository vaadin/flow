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
package com.vaadin.flow.js.internal;

import java.io.Serializable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.type.TypeFactory;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.internal.TypedJavaScriptResultUtil;
import com.vaadin.flow.component.page.JavaScriptResult;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.dom.Node;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.function.SerializableFunction;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.ReflectTools;
import com.vaadin.flow.internal.ReflectionCache;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsConnectorModule;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.js.OptionalElement;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.VaadinService;

/**
 * Hands out implementations of JavaScript definitions, the interfaces annotated
 * with {@link JsDefinition} that extend {@link JsInvokers},
 * {@link JsModuleInvokers} or {@link JsSnippets}, which turn a call of a
 * declared method into a {@link JsCall} and give it to whoever runs it.
 * <p>
 * The interface is checked here rather than when a method is called, so one
 * that can not work says so when the implementation is handed out.
 * <p>
 * For internal use only. Call {@link Element#executeJs(Class)}, which runs the
 * call on the element the implementation was obtained from,
 * {@link Page#executeModuleJs(Class)} for an interface that calls a module, or
 * {@link JsSnippets#of(Class)} for an interface that declares snippets.
 * 
 * @since 25.4
 */
public final class JsDefinitionProxy {

    /**
     * What a JavaScript definition declares.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     */
    public enum Kind {
        /**
         * JavaScript that runs when a method is called, through
         * {@link Element#executeJs(Class)}.
         */
        CALLS,
        /**
         * JavaScript that runs with a module as <code>this</code> when a method
         * is called, through {@link Page#executeModuleJs(Class)}.
         */
        MODULE_CALLS,
        /**
         * {@link JsSnippet Snippets}, which a method answers with, through
         * {@link JsSnippets#of(Class)}.
         */
        SNIPPETS
    }

    /**
     * Where the calls of a JavaScript definition run, or that a test only
     * records them. The role decides which checks the interface must pass.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     */
    public enum Role {
        /**
         * Calls run on the element the implementation was obtained from, which
         * owns every call, as through {@link Element#executeJs(Class)}. No
         * method may be annotated with {@link OptionalElement}.
         */
        ELEMENT,
        /**
         * Calls run through the page, as through {@link Page#executeJs(Class)}
         * and {@link Page#executeModuleJs(Class)}, and are owned by an element
         * argument. A method may have at most one {@link Node} or
         * {@link Component} parameter without {@link OptionalElement}, unless
         * the method itself is annotated with {@link OptionalElement}. This way
         * the owner of a call is never a guess. A method of an interface that
         * extends {@link JsInvokers} must declare its JavaScript with
         * {@link JsExpression}, since there is no element to call a method of
         * the same name on.
         */
        PAGE,
        /**
         * Calls run through the page on the object that a function resolves in
         * the browser, as through {@link Page#executeJs(Class, JsFunction)}.
         * The checks of {@link #PAGE} apply, except that a method without
         * {@link JsExpression} is allowed, since it calls the method of the
         * same name on that object.
         */
        PAGE_WITH_CONTEXT,
        /**
         * Calls run on the connector that
         * {@link Element#initializeConnector(Class)} stores on the element,
         * which owns every call. The checks of {@link #ELEMENT} apply, and the
         * definition must be annotated with {@link JsConnectorModule}. No other
         * role, except {@link #TEST}, accepts a definition with that
         * annotation, so its calls never run on anything but its connector.
         */
        CONNECTOR,
        /**
         * Calls are not run in the browser but recorded by a test, for example
         * to name the method of a definition that a test asks about. The
         * interface passes no checks of where its calls run, since a test can
         * ask about a definition used either on an element or through the page.
         * Never use this role in production code.
         */
        TEST
    }

    /**
     * The JavaScript definitions that have been checked, with what is read from
     * them, so that an interface is checked and read once rather than every
     * time an implementation of it is handed out or called. A definition that
     * fails the check is not kept, so it fails again on the next attempt.
     * Cleared before a redefined class is hotswapped, so a changed interface is
     * checked again. Keyed by any class, since a JavaScript definition extends
     * one of the marker interfaces rather than a common supertype.
     */
    private static final ReflectionCache<Object, Definition> definitions = ReflectionCache
            .clearedBeforeHotswap(JsDefinitionProxy::describe);

    private static final String MORE_THAN_ONE_OWNER = "with more than one"
            + " Element, Node or Component parameter without @OptionalElement,"
            + " so the owner of a call through the page is ambiguous. A call"
            + " through the page is held while its owner is not attached or"
            + " hidden, so annotate all but the owner with @OptionalElement,"
            + " or annotate the method to give its calls no owner";

    private static final String RETURN_TYPES = "An interface that extends"
            + " JsInvokers or JsModuleInvokers declares JavaScript to run, with"
            + " methods returning void, JavaScriptResult or"
            + " PendingJavaScriptResult, and one that"
            + " extends JsSnippets declares snippets, with methods returning"
            + " JsFunction, JsSnippet, DomEventFilter, DomEventData or an"
            + " interface that extends JsSnippet";

    private JsDefinitionProxy() {
        // Only static members
    }

    /**
     * Creates an implementation of the given JavaScript definition, which hands
     * every call of it to the given function and answers with what the function
     * answers, for a method that declares a result.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @param role
     *            where the calls run, or that a test only records them, which
     *            decides the checks of the interface, not <code>null</code>
     * @param runner
     *            what runs a call of the interface, not <code>null</code>
     * @return an implementation of the interface, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the type is not an interface, is not annotated with
     *             {@link JsDefinition}, does not extend {@link JsInvokers}
     *             alone, has a method that returns something other than
     *             <code>void</code>, <code>JavaScriptResult</code> or
     *             <code>PendingJavaScriptResult</code>, or does not fit the
     *             given role
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link ContentSecurityPolicyMode#WARN WARN} or
     *             {@link ContentSecurityPolicyMode#STRICT STRICT}, if the
     *             bundle lacks a function of the definition
     */
    public static <T extends JsInvokers> T create(Class<T> definitionType,
            Role role,
            SerializableFunction<JsCall, PendingJavaScriptResult> runner) {
        return createInvokers(definitionType, Kind.CALLS, JsInvokers.class,
                role, runner);
    }

    /**
     * Creates an implementation of the given JavaScript definition that calls a
     * module, which hands every call of it to the given function and answers
     * with what the function answers, for a method that declares a result. Such
     * an interface is only used through the page, so it is checked for
     * {@link Role#PAGE}.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @param runner
     *            what runs a call of the interface, not <code>null</code>
     * @return an implementation of the interface, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the type is not an interface, is not annotated with
     *             {@link JsDefinition}, also extends another marker interface,
     *             has a method that returns something other than
     *             <code>void</code>, <code>JavaScriptResult</code> or
     *             <code>PendingJavaScriptResult</code>, does not import exactly
     *             one module as <code>this</code>, or does not fit
     *             {@link Role#PAGE}
     * @throws IllegalStateException
     *             in production mode with the Content Security Policy mode
     *             {@link ContentSecurityPolicyMode#WARN WARN} or
     *             {@link ContentSecurityPolicyMode#STRICT STRICT}, if the
     *             bundle lacks a function of the definition
     */
    public static <T extends JsModuleInvokers> T createModuleInvokers(
            Class<T> definitionType,
            SerializableFunction<JsCall, PendingJavaScriptResult> runner) {
        return createInvokers(definitionType, Kind.MODULE_CALLS,
                JsModuleInvokers.class, Role.PAGE, runner);
    }

    @SuppressWarnings("unchecked")
    private static <T> T createInvokers(Class<T> definitionType, Kind kind,
            Class<?> marker, Role role,
            SerializableFunction<JsCall, PendingJavaScriptResult> runner) {
        Objects.requireNonNull(definitionType,
                "Definition type cannot be null");
        Objects.requireNonNull(role, "Role cannot be null");
        Objects.requireNonNull(runner, "Runner cannot be null");
        // Checked again here for a caller that passes a raw class
        if (definitions.get(definitionType).kind() != kind) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " does not extend " + marker.getSimpleName());
        }
        if (role != Role.CONNECTOR && role != Role.TEST
                && JsConnectors.findConnectorModule(definitionType) != null) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " is annotated with @JsConnectorModule, so its calls"
                    + " run on the connector it declares. Use it through"
                    + " Element.initializeConnector(Class), or remove the"
                    + " annotation");
        }
        switch (role) {
        case ELEMENT -> checkElementCalls(definitionType);
        case PAGE -> checkPageCalls(definitionType, kind, true);
        case PAGE_WITH_CONTEXT -> checkPageCalls(definitionType, kind, false);
        case CONNECTOR -> {
            JsConnectors.requireConnectorModule(definitionType);
            checkElementCalls(definitionType);
        }
        case TEST -> {
            // A test may ask about a definition used in either role
        }
        }
        checkBundled(definitionType);
        return (T) Proxy.newProxyInstance(definitionType.getClassLoader(),
                new Class<?>[] { definitionType },
                new JsDefinitionHandler(runner, definitionType));
    }

    /**
     * Creates an implementation of the given JavaScript definition whose
     * methods declare {@link JsSnippet snippets}, which answers every call of
     * it with the snippet that the call declares rather than running anything.
     *
     * @param <T>
     *            the JavaScript definition type
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @return an implementation of the interface, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the type is not an interface, is not annotated with
     *             {@link JsDefinition}, does not extend {@link JsSnippets}
     *             alone, or has a method that does not declare a snippet
     */
    @SuppressWarnings("unchecked")
    public static <T extends JsSnippets> T createSnippets(
            Class<T> definitionType) {
        Objects.requireNonNull(definitionType,
                "Definition type cannot be null");
        // Checked again here for a caller that passes a raw class
        if (definitions.get(definitionType).kind() != Kind.SNIPPETS) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " does not extend " + JsSnippets.class.getSimpleName());
        }
        // Under a policy, a snippet is checked where it is used, as it is
        // often created in a static initializer, where an exception would
        // break the whole class and no configuration may be current
        if (!requiresBundle(getCurrentConfiguration())) {
            BundleUtils.verifyJsFunctionsBundled(definitionType,
                    () -> collectFunctionIds(definitionType),
                    canRunWithoutBundle(definitionType));
        }
        return (T) Proxy.newProxyInstance(definitionType.getClassLoader(),
                new Class<?>[] { definitionType },
                new JsSnippetHandler(definitionType));
    }

    /**
     * Checks that the given type is a JavaScript definition that can work, and
     * tells what it declares. The same rules apply to the build, which
     * generates the JavaScript of a definition only when it passes, and to the
     * implementations handed out at runtime.
     * <p>
     * Not cached, so that the build, which checks every definition once, holds
     * no reference to the classes of the project it builds.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param definitionType
     *            the type to check, not <code>null</code>
     * @return what the definition declares, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the type is not an interface, is not annotated with
     *             {@link JsDefinition}, does not extend exactly one of
     *             {@link JsInvokers}, {@link JsModuleInvokers} and
     *             {@link JsSnippets}, is annotated with
     *             {@link JsFunctionParameterNames}, has a method that does not
     *             fit what the definition declares, or has a method declared by
     *             an interface whose {@link JsDefinitionImport imports} can not
     *             be generated or, for a definition that extends
     *             {@link JsModuleInvokers}, do not name exactly one module as
     *             <code>this</code>, or extends {@link JsModuleInvokers} and is
     *             annotated with {@link JsStringFallback}, or is annotated with
     *             {@link JsStringFallback} and has a method that sets
     *             {@link JsExpression#requiresBundle()}, or is annotated with a
     *             {@link JsConnectorModule} that does not extend
     *             {@link JsInvokers} or that names no module or property
     */
    public static Kind checkDefinition(Class<?> definitionType) {
        if (!definitionType.isInterface()) {
            throw new IllegalArgumentException(
                    definitionType.getName() + " is not an interface");
        }
        List<String> markers = Stream
                .of(JsInvokers.class, JsModuleInvokers.class, JsSnippets.class)
                .filter(marker -> marker.isAssignableFrom(definitionType))
                .map(Class::getSimpleName).toList();
        if (markers.size() != 1) {
            throw new IllegalArgumentException(definitionType.getName()
                    + (markers.isEmpty()
                            ? (" extends none of JsInvokers, JsModuleInvokers"
                                    + " and JsSnippets")
                            : (" extends more than one marker interface: "
                                    + String.join(", ", markers)))
                    + ". Extend JsInvokers for JavaScript that runs on an"
                    + " element when a method is called, JsModuleInvokers"
                    + " for calls of what a module exports, or JsSnippets for"
                    + " methods that return snippets");
        }
        boolean snippets = JsSnippets.class.isAssignableFrom(definitionType);
        boolean module = JsModuleInvokers.class
                .isAssignableFrom(definitionType);
        if (!definitionType.isAnnotationPresent(JsDefinition.class)) {
            // Without it the build does not find the interface, so its
            // JavaScript would be missing from the bundle
            throw new IllegalArgumentException(definitionType.getName()
                    + " is not annotated with @JsDefinition, which the build"
                    + " finds the JavaScript definitions by. Annotate the"
                    + " interface with @JsDefinition");
        }
        if (definitionType
                .isAnnotationPresent(JsFunctionParameterNames.class)) {
            // Only the methods and the snippet types they return are read
            throw new IllegalArgumentException(definitionType.getName()
                    + " is annotated with @JsFunctionParameterNames, which applies to a"
                    + " method that returns a JsSnippet or to a snippet type,"
                    + " not to a JavaScript definition. Annotate each method"
                    + " instead");
        }
        if (module
                && definitionType.isAnnotationPresent(JsStringFallback.class)) {
            // Checked before the imports, whose errors would otherwise point
            // at the import that binds this rather than at the annotation
            throw new IllegalArgumentException(definitionType.getName()
                    + " extends JsModuleInvokers and is annotated with"
                    + " @JsStringFallback, which can not be combined: a string"
                    + " call has no module as this, which the methods of a"
                    + " JsModuleInvokers interface run with. Remove"
                    + " @JsStringFallback, or declare the methods that stand"
                    + " in for strings in an interface that extends"
                    + " JsInvokers");
        }
        checkMethods(definitionType, snippets, module);
        Kind kind;
        if (snippets) {
            kind = Kind.SNIPPETS;
        } else if (module) {
            kind = Kind.MODULE_CALLS;
        } else {
            kind = Kind.CALLS;
        }
        JsConnectors.checkConnectorModule(definitionType, kind);
        return kind;
    }

    /**
     * Checks whether the given call is sent to the browser as the JavaScript it
     * declares, the way {@code Element.executeJs(String, Object...)} sends a
     * string or {@code JsFunction.of(String, Object...)} sends a function,
     * rather than as the identifier of the function that the bundle registers
     * for it.
     * <p>
     * That is the case when the bundle that the browser runs, the production
     * bundle or the development bundle, does not register the function, the
     * {@link ContentSecurityPolicyMode} is {@link ContentSecurityPolicyMode#OFF
     * OFF}, so the browser may compile the string, and the definition can run
     * without the bundle: it extends {@link JsInvokers} or {@link JsSnippets},
     * and no method that declares JavaScript gets imports, which only the build
     * resolves, or an execution context, which only a generated function gets,
     * or sets {@link JsExpression#requiresBundle()}, and the definition is not
     * annotated with {@link JsConnectorModule}, whose connector only the bundle
     * creates. Otherwise the call is sent as usual, and a missing function
     * fails in the browser.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param call
     *            the call or snippet to send, not <code>null</code>
     * @param configuration
     *            the configuration of the application, not <code>null</code>
     * @return <code>true</code> if the call is sent as its JavaScript,
     *         <code>false</code> if it is sent as the identifier of its
     *         function
     * @since 25.5
     */
    public static boolean isSentAsExpression(JsCall call,
            DeploymentConfiguration configuration) {
        return canRunWithoutBundle(call.definitionType())
                && isSentWithoutBundle(call.getFunctionId(), configuration);
    }

    /**
     * Checks whether the given call is sent as the JavaScript it declares, see
     * {@link #isSentAsExpression(JsCall, DeploymentConfiguration)}, with the
     * configuration of the current service. Without a current service, such as
     * when a value is encoded outside of a request, the call is sent as the
     * identifier of its function.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param call
     *            the call or snippet to send, not <code>null</code>
     * @return <code>true</code> if the call is sent as its JavaScript,
     *         <code>false</code> if it is sent as the identifier of its
     *         function
     * @since 25.5
     */
    public static boolean isSentAsExpression(JsCall call) {
        return canRunWithoutBundle(call.definitionType())
                && isSentWithoutBundle(call.getFunctionId());
    }

    private static boolean isSentWithoutBundle(String functionId,
            DeploymentConfiguration configuration) {
        return configuration
                .getContentSecurityPolicyMode() == ContentSecurityPolicyMode.OFF
                && BundleUtils.lacksJsFunction(functionId, configuration);
    }

    /**
     * Checks whether JavaScript that can run without the bundle, such as an
     * {@code @EventData} value, and whose function has the given identifier, is
     * sent to the browser as a string. That is the case when the
     * {@link ContentSecurityPolicyMode} of the current service is
     * {@link ContentSecurityPolicyMode#OFF OFF}, so the browser may compile the
     * string, and the bundle that the browser runs, the production bundle or
     * the development bundle, does not register the function. With the
     * development server, the browser gets every function from it. Without a
     * current service the identifier is sent.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param functionId
     *            the identifier of the function, not <code>null</code>
     * @return <code>true</code> if the JavaScript is sent as a string
     * @since 25.5
     */
    public static boolean isSentWithoutBundle(String functionId) {
        DeploymentConfiguration configuration = getCurrentConfiguration();
        return configuration != null
                && isSentWithoutBundle(functionId, configuration);
    }

    /**
     * Checks whether the JavaScript of every method of the given definition can
     * be sent to the browser as a string when the bundle lacks it. That is the
     * case for a definition that extends {@link JsInvokers} or
     * {@link JsSnippets}, unless a method that declares JavaScript gets
     * imports, which only the build resolves, or an execution context, which
     * only a generated function gets, or sets
     * {@link JsExpression#requiresBundle()}. A definition that extends
     * {@link JsModuleInvokers} runs with a module that only the build imports,
     * and the connector of a definition annotated with
     * {@link JsConnectorModule} is only created by the bundle.
     * <p>
     * This does not look at the JavaScript itself. The build also requires the
     * bundle for JavaScript with a dynamic import of a path that only the build
     * resolves, which it finds anyway.
     *
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @return <code>true</code> if the definition can run without the bundle
     * @throws IllegalArgumentException
     *             if the type is not a valid JavaScript definition
     */
    private static boolean canRunWithoutBundle(Class<?> definitionType) {
        return definitions.get(definitionType).runsWithoutBundle();
    }

    /**
     * Renders the function that the bundle registers for a method that declares
     * a snippet: a function of the arguments of the call, referenced as
     * <code>$0</code>, <code>$1</code>, &hellip;, that returns the function the
     * invoker calls with the parameters of the snippet. The last parameter of a
     * variadic method collects the arguments that follow the fixed ones into an
     * array, as it does in Java.
     * <p>
     * The build writes this function into the bundle, and the server sends the
     * same function as a string when the bundle lacks it, so that both run the
     * same JavaScript.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param parameterCount
     *            the number of parameters of the method
     * @param variadic
     *            whether the method is variadic
     * @param parameterNames
     *            the names of the parameters the snippet is called with, not
     *            <code>null</code>
     * @param expression
     *            the JavaScript of the snippet, not <code>null</code>
     * @return the lines of the function, without a trailing semicolon
     * @since 25.5
     */
    public static List<String> renderSnippetFunction(int parameterCount,
            boolean variadic, List<String> parameterNames, String expression) {
        return List.of(
                "function (" + renderParameters(parameterCount, variadic)
                        + ") {",
                "  return function (" + String.join(", ", parameterNames)
                        + ") {",
                expression, "  };", "}");
    }

    /**
     * Renders the parameters of the function that the bundle registers for a
     * method: the arguments of the call, referenced as <code>$0</code>,
     * <code>$1</code>, &hellip; by the declared expression. The last parameter
     * of a variadic method collects the arguments that follow the fixed ones
     * into an array, as it does in Java.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param parameterCount
     *            the number of parameters of the method
     * @param variadic
     *            whether the method is variadic
     * @return the parameters, separated by commas, not <code>null</code>
     * @since 25.5
     */
    public static String renderParameters(int parameterCount,
            boolean variadic) {
        return IntStream.range(0, parameterCount)
                .mapToObj(index -> (variadic && index == parameterCount - 1
                        ? "...$"
                        : "$") + index)
                .collect(Collectors.joining(", "));
    }

    /**
     * Renders the function that the bundle registers for the given snippet, as
     * {@link #renderSnippetFunction(int, boolean, List, String)} does, as one
     * string to send to the browser instead of the identifier of the function.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param snippet
     *            a call of a method that declares a snippet, not
     *            <code>null</code>
     * @return the source of the function, not <code>null</code>
     * @since 25.5
     */
    public static String renderSnippetSource(JsCall snippet) {
        return String.join("\n", renderSnippetFunction(
                snippet.arguments().size(), snippet.isVariadic(),
                snippet.getFunctionParameterNames(), snippet.getExpression()));
    }

    /**
     * Checks that the production bundle carries the functions of the given
     * definition, see
     * {@link BundleUtils#verifyJsFunctionsBundled(Class, java.util.function.Supplier, boolean)}.
     * A Content Security Policy mode other than
     * {@link ContentSecurityPolicyMode#OFF OFF} requires them, so a missing
     * function fails here rather than in the browser.
     */
    private static void checkBundled(Class<?> definitionType) {
        BundleUtils.verifyJsFunctionsBundled(definitionType,
                () -> collectFunctionIds(definitionType),
                canRunWithoutBundle(definitionType));
    }

    private static boolean requiresBundle(
            @Nullable DeploymentConfiguration configuration) {
        if (configuration == null) {
            return false;
        }
        ContentSecurityPolicyMode mode = configuration
                .getContentSecurityPolicyMode();
        return mode == ContentSecurityPolicyMode.WARN
                || mode == ContentSecurityPolicyMode.STRICT;
    }

    /**
     * Checks that the production bundle carries the functions of the snippets
     * in the given value, which is about to be sent to the browser. A
     * {@link JsFunction} or {@link JsSnippet} that a {@link JsSnippets}
     * interface created is checked, and so are the arguments of its call, the
     * captures of a function, and what a collection, a map or an array holds.
     * Bean properties are not looked into.
     * <p>
     * Only checks in production mode with the Content Security Policy mode
     * {@link ContentSecurityPolicyMode#WARN WARN} or
     * {@link ContentSecurityPolicyMode#STRICT STRICT}. A snippet is checked
     * here rather than when it is created, since it is often created in a
     * static initializer.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param value
     *            the value to check, or <code>null</code>
     * @throws IllegalStateException
     *             if the bundle lacks the function of a snippet in the value
     * @since 25.5
     */
    public static void requireSnippetsBundled(@Nullable Object value) {
        if (value != null && requiresBundle(getCurrentConfiguration())) {
            requireBundled(value);
        }
    }

    private static void requireBundled(@Nullable Object value) {
        if (value instanceof JsFunction function) {
            JsCall call = function.getDeclaredCall();
            if (call != null) {
                requireBundled(call);
            }
            function.getCaptures().forEach(JsDefinitionProxy::requireBundled);
        } else if (value instanceof JsSnippet snippet) {
            JsCall call = findDeclaredCall(snippet);
            if (call != null) {
                requireBundled(call);
            }
        } else if (value instanceof JsCall call) {
            BundleUtils.requireJsFunctionBundled(call.definitionType(),
                    call.getFunctionId());
            call.flattenArguments().forEach(JsDefinitionProxy::requireBundled);
        } else if (value instanceof Iterable<?> iterable) {
            iterable.forEach(JsDefinitionProxy::requireBundled);
        } else if (value instanceof Map<?, ?> map) {
            map.values().forEach(JsDefinitionProxy::requireBundled);
        } else if (value instanceof Object[] array) {
            Stream.of(array).forEach(JsDefinitionProxy::requireBundled);
        }
    }

    private static @Nullable DeploymentConfiguration getCurrentConfiguration() {
        // A service mocked for a test may have no configuration
        VaadinService service = VaadinService.getCurrent();
        return service == null ? null : service.getDeploymentConfiguration();
    }

    /**
     * Tells whether the JavaScript of every method of the given definition can
     * be sent as a string, see
     * {@link #isSentAsExpression(JsCall, DeploymentConfiguration)}.
     * <p>
     * Not cached, so that the build, which checks every definition once, holds
     * no reference to the classes of the project it builds.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @param kind
     *            what the definition declares, as
     *            {@link #checkDefinition(Class)} tells it, not
     *            <code>null</code>
     * @return <code>true</code> if the definition can run without the bundle
     * @since 25.5
     */
    public static boolean collectRunsWithoutBundle(Class<?> definitionType,
            Kind kind) {
        if (kind == Kind.MODULE_CALLS
                || JsConnectors.findConnectorModule(definitionType) != null) {
            return false;
        }
        for (Method method : ReflectTools
                .getCurrentPublicMethods(definitionType)) {
            if (JsCall.declaredExpression(method) == null) {
                continue;
            }
            JsExpression expression = method.getAnnotation(JsExpression.class);
            if ((expression != null && expression.requiresBundle())
                    || method.isAnnotationPresent(JsWithExecutionContext.class)
                    || !JsDefinitionImports.collect(method.getDeclaringClass())
                            .isEmpty()) {
                return false;
            }
        }
        return true;
    }

    // The identifiers a call through the definition sends, which for a method
    // that stands in for a string call differ from those of its JavaScript
    // and the initializer of its connector
    private static List<String> collectFunctionIds(Class<?> definitionType) {
        Stream<String> methods = Stream.of(definitionType.getMethods())
                .filter(method -> JsCall.declaredExpression(method) != null)
                .map(method -> JsStringFallbacks.functionId(definitionType,
                        method));
        JsConnectorModule connectorModule = JsConnectors
                .findConnectorModule(definitionType);
        return (connectorModule == null ? methods
                : Stream.concat(methods,
                        Stream.of(JsConnectors
                                .getInitializerFunctionId(connectorModule))))
                .toList();
    }

    /**
     * Checks whether the given type is a JavaScript definition, an interface
     * annotated with {@link JsDefinition}, which the build collects the
     * JavaScript of. Whether the definition can work is up to
     * {@link #checkDefinition(Class)}.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param type
     *            the type to check, not <code>null</code>
     * @return <code>true</code> if the type is a JavaScript definition,
     *         <code>false</code> otherwise
     */
    public static boolean isDefinition(Class<?> type) {
        return type.isInterface()
                && type.isAnnotationPresent(JsDefinition.class);
    }

    /**
     * Checks the methods of a JavaScript definition: every one of them declares
     * the JavaScript it runs, and returns either nothing or the result of
     * running it, typed or pending, or, for a definition of snippets, every one
     * of them returns the snippet it declares. An interface that declares
     * JavaScript declares nothing else, so a method that is implemented in Java
     * - a default or a static one - is refused rather than left aside.
     */
    private static void checkMethods(Class<?> definitionType, boolean snippets,
            boolean module) {
        List<String> undeclared = new ArrayList<>();
        List<String> unanswerable = new ArrayList<>();
        List<String> untyped = new ArrayList<>();
        List<String> inJava = new ArrayList<>();
        // The definition itself, even when it declares no methods, so that
        // an import it can not have is not ignored
        Set<Class<?>> importingTypes = new LinkedHashSet<>();
        importingTypes.add(definitionType);
        Set<Class<?>> declaringTypes = new HashSet<>();
        List<String> unmatchable = new ArrayList<>();
        boolean fallback = definitionType
                .isAnnotationPresent(JsStringFallback.class);
        // Not the shared mapper's factory, whose cache would keep the classes
        // of the project that the build checks reachable after the build
        TypeFactory types = TypeFactory.createDefaultInstance();
        for (Method method : ReflectTools
                .getCurrentPublicMethods(definitionType)) {
            // Any method that is not refused below is generated with the
            // imports of the interface that declares it
            importingTypes.add(method.getDeclaringClass());
            declaringTypes.add(method.getDeclaringClass());
            checkOptionalElements(definitionType, method, snippets);
            if (method.isDefault()
                    || Modifier.isStatic(method.getModifiers())) {
                inJava.add(method.getName());
            } else if (JsCall.declaredExpression(method) == null) {
                // What it returns is beside the point until it declares
                // something to return it from, and the first list that has
                // anything in it is the one that is reported, so this changes
                // what the lists hold rather than what is said
                undeclared.add(method.getName());
            } else if (fallback
                    && !method.isAnnotationPresent(JsExpression.class)) {
                // A string is matched by the text of the expression, which a
                // method of the same name on the element never is
                unmatchable.add(method.getName());
            } else if (fallback && method.getAnnotation(JsExpression.class)
                    .requiresBundle()) {
                // The string the method stands in for runs as it is written,
                // and the call of a fallback is only matched to it when it can
                // run as a string
                throw new IllegalArgumentException(definitionType.getName()
                        + " is annotated with @JsStringFallback, which does"
                        + " not apply to a method that requires the bundle,"
                        + " but has " + method.getName()
                        + (method.getDeclaringClass() == definitionType ? ""
                                : (", declared by "
                                        + method.getDeclaringClass().getName()
                                        + ","))
                        + " with @JsExpression(requiresBundle = true). Remove"
                        + " requiresBundle, or call the method through an"
                        + " interface without @JsStringFallback");
            } else if (!snippets
                    && method.getReturnType() == JavaScriptResult.class
                    && typedResultType(method, definitionType, types) == null) {
                untyped.add(method.getName());
            } else if (snippets ? !returnsSnippet(method)
                    : !returnsInvocationResult(method)) {
                unanswerable.add(method.getName());
            } else if (snippets) {
                checkSnippetType(definitionType, method);
                if (method.isAnnotationPresent(JsWithExecutionContext.class)) {
                    throw new IllegalArgumentException(definitionType.getName()
                            + " has " + method.getName()
                            + " annotated with @JsWithExecutionContext, which"
                            + " only applies to a method that runs JavaScript"
                            + " when it is called");
                }
                // Throws for names the build can not generate a function with
                JsCall.getFunctionParameterNames(method);
            } else if (method
                    .isAnnotationPresent(JsFunctionParameterNames.class)) {
                throw new IllegalArgumentException(definitionType.getName()
                        + " has " + method.getName()
                        + " annotated with @JsFunctionParameterNames, which only applies to"
                        + " a method that returns a JsSnippet");
            }
        }
        if (!undeclared.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " declares no JavaScript to run for "
                    + String.join(", ", undeclared)
                    + ". Annotate every method with @JsExpression"
                    + (snippets ? ""
                            : (", or declare it in an interface that extends"
                                    + " JsInvokers or JsModuleInvokers to call"
                                    + " the method of the same name on the"
                                    + " element or the module")));
        }
        if (!unmatchable.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " is annotated with @JsStringFallback, which matches a"
                    + " string by the JavaScript a method declares in"
                    + " @JsExpression, but has "
                    + String.join(", ", unmatchable)
                    + " without it. Annotate every method with @JsExpression");
        }
        if (!unanswerable.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + String.join(", ", unanswerable)
                    + " returning a type that a call can not return. "
                    + RETURN_TYPES);
        }
        if (!untyped.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + String.join(", ", untyped)
                    + " returning JavaScriptResult without a type to convert"
                    + " the result to. Declare a concrete type argument, such"
                    + " as JavaScriptResult<Integer>, or return"
                    + " PendingJavaScriptResult for the JSON value");
        }
        if (!inJava.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + String.join(", ", inJava)
                    + " implemented in Java, which is not what an interface"
                    + " that declares JavaScript is for. Annotate every method"
                    + " with @JsExpression, and compose the calls in the class"
                    + " that makes them");
        }
        for (Class<?> importingType : importingTypes) {
            checkImports(definitionType, importingType, snippets, module,
                    declaringTypes.contains(importingType));
        }
    }

    /**
     * Checks that {@link OptionalElement} is only where it changes what a call
     * waits for: on a method that runs JavaScript when it is called, or on a
     * parameter of one that can own the call. On anything else it would look
     * like it protects something while it does nothing.
     */
    private static void checkOptionalElements(Class<?> definitionType,
            Method method, boolean snippets) {
        Parameter[] parameters = method.getParameters();
        boolean annotated = method.isAnnotationPresent(OptionalElement.class)
                || Stream.of(parameters).anyMatch(parameter -> parameter
                        .isAnnotationPresent(OptionalElement.class));
        if (snippets && annotated) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + method.getName()
                    + " annotated with @OptionalElement, which only applies to"
                    + " a method that runs JavaScript when it is called");
        }
        List<String> misplaced = new ArrayList<>();
        for (int index = 0; index < parameters.length; index++) {
            if (parameters[index].isAnnotationPresent(OptionalElement.class)
                    && !canOwnCall(parameters[index].getType())) {
                misplaced.add("parameter " + index);
            }
        }
        if (!misplaced.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + method.getName() + " with its "
                    + String.join(", ", misplaced)
                    + " annotated with @OptionalElement, which only applies to"
                    + " a parameter of type Element, ShadowRoot or another"
                    + " Node, or Component");
        }
    }

    private static boolean canOwnCall(Class<?> parameterType) {
        return Node.class.isAssignableFrom(parameterType)
                || Component.class.isAssignableFrom(parameterType);
    }

    /**
     * Checks the given JavaScript definition and reads what its implementations
     * need from it.
     *
     * @throws IllegalArgumentException
     *             if the definition can not work, see
     *             {@link #checkDefinition(Class)}
     */
    private static Definition describe(Class<?> definitionType) {
        Kind kind = checkDefinition(definitionType);
        if (kind == Kind.SNIPPETS) {
            return new Definition(kind, Map.of(),
                    new CallOwners(Map.of(), List.of(), List.of()), List.of(),
                    collectRunsWithoutBundle(definitionType, kind));
        }
        return new Definition(kind, collectResultTypes(definitionType),
                collectCallOwners(definitionType),
                collectShorthandMethods(definitionType),
                collectRunsWithoutBundle(definitionType, kind));
    }

    private static List<String> collectShorthandMethods(
            Class<?> definitionType) {
        // Not getMethods(), whose inherited methods keep the annotations they
        // had before the interface declaring them was hotswapped
        return ReflectTools.getCurrentPublicMethods(definitionType).stream()
                .filter(method -> !method
                        .isAnnotationPresent(JsExpression.class)
                        && JsCall.declaredExpression(method) != null)
                .map(Method::getName).distinct().sorted().toList();
    }

    private static CallOwners collectCallOwners(Class<?> definitionType) {
        Map<String, CallOwnership> byMethod = new HashMap<>();
        Set<String> optional = new TreeSet<>();
        Set<String> ambiguous = new TreeSet<>();
        // Not getMethods(), whose inherited methods keep the annotations they
        // had before the interface declaring them was hotswapped
        for (Method method : ReflectTools
                .getCurrentPublicMethods(definitionType)) {
            boolean optionalMethod = method
                    .isAnnotationPresent(OptionalElement.class);
            List<Integer> owners = collectOwnerParameters(method);
            byMethod.put(
                    ownershipKey(method.getName(), method.getParameterCount()),
                    new CallOwnership(optionalMethod, owners));
            if (optionalMethod) {
                optional.add(method.getName());
            } else if (owners.size() > 1) {
                ambiguous.add(method.getName());
            }
        }
        return new CallOwners(Map.copyOf(byMethod), List.copyOf(optional),
                List.copyOf(ambiguous));
    }

    /**
     * Collects the indexes of the parameters of the given method that can own a
     * call through the page, which are the node and component parameters that
     * are not annotated with {@link OptionalElement}.
     */
    private static List<Integer> collectOwnerParameters(Method method) {
        Parameter[] parameters = method.getParameters();
        List<Integer> owners = new ArrayList<>();
        for (int index = 0; index < parameters.length; index++) {
            if (canOwnCall(parameters[index].getType()) && !parameters[index]
                    .isAnnotationPresent(OptionalElement.class)) {
                owners.add(index);
            }
        }
        return List.copyOf(owners);
    }

    private static String ownershipKey(String methodName, int parameterCount) {
        return methodName + "/" + parameterCount;
    }

    private static CallOwnership findCallOwnership(JsCall call) {
        return Objects.requireNonNull(
                definitions.get(call.definitionType()).callOwners().byMethod()
                        .get(ownershipKey(call.methodName(),
                                call.arguments().size())),
                () -> "No method " + call.methodName() + " in "
                        + call.definitionType().getName());
    }

    /**
     * Checks that no method of the given JavaScript definition has more than
     * one parameter that can own a call made through the page, so that which
     * element a call waits for is never a guess. A call on an element is always
     * owned by that element, so an interface used through an element is not
     * checked for this. Also checks, when asked to, that a method of an
     * interface that does not call a module declares its JavaScript with
     * {@link JsExpression}, which it must unless a function resolves an object
     * for the call to run on.
     */
    private static void checkPageCalls(Class<?> definitionType, Kind kind,
            boolean requireExpressions) {
        if (requireExpressions && kind == Kind.CALLS) {
            List<String> shorthand = definitions.get(definitionType)
                    .shorthandMethods();
            if (!shorthand.isEmpty()) {
                throw new IllegalArgumentException(definitionType.getName()
                        + " has " + String.join(", ", shorthand)
                        + " without @JsExpression, which calls the method of"
                        + " the same name on the element the call runs on. A"
                        + " call through the page runs on no element, so"
                        + " annotate them with @JsExpression, call them"
                        + " through Element.executeJs(Class), or give the"
                        + " page a function that resolves what to call them on"
                        + " with Page.executeJs(Class, JsFunction)");
            }
        }
        List<String> ambiguous = definitions.get(definitionType).callOwners()
                .ambiguousMethods();
        if (!ambiguous.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + String.join(", ", ambiguous) + " "
                    + MORE_THAN_ONE_OWNER);
        }
    }

    /**
     * Finds the node that owns the given call made through the page: the node
     * of the first {@link Element}, other {@link Node} or {@link Component}
     * argument whose parameter is not annotated with {@link OptionalElement},
     * unless the method is.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param call
     *            a call of a JavaScript definition, not <code>null</code>
     * @return the owner node, or <code>null</code> if the call has no owner
     *         argument or that argument is <code>null</code>
     */
    public static @Nullable StateNode findCallOwner(JsCall call) {
        CallOwnership ownership = findCallOwnership(call);
        if (ownership.optional() || ownership.owners().isEmpty()) {
            return null;
        }
        Object owner = call.arguments().get(ownership.owners().get(0));
        if (owner instanceof Component component) {
            return component.getElement().getNode();
        }
        return owner instanceof Node<?> node ? node.getNode() : null;
    }

    /**
     * Checks that no method of the given JavaScript definition is annotated
     * with {@link OptionalElement}, which has no meaning for a call made on an
     * element: the element always owns the call.
     */
    private static void checkElementCalls(Class<?> definitionType) {
        List<String> optional = definitions.get(definitionType).callOwners()
                .optionalMethods();
        if (!optional.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + String.join(", ", optional)
                    + " annotated with @OptionalElement, which only applies"
                    + " to a call through the page. A call made on an element"
                    + " is always owned by that element. Declare the method in"
                    + " an interface used through the page");
        }
    }

    /**
     * Which parameters of a method of a JavaScript definition can own a call
     * through the page.
     *
     * @param optional
     *            whether the method is annotated with {@link OptionalElement}
     * @param owners
     *            the indexes of the {@link Node} and {@link Component}
     *            parameters that are not annotated with {@link OptionalElement}
     */
    private record CallOwnership(boolean optional,
            List<Integer> owners) implements Serializable {
    }

    /**
     * What is read from a checked JavaScript definition. The parts about calls
     * are empty for a definition that declares snippets.
     *
     * @param kind
     *            what the definition declares
     * @param resultTypes
     *            the type that each method returning {@link JavaScriptResult}
     *            converts its value to
     * @param callOwners
     *            which parameters own the calls of the definition
     * @param shorthandMethods
     *            the names of the methods that declare JavaScript without
     *            {@link JsExpression}, which call the method of the same name
     *            on the element the call runs on, sorted
     * @param runsWithoutBundle
     *            whether the calls of the definition can be sent as the
     *            JavaScript they declare when the bundle lacks their functions
     */
    private record Definition(Kind kind, Map<Method, JavaType> resultTypes,
            CallOwners callOwners, List<String> shorthandMethods,
            boolean runsWithoutBundle) implements Serializable {
    }

    /**
     * Which parameters own the calls of a JavaScript definition.
     *
     * @param byMethod
     *            the ownership of each method, keyed by the name and the
     *            parameter count of the method, which is how a {@link JsCall}
     *            identifies it
     * @param optionalMethods
     *            the names of the methods annotated with
     *            {@link OptionalElement}, sorted
     * @param ambiguousMethods
     *            the names of the other methods with more than one parameter
     *            that can own a call through the page, sorted
     */
    private record CallOwners(Map<String, CallOwnership> byMethod,
            List<String> optionalMethods,
            List<String> ambiguousMethods) implements Serializable {
    }

    /**
     * Checks the {@link JsDefinitionImport imports} of an interface that
     * declares methods of the given definition: they are not for a definition
     * that stands in for strings, every one of them names something, except the
     * one that names the module of a definition that calls a module, which
     * every interface declaring its methods has exactly one of, every name can
     * be a parameter of the generated function, once, no snippet is called with
     * a parameter of the same name, and the interface declares a method that
     * gets them.
     */
    private static void checkImports(Class<?> definitionType,
            Class<?> importingType, boolean snippets, boolean module,
            boolean declaresMethods) {
        JsDefinitionImport[] imports = importingType
                .getDeclaredAnnotationsByType(JsDefinitionImport.class);
        String declarer = (importingType == definitionType)
                ? definitionType.getName()
                : (definitionType.getName() + " extends "
                        + importingType.getName() + ", which");
        if (module && declaresMethods) {
            checkModuleImport(declarer, imports);
        }
        if (imports.length == 0) {
            return;
        }
        if (definitionType.isAnnotationPresent(JsStringFallback.class)) {
            throw new IllegalArgumentException(declarer
                    + " is annotated with @JsDefinitionImport, which does not"
                    + " apply to an interface annotated with"
                    + " @JsStringFallback: the string it stands in for can not"
                    + " name what a module exports");
        }
        Set<String> names = new HashSet<>();
        for (JsDefinitionImport declared : imports) {
            List<JsDefinitionImports.Binding> bindings = JsDefinitionImports
                    .collectBindings(declared);
            if (bindings.isEmpty() && module) {
                // The module the JavaScript runs on, which checkModuleImport
                // has counted
                continue;
            }
            if (bindings.isEmpty()) {
                throw new IllegalArgumentException(declarer
                        + " has @JsDefinitionImport(from = \"" + declared.from()
                        + "\") with no names to import. Declare a"
                        + " defaultExport, a namespace or exports, or use"
                        + " @JsModule to load the module for its side effects");
            }
            for (JsDefinitionImports.Binding binding : bindings) {
                String name = binding.name();
                if (!JsIdentifiers.isParameterName(name)
                        || JsDefinitionImports.EXECUTION_CONTEXT.equals(name)) {
                    throw new IllegalArgumentException(declarer + " declares '"
                            + name + "' in @JsDefinitionImport(from = \""
                            + declared.from() + "\"), which can not be"
                            + " imported as a name. Use a JavaScript"
                            + " identifier that is not a reserved word, not"
                            + " $0, $1, ..., which name the arguments, and"
                            + " not " + JsDefinitionImports.EXECUTION_CONTEXT
                            + ". Import a module whose export can not be"
                            + " named so as a namespace");
                }
                if (!names.add(name)) {
                    throw new IllegalArgumentException(declarer + " declares '"
                            + name + "' more than once in @JsDefinitionImport."
                            + " Import one of them as a namespace");
                }
            }
        }
        if (snippets) {
            checkSnippetParameterNames(declarer, importingType, names);
        }
        if (!declaresMethods) {
            // The imports of an interface are given to the methods it
            // declares, so these would reach no JavaScript at all
            throw new IllegalArgumentException(declarer
                    + " is annotated with @JsDefinitionImport but declares no"
                    + " method of its own. The imports are given to the"
                    + " methods of the interface that declares them, so"
                    + " annotate the interface that declares the methods"
                    + " that use them");
        }
    }

    /**
     * Checks that no snippet the given interface declares is called with a
     * parameter of the same name as one of its imports, which would hide the
     * import from its JavaScript.
     */
    private static void checkSnippetParameterNames(String declarer,
            Class<?> importingType, Set<String> importedNames) {
        for (Method method : ReflectTools
                .getCurrentPublicMethods(importingType)) {
            if (method.getDeclaringClass() != importingType
                    || JsCall.declaredExpression(method) == null) {
                continue;
            }
            List<String> hidden = JsCall.getFunctionParameterNames(method)
                    .stream().filter(importedNames::contains).toList();
            if (!hidden.isEmpty()) {
                throw new IllegalArgumentException(declarer + " has "
                        + method.getName() + " called with "
                        + String.join(", ", hidden)
                        + ", which @JsDefinitionImport also declares. The"
                        + " parameter would hide the import, so give one of"
                        + " them another name, or import the module as a"
                        + " namespace");
            }
        }
    }

    /**
     * Checks that an interface declaring methods of a definition that calls a
     * module names that module, the <code>this</code> of its JavaScript, with
     * exactly one import that names nothing.
     */
    private static void checkModuleImport(String declarer,
            JsDefinitionImport[] imports) {
        List<String> modules = Stream.of(imports)
                .filter(declared -> JsDefinitionImports
                        .collectBindings(declared).isEmpty())
                .map(declared -> "\"" + declared.from() + "\"").toList();
        if (modules.size() != 1) {
            throw new IllegalArgumentException(declarer
                    + (modules.isEmpty() ? " imports no module"
                            : (" imports " + String.join(", ", modules)))
                    + " with @JsDefinitionImport without names. Its methods"
                    + " run with the module they call as this, so declare"
                    + " exactly one @JsDefinitionImport(from = ...) that names"
                    + " nothing, and import any other module with names");
        }
    }

    /**
     * Checks that a snippet type of the application, which a proxy implements,
     * declares no instance methods, since there is nothing on the server to run
     * them: the snippet only becomes something that can be called on the
     * client.
     */
    private static void checkSnippetType(Class<?> definitionType,
            Method method) {
        Class<?> snippetType = method.getReturnType();
        if (!isApplicationSnippetType(snippetType)) {
            return;
        }
        List<String> declared = Stream.of(snippetType.getMethods())
                .filter(declaredMethod -> !Modifier
                        .isStatic(declaredMethod.getModifiers()))
                .map(Method::getName).sorted().toList();
        if (!declared.isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " has " + method.getName() + " returning "
                    + snippetType.getName() + ", which declares "
                    + String.join(", ", declared)
                    + ". A snippet type that extends JsSnippet only names what"
                    + " a snippet is for, and the snippet only becomes"
                    + " something to call on the client, so the type can not"
                    + " declare instance methods");
        }
    }

    private static boolean returnsInvocationResult(Method method) {
        Class<?> returnType = method.getReturnType();
        // Also true for JavaScriptResult, as a supertype of the pending result,
        // whose type argument checkMethods checks before getting here
        return returnType == void.class
                || returnType.isAssignableFrom(PendingJavaScriptResult.class);
    }

    private static Map<Method, JavaType> collectResultTypes(
            Class<?> definitionType) {
        TypeFactory typeFactory = JacksonUtils.getMapper().getTypeFactory();
        Map<Method, JavaType> types = new HashMap<>();
        for (Method method : definitionType.getMethods()) {
            if (method.getReturnType() == JavaScriptResult.class) {
                JavaType type = typedResultType(method, definitionType,
                        typeFactory);
                if (type != null) {
                    types.put(method, type);
                }
            }
        }
        return Map.copyOf(types);
    }

    /**
     * Gets the type to convert the value of a method returning
     * {@link JavaScriptResult} to, or <code>null</code> if its type argument is
     * raw, a wildcard or refers to a type variable that the definition does not
     * bind to a type, none of which tells what to convert the result to.
     */
    private static @Nullable JavaType typedResultType(Method method,
            Class<?> definitionType, TypeFactory types) {
        if (method
                .getGenericReturnType() instanceof ParameterizedType parameterized) {
            Type argument = parameterized.getActualTypeArguments()[0];
            return argument instanceof WildcardType ? null
                    : resolve(argument, definitionType, types);
        }
        return null;
    }

    /**
     * Resolves a type as seen from the given JavaScript definition, or answers
     * <code>null</code> if it refers to a type variable that the definition
     * does not bind to a type, such as one of its own, of a method, or of an
     * interface it inherits as a raw type. A wildcard within a type argument
     * resolves to its upper bound, as Jackson does.
     */
    private static @Nullable JavaType resolve(Type type,
            Class<?> definitionType, TypeFactory types) {
        return switch (type) {
        case Class<?> plain -> types.constructType(plain);
        case TypeVariable<?> variable -> {
            if (!(variable.getGenericDeclaration() instanceof Class<?>)) {
                yield null;
            }
            @SuppressWarnings("unchecked")
            Type bound = ReflectTools.getTypeParameter(definitionType,
                    (TypeVariable<Class<?>>) variable);
            // A variable nested in the bound type, as in List<T>, belongs to
            // an interface between the definition and the one declaring this
            // variable, so it is resolved the same way
            yield bound == null ? null : resolve(bound, definitionType, types);
        }
        case ParameterizedType parameterized -> {
            Type[] arguments = parameterized.getActualTypeArguments();
            JavaType[] resolved = new JavaType[arguments.length];
            for (int i = 0; i < arguments.length; i++) {
                Type argument = arguments[i] instanceof WildcardType wildcard
                        ? wildcard.getUpperBounds()[0]
                        : arguments[i];
                JavaType argumentType = resolve(argument, definitionType,
                        types);
                if (argumentType == null) {
                    yield null;
                }
                resolved[i] = argumentType;
            }
            yield types.constructParametricType(
                    ReflectTools.erase(parameterized), resolved);
        }
        case GenericArrayType array -> {
            JavaType component = resolve(array.getGenericComponentType(),
                    definitionType, types);
            yield component == null ? null
                    : types.constructArrayType(component);
        }
        default -> null;
        };
    }

    /**
     * Checks whether the method returns a snippet type that this class can
     * create.
     */
    private static boolean returnsSnippet(Method method) {
        return snippetFactory(method.getReturnType()) != null;
    }

    /**
     * Gets the factory that creates a snippet for a method with the given
     * return type. The factory gets the call and the generic return type of the
     * method. It creates one of these:
     * <ul>
     * <li>a {@link JsFunction}, if the return type allows it, or</li>
     * <li>a {@link DomEventFilter} or a {@link DomEventData}, which a DOM event
     * listener runs, or</li>
     * <li>an implementation of an interface that extends {@link JsSnippet},
     * which a component or an application declares for what it invokes on the
     * client.</li>
     * </ul>
     *
     * @return the factory, or <code>null</code> if the type is not a snippet
     *         type that this class can create
     */
    private static @Nullable BiFunction<JsCall, Type, JsSnippet> snippetFactory(
            Class<?> returnType) {
        if (returnType == DomEventFilter.class) {
            return (call, genericType) -> DomEventFilter.ofDeclaredCall(call);
        } else if (returnType == DomEventData.class) {
            return DomEventData::ofDeclaredCall;
        } else if (JsSnippet.class.isAssignableFrom(returnType)
                && returnType.isAssignableFrom(JsFunction.class)) {
            return (call, genericType) -> JsFunction.ofDeclaredCall(call);
        } else if (isApplicationSnippetType(returnType)) {
            return (call, genericType) -> createDeclaredSnippet(returnType,
                    call);
        }
        return null;
    }

    /**
     * Checks whether the given type is a snippet type that an application or a
     * component declares, as an interface that extends {@link JsSnippet}, and
     * that a proxy implements when a snippet method returns it.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param type
     *            the type to check, not <code>null</code>
     * @return <code>true</code> if the type is a snippet type of the
     *         application, <code>false</code> otherwise
     */
    public static boolean isApplicationSnippetType(Class<?> type) {
        return type.isInterface() && type != JsSnippet.class
                && JsSnippet.class.isAssignableFrom(type);
    }

    private static JsSnippet createDeclaredSnippet(Class<?> snippetType,
            JsCall call) {
        // Fail fast at the call that captures an unsupported value, as a
        // JsFunction does
        call.encodeSnippetCaptures();
        return (JsSnippet) Proxy.newProxyInstance(snippetType.getClassLoader(),
                new Class<?>[] { snippetType },
                new DeclaredSnippetHandler(snippetType, call));
    }

    /**
     * Gets the call of the {@link JsSnippets} method that declared the given
     * snippet. The client looks up the function that the call names in the
     * bundle and runs it with the arguments of the call. This works for every
     * snippet that a {@link JsSnippets} method returns: a {@link JsFunction}, a
     * {@link DomEventFilter}, a {@link DomEventData}, and an implementation of
     * an interface that extends {@link JsSnippet}, whichever artifact declares
     * that interface.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param snippet
     *            the snippet, not <code>null</code>
     * @return the declaring call, or <code>null</code> if no {@link JsSnippets}
     *         method declared the snippet, such as a {@link JsFunction} with a
     *         body
     */
    public static @Nullable JsCall findDeclaredCall(JsSnippet snippet) {
        return switch (snippet) {
        case JsFunction function -> function.getDeclaredCall();
        case DomEventFilter filter -> filter.getDeclaredCall();
        case DomEventData<?> data -> data.getDeclaredCall();
        default -> Proxy.isProxyClass(snippet.getClass())
                && Proxy.getInvocationHandler(
                        snippet) instanceof DeclaredSnippetHandler handler
                                ? handler.call()
                                : null;
        };
    }

    /**
     * Turns a call of a JavaScript definition into a {@link JsCall} and runs it
     * through the function it was created with.
     *
     * @param runner
     *            the function that runs the call
     * @param definitionType
     *            the interface of the JavaScript definition
     */
    private record JsDefinitionHandler(
            SerializableFunction<JsCall, PendingJavaScriptResult> runner,
            Class<?> definitionType)
            implements
                InvocationHandler,
                Serializable {

        @Override
        public @Nullable Object invoke(Object proxy, Method method,
                @Nullable Object @Nullable [] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return method.invoke(this, args);
            }
            List<Object> arguments = args == null ? List.of()
                    : Arrays.asList(args);
            PendingJavaScriptResult result = runner.apply(
                    new JsCall(definitionType, method.getName(), arguments));
            Class<?> returnType = method.getReturnType();
            if (returnType == JavaScriptResult.class) {
                // checkMethods rejects a method whose result type does not
                // resolve, so every JavaScriptResult method has one
                JavaType valueType = Objects.requireNonNull(definitions
                        .get(definitionType).resultTypes().get(method));
                // Not wrapped, because the pending result already is a
                // JavaScriptResult<JsonNode> and hands a JavaScript null over
                // as a NullNode, like its own then(Consumer<JsonNode>).
                // Decoding turns null into a Java null instead, which is right
                // for other node types such as ObjectNode, as with
                // then(Class, Consumer), but would change what JsonNode gets.
                return valueType.hasRawClass(JsonNode.class) ? result
                        : new TypedJavaScriptResult<>(result, valueType);
            }
            return returnType == void.class ? null : result;
        }
    }

    /**
     * A {@link JavaScriptResult} that converts the JSON value of a pending
     * result to the type that a method of a JavaScript definition declares. It
     * adds a handler to the pending result only when a handler is added to it,
     * so a call whose result nobody reads has no round trip for the result.
     *
     * @param <T>
     *            the type of the result
     * @param pending
     *            the pending result of the call
     * @param valueType
     *            the type to convert the result to
     */
    private record TypedJavaScriptResult<T>(PendingJavaScriptResult pending,
            JavaType valueType) implements JavaScriptResult<T> {

        @Override
        public boolean cancelExecution() {
            return pending.cancelExecution();
        }

        @Override
        public boolean isSentToBrowser() {
            return pending.isSentToBrowser();
        }

        @Override
        public void then(@Nullable SerializableConsumer<T> resultHandler,
                @Nullable SerializableConsumer<String> errorHandler) {
            // Callers outside null-marked code can still pass null, which is
            // rejected like PendingJavaScriptResult does
            if (resultHandler == null) {
                throw new IllegalArgumentException(
                        "Result handler cannot be null");
            }
            TypedJavaScriptResultUtil.then(pending,
                    json -> JacksonCodec.decodeAs(json, valueType),
                    resultHandler, errorHandler);
        }

        @Override
        public CompletableFuture<T> toCompletableFuture() {
            return TypedJavaScriptResultUtil.toCompletableFuture(pending,
                    json -> JacksonCodec.decodeAs(json, valueType));
        }
    }

    /**
     * Implements a snippet type of the application, whose only methods are the
     * ones of {@link Object}: two snippets are equal when they are declared by
     * the same method with equal arguments. An array argument, such as the
     * trailing arguments of a variadic method, is compared by its current
     * contents, as for a declared {@link JsFunction}.
     */
    private record DeclaredSnippetHandler(Class<?> snippetType,
            JsCall call) implements InvocationHandler, Serializable {

        @Override
        public @Nullable Object invoke(Object proxy, Method method,
                @Nullable Object[] args) {
            // The type declares no instance methods, so only equals, hashCode
            // and toString of Object reach this
            return switch (method.getName()) {
            case "equals" ->
                args[0] != null && Proxy.isProxyClass(args[0].getClass())
                        && equals(Proxy.getInvocationHandler(args[0]));
            case "hashCode" -> hashCode();
            default -> snippetType.getSimpleName() + "["
                    + call.definitionType().getSimpleName() + "."
                    + call.methodName() + "]";
            };
        }

        @Override
        public boolean equals(@Nullable Object obj) {
            return obj instanceof DeclaredSnippetHandler(Class<?> otherType, JsCall otherCall)
                    && snippetType == otherType
                    && call.definitionType() == otherCall.definitionType()
                    && call.methodName().equals(otherCall.methodName())
                    && Arrays.deepEquals(call.flattenArguments().toArray(),
                            otherCall.flattenArguments().toArray());
        }

        @Override
        public int hashCode() {
            return Objects.hash(snippetType, call.definitionType(),
                    call.methodName(),
                    Arrays.deepHashCode(call.flattenArguments().toArray()));
        }
    }

    /**
     * Answers a call of a JavaScript definition with the snippet that the call
     * declares. Nothing runs on the server.
     *
     * @param definitionType
     *            the interface of the JavaScript definition
     */
    private record JsSnippetHandler(Class<?> definitionType)
            implements
                InvocationHandler,
                Serializable {

        @Override
        public @Nullable Object invoke(Object proxy, Method method,
                @Nullable Object @Nullable [] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return method.invoke(this, args);
            }
            List<Object> arguments = args == null ? List.of()
                    : Arrays.asList(args);
            // checkMethods only accepts methods that return a snippet type
            // this class can create
            return Objects
                    .requireNonNull(snippetFactory(method.getReturnType()))
                    .apply(new JsCall(definitionType, method.getName(),
                            arguments), method.getGenericReturnType());
        }
    }
}
