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
import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.node.ArrayNode;

import com.vaadin.flow.dom.Element;
import com.vaadin.flow.internal.ConstantPoolKey;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.ReflectTools;
import com.vaadin.flow.internal.ReflectionCache;
import com.vaadin.flow.internal.StringUtil;
import com.vaadin.flow.js.internal.JsDefinitionImports;
import com.vaadin.flow.js.internal.JsWithExecutionContext;

/**
 * A call made through {@link Element#executeJs(Class)}: which definition
 * interface, which method of it, and the arguments that were passed.
 * <p>
 * The call is what is scheduled, and what a driver of the client side that can
 * not run JavaScript sees in the pending invocation queue. A browser is sent
 * less than this: the identifier of the function to run and the arguments,
 * never the JavaScript itself, which it looks up in the bundle, and never the
 * interface or the method, which stay on the server. Such a driver can dispatch
 * on the interface and the method, or hand the call to an implementation of the
 * same interface with {@link #invokeOn(Object)} and let Java dispatch it:
 *
 * <pre>
 * if (call.definitionType() == FocusJs.class) {
 *     call.invokeOn(new FocusSimulation(Element.get(pending.getOwner())));
 * }
 * </pre>
 * <p>
 * A call of a method that declares a {@link JsSnippet}, made through the
 * implementation that {@link JsSnippets#of(Class)} hands out, is a call too,
 * but it is not scheduled and runs nothing: it is what the snippet it answers
 * with carries. Its {@link #getFunctionId() function} is the one of the snippet
 * registry that the client calls with the arguments to get the value of the
 * snippet, and {@link #isSnippet()} tells the two apart.
 *
 * @param definitionType
 *            the JavaScript definition the call was made on
 * @param methodName
 *            the name of the called method
 * @param arguments
 *            the arguments of the call, in declaration order, any of which may
 *            be <code>null</code>
 * @since 25.4
 */
public record JsCall(Class<?> definitionType, String methodName,
        List<Object> arguments) implements Serializable {

    /**
     * What a JavaScript identifier is made of. Unicode escapes, which an
     * identifier may also contain, are left out: nothing written in Java needs
     * them.
     */
    private static final Pattern IDENTIFIER = Pattern.compile(
            "[\\p{L}\\p{Nl}_$][\\p{L}\\p{Nl}\\p{Mn}\\p{Mc}\\p{Nd}\\p{Pc}$]*");

    /**
     * What a captured argument is named in the generated function, which a
     * parameter of the inner function would hide.
     */
    private static final Pattern CAPTURE_NAME = Pattern.compile("\\$\\d+");

    /**
     * The words that can not name a parameter of a function in a module, which
     * is what the generated file is, as it runs in strict mode.
     */
    private static final Set<String> RESERVED_WORDS = Set.of("arguments",
            "await", "break", "case", "catch", "class", "const", "continue",
            "debugger", "default", "delete", "do", "else", "enum", "eval",
            "export", "extends", "false", "finally", "for", "function", "if",
            "implements", "import", "in", "instanceof", "interface", "let",
            "new", "null", "package", "private", "protected", "public",
            "return", "static", "super", "switch", "this", "throw", "true",
            "try", "typeof", "var", "void", "while", "with", "yield");

    /**
     * The methods of each JavaScript definition, each with the identifier of
     * the function it declares and the names a snippet is called with. Cached
     * since a call is resolved several times when it is sent, and resolving it
     * otherwise copies the methods of the interface, hashes the declared
     * JavaScript and checks the declared names every time. Keyed by any class,
     * since a JavaScript definition extends one of two marker interfaces rather
     * than a common supertype.
     */
    private static final ReflectionCache<Object, List<DeclaredMethod>> declaredMethods = new ReflectionCache<>(
            JsCall::collectDeclaredMethods);

    /**
     * A method of a JavaScript definition, the identifier of the function it
     * declares, or <code>null</code> for a method that declares no JavaScript,
     * and the names the function of a snippet is called with, empty when it
     * declares none.
     */
    private record DeclaredMethod(Method method, @Nullable String functionId,
            List<String> functionParameterNames) {
    }

    /**
     * Creates a call of the given method of the given JavaScript definition.
     *
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @param methodName
     *            the name of the called method, not <code>null</code>
     * @param arguments
     *            the arguments of the call, not <code>null</code>
     */
    public JsCall {
        Objects.requireNonNull(definitionType,
                "Definition type cannot be null");
        Objects.requireNonNull(methodName, "Method name cannot be null");
        // Copied rather than List.copyOf, which rejects a null element: an
        // argument may be null, and the client gets it as null
        arguments = Collections.unmodifiableList(new ArrayList<>(arguments));
    }

    /**
     * Gets the identifier of the function that runs the given JavaScript with
     * the given parameters, which is the key the generated bundle registers
     * that function under and the only thing the client is told about a call.
     * <p>
     * A hash of the JavaScript, so that the name of the Java that declared it
     * stays on the server. What the parameters of the generated function are
     * made of is hashed with it, so that two methods declaring the same
     * JavaScript are the same function only when it runs the same way: for the
     * same number of parameters, and with the last one collecting a variable
     * number of arguments in both or in neither.
     *
     * @param expression
     *            the declared JavaScript, not <code>null</code>
     * @param parameterCount
     *            the number of parameters of the declaring method
     * @param variadic
     *            whether its last parameter collects a variable number of
     *            arguments
     * @return the function identifier, not <code>null</code>
     */
    public static String functionId(String expression, int parameterCount,
            boolean variadic) {
        return StringUtil.getHash(
                parameterCount + (variadic ? "*" : "") + ":" + expression,
                StandardCharsets.UTF_8);
    }

    /**
     * Gets the identifier of the function that the given method of a JavaScript
     * definition declares.
     * <p>
     * For a method that runs its JavaScript when it is called, this is
     * {@link #functionId(String, int, boolean)}. For a method that returns a
     * {@link JsSnippet}, the generated function is not run by the call but
     * evaluated later by what the snippet is passed to, and it is generated
     * differently: it is not <code>async</code>, and it wraps the expression in
     * a function taking the {@link JsFunctionParameterNames} parameters. What
     * sets it apart is hashed with the JavaScript, so a snippet and a call that
     * declare the same JavaScript are different functions, and so are two
     * snippets called with different parameters. A method annotated with
     * {@link JsWithExecutionContext} is generated with the execution context as
     * a leading parameter, and is told apart the same way. The
     * {@link JsDefinitionImport imports} of the interface that declares the
     * method are hashed with it too, so the same JavaScript with other imports
     * is another function.
     *
     * @param method
     *            a method that {@link #declaredExpression(Method) declares
     *            JavaScript}, not <code>null</code>
     * @return the function identifier, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the method declares no JavaScript, or declares parameter
     *             names that can not be generated
     */
    public static String functionId(Method method) {
        String functionId = functionIdWithoutImports(method);
        String imports = JsDefinitionImports.describe(
                JsDefinitionImports.collect(method.getDeclaringClass()));
        if (imports.isEmpty()) {
            return functionId;
        }
        // Nothing else is hashed from what starts with "imports", and the
        // identifier it ends with tells apart the kinds of function
        return StringUtil.getHash("imports" + imports + ":" + functionId,
                StandardCharsets.UTF_8);
    }

    private static String functionIdWithoutImports(Method method) {
        String expression = declaredExpression(method);
        if (expression == null) {
            throw new IllegalArgumentException("Method " + method.getName()
                    + " of " + method.getDeclaringClass().getName()
                    + " declares no JavaScript. Annotate it with @JsExpression");
        }
        int parameterCount = method.getParameterCount();
        boolean variadic = method.isVarArgs();
        if (method.isAnnotationPresent(JsWithExecutionContext.class)) {
            // A call is hashed from what starts with the parameter count and a
            // snippet from what starts with "(", so this never shares the hash
            // input of either
            return StringUtil
                    .getHash(
                            "executionContext," + parameterCount
                                    + (variadic ? "*" : "") + ":" + expression,
                            StandardCharsets.UTF_8);
        }
        if (!JsSnippet.class.isAssignableFrom(method.getReturnType())) {
            return functionId(expression, parameterCount, variadic);
        }
        return snippetFunctionId(expression, getFunctionParameterNames(method),
                parameterCount, variadic);
    }

    /**
     * Gets the JavaScript that the given method of a JavaScript definition
     * declares.
     * <p>
     * That is the value of {@link JsExpression} on the method. A method without
     * the annotation that is declared in an interface extending
     * {@link JsInvokers} or {@link JsModuleInvokers}, and that is neither a
     * default nor a static method, declares a call of the method of the same
     * name on <code>this</code>, which is the element or the module, with the
     * arguments of the call, the last one spread for a variadic method, and the
     * value of that call as its result. The arguments are referenced as
     * <code>$0</code>, <code>$1</code> and so on, in the order of the
     * parameters:
     *
     * <pre>
     * void focus();
     * // return this.focus();
     *
     * PendingJavaScriptResult checkVisibility(JsonNode options);
     * // return this.checkVisibility($0);
     *
     * void setAttribute(String name, String value);
     * // return this.setAttribute($0, $1);
     *
     * void append(Object... nodes);
     * // return this.append(...$0);
     *
     * void insertAdjacent(String position, Object... nodes);
     * // return this.insertAdjacent($0, ...$1);
     * </pre>
     *
     * The array of a variadic method is passed as a single argument, so it is
     * spread to give the element method one argument per value:
     * <code>append(a, b)</code> runs <code>this.append(a, b)</code>, not
     * <code>this.append([a, b])</code>.
     * <p>
     * Which interface declares the method is what counts, not the definition it
     * is called through: a method that a definition inherits from an interface
     * that extends neither {@link JsInvokers} nor {@link JsModuleInvokers}
     * declares nothing without the annotation.
     *
     * @param method
     *            a method of a JavaScript definition, not <code>null</code>
     * @return the declared JavaScript, or <code>null</code> if the method
     *         declares none
     * @since 25.5
     */
    public static @Nullable String declaredExpression(Method method) {
        JsExpression annotation = method.getAnnotation(JsExpression.class);
        if (annotation != null) {
            return annotation.value();
        }
        Class<?> declaringClass = method.getDeclaringClass();
        if (!declaringClass.isInterface()
                || !(JsInvokers.class.isAssignableFrom(declaringClass)
                        || JsModuleInvokers.class
                                .isAssignableFrom(declaringClass))
                || method.isDefault()
                || Modifier.isStatic(method.getModifiers())) {
            return null;
        }
        String arguments = IntStream.range(0, method.getParameterCount())
                .mapToObj(index -> (method.isVarArgs()
                        && index == method.getParameterCount() - 1 ? "...$"
                                : "$")
                        + index)
                .collect(Collectors.joining(", "));
        return "return this." + method.getName() + "(" + arguments + ");";
    }

    /**
     * Gets the identifier of the function that a method declaring a
     * {@link JsSnippet} registers in the generated bundle, from what the method
     * declares.
     *
     * @param expression
     *            the declared JavaScript, not <code>null</code>
     * @param parameterNames
     *            the names of the parameters of the snippet function, as
     *            {@link JsFunctionParameterNames} declares them, not
     *            <code>null</code>
     * @param parameterCount
     *            the number of parameters of the declaring method, which are
     *            the captures of the snippet
     * @param variadic
     *            whether its last parameter collects a variable number of
     *            arguments
     * @return the function identifier, not <code>null</code>
     */
    public static String snippetFunctionId(String expression,
            List<String> parameterNames, int parameterCount, boolean variadic) {
        // A call is hashed from what starts with the parameter count, so a
        // snippet starting with anything else never shares its hash input
        String kind = "(" + String.join(",", parameterNames) + ")=>";
        return StringUtil.getHash(kind + parameterCount + (variadic ? "*" : "")
                + ":" + expression, StandardCharsets.UTF_8);
    }

    /**
     * Gets the names of the parameters that the function a snippet evaluates to
     * is called with. They come from {@link JsFunctionParameterNames} on the
     * given method. If the method has no such annotation, they come from the
     * annotation on the snippet type that the method returns.
     * <p>
     * The names become parameters of the generated function, so each of them is
     * checked to be one that a function in a JavaScript module can declare and
     * that does not hide one of the captured arguments.
     *
     * @param method
     *            a method of a JavaScript definition, not <code>null</code>
     * @return the parameter names in the order they are passed, empty when
     *         neither the method nor the snippet type it returns is annotated
     *         with {@link JsFunctionParameterNames}
     * @throws IllegalArgumentException
     *             if a name is not a JavaScript identifier, is a reserved word,
     *             names a captured argument or is declared twice
     */
    public static List<String> getFunctionParameterNames(Method method) {
        JsFunctionParameterNames annotation = method
                .getAnnotation(JsFunctionParameterNames.class);
        if (annotation == null) {
            // A snippet type that is always called in the same way declares
            // the names once, for all methods that return it
            annotation = method.getReturnType()
                    .getAnnotation(JsFunctionParameterNames.class);
        }
        if (annotation == null) {
            return List.of();
        }
        List<String> names = List.of(annotation.value());
        for (String name : names) {
            if (!isParameterName(name)) {
                throw new IllegalArgumentException("Method " + method.getName()
                        + " of " + method.getDeclaringClass().getName()
                        + " declares '" + name
                        + "' in @JsFunctionParameterNames, which can not name a parameter."
                        + " Use a JavaScript identifier that is not a reserved"
                        + " word and not $0, $1, ..., which name the captured"
                        + " arguments");
            }
        }
        if (Set.copyOf(names).size() != names.size()) {
            throw new IllegalArgumentException("Method " + method.getName()
                    + " of " + method.getDeclaringClass().getName()
                    + " declares a name more than once in @JsFunctionParameterNames: "
                    + names);
        }
        return names;
    }

    /**
     * Checks whether the given name can name a parameter of a generated
     * function: it is a JavaScript identifier that is not a reserved word and
     * not one of <code>$0</code>, <code>$1</code>, &hellip;, which name the
     * arguments of the call.
     */
    static boolean isParameterName(String name) {
        return IDENTIFIER.matcher(name).matches()
                && !RESERVED_WORDS.contains(name)
                && !CAPTURE_NAME.matcher(name).matches();
    }

    /**
     * Gets the identifier of the function of this call, which is what the
     * client looks the JavaScript up in the bundle by: the function that runs
     * the call, or for a {@link #isSnippet() snippet} the function that
     * produces the value of the snippet from the arguments.
     *
     * @return the function identifier, not <code>null</code>
     */
    public String getFunctionId() {
        String functionId = resolveMethod().functionId();
        if (functionId == null) {
            throw notDeclaredException();
        }
        return functionId;
    }

    /**
     * Gets the names of the parameters that the function a snippet call
     * declares is called with.
     *
     * @return the parameter names, empty when the called method declares none
     * @see #getFunctionParameterNames(Method)
     */
    public List<String> getFunctionParameterNames() {
        return resolveMethod().functionParameterNames();
    }

    /**
     * Whether the called method declares a {@link JsSnippet}, which a call of
     * it answers with rather than running JavaScript.
     *
     * @return <code>true</code> when the called method returns a snippet type
     */
    public boolean isSnippet() {
        return JsSnippet.class
                .isAssignableFrom(resolveMethod().method().getReturnType());
    }

    /**
     * Whether the called method collects a variable number of arguments into
     * its last parameter.
     * <p>
     * The generated function collects them into a rest parameter, which does
     * not count towards the length of the function, so the client is told how
     * many arguments a call of such a function carries rather than reading it
     * off the function.
     *
     * @return <code>true</code> when the called method is variadic
     */
    public boolean isVariadic() {
        return resolveMethod().method().isVarArgs();
    }

    /**
     * Encodes the arguments of this call as the captures of a snippet. The
     * captures are sent to the client together with the snippet.
     * <p>
     * A snippet calls this when it is created. So an error is thrown right
     * away, not later when the snippet is used, in these cases:
     * <ul>
     * <li>the method does not declare a snippet, or</li>
     * <li>an argument cannot be sent to the client.</li>
     * </ul>
     * A snippet that is sent more than once, such as one that an event listener
     * uses, calls this again each time it is sent. An element is then sent with
     * the id that it has at that time.
     *
     * @return the encoded captures, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the called method does not declare a {@link JsSnippet}
     * @throws RuntimeException
     *             if any argument cannot be encoded to be sent to the client
     */
    public ArrayNode encodeSnippetCaptures() {
        if (!isSnippet()) {
            throw new IllegalArgumentException("Method " + methodName + " of "
                    + definitionType.getName()
                    + " does not declare a JsSnippet, so a call of it runs"
                    + " JavaScript rather than declaring a snippet");
        }
        return flattenArguments().stream().map(JacksonCodec::encodeWithTypeInfo)
                .collect(JacksonUtils.asArray());
    }

    /**
     * Creates a short key that identifies a snippet created by this call: its
     * function and its captures. Two snippets with the same key are treated as
     * the same.
     * <p>
     * If all captures are plain values (see
     * {@link #hasOnlyPlainSnippetCaptures()}), the key is made from the
     * function and the values. Two calls of the same method with equal plain
     * values then have the same key.
     * <p>
     * Any other capture, for example an element, may be encoded differently
     * each time the snippet is sent: an element gets a new id when it moves to
     * another UI. So for such captures, the key is made from a random value,
     * and it is different for each call of this method.
     *
     * @return the key of the snippet, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the called method does not declare a {@link JsSnippet}
     * @throws RuntimeException
     *             if any argument cannot be encoded to be sent to the client
     */
    public String createSnippetKey() {
        // Also checks that the captures can be sent
        ArrayNode encoded = encodeSnippetCaptures();
        String captures = hasOnlyPlainSnippetCaptures() ? encoded.toString()
                : UUID.randomUUID().toString();
        return ConstantPoolKey.calculateHash(getFunctionId() + captures);
    }

    /**
     * Checks whether all captures of a snippet created by this call are plain
     * values: strings, numbers of the boxed primitive types,
     * <code>BigInteger</code> or <code>BigDecimal</code>, booleans, characters,
     * enums or <code>null</code>. Plain values are encoded in the same way each
     * time the snippet is sent. It is also <code>true</code> when there are no
     * captures.
     *
     * @return <code>true</code> if all captures are plain values
     */
    public boolean hasOnlyPlainSnippetCaptures() {
        return flattenArguments().stream().allMatch(JsCall::isPlainValue);
    }

    private static boolean isPlainValue(Object value) {
        return value == null || value instanceof String
                || isUnchangeableNumber(value) || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?>;
    }

    // Not every Number: AtomicInteger, AtomicLong and the like can change
    // after the snippet is created, but its key would not
    private static boolean isUnchangeableNumber(Object value) {
        return value instanceof Integer || value instanceof Long
                || value instanceof Double || value instanceof Float
                || value instanceof Short || value instanceof Byte
                || value instanceof BigInteger || value instanceof BigDecimal;
    }

    /**
     * Gets the arguments of this call as the client receives them, which
     * spreads the array that a variadic call collects its trailing arguments
     * into.
     * <p>
     * {@link #arguments()} holds what Java passed, where a variadic tail is a
     * single array argument. The browser gets each of its values on its own, so
     * that an element, a return channel or a function among them is sent as the
     * reference it is rather than as part of a nested array.
     *
     * @return the arguments as the client receives them, not <code>null</code>
     */
    public List<Object> flattenArguments() {
        if (arguments.isEmpty() || !isVariadic()) {
            return arguments;
        }
        List<Object> flattened = new ArrayList<>(
                arguments.subList(0, arguments.size() - 1));
        Object tail = arguments.get(arguments.size() - 1);
        // A call written as method(name, (Object[]) null) passes no trailing
        // arguments rather than one null argument, as Java reads it
        if (tail != null) {
            // Read through reflection rather than as an Object[], so that a
            // method declaring a primitive tail - int... for one - hands the
            // client its boxed values instead of failing on the array
            int length = Array.getLength(tail);
            for (int index = 0; index < length; index++) {
                flattened.add(Array.get(tail, index));
            }
        }
        return Collections.unmodifiableList(flattened);
    }

    /**
     * Gets what this call is sent with: its arguments as the client receives
     * them, and then the element to run the function on, which the client
     * applies the function to.
     * <p>
     * The element a call was made on goes into that last place, and a call made
     * on nothing in particular - page JavaScript, which works on globals - puts
     * <code>null</code> there, so a client reads the two the same way.
     *
     * @param runOn
     *            the element to run the function on, or <code>null</code> for
     *            page JavaScript, which runs on nothing in particular
     * @return the parameters of the call, not <code>null</code>
     */
    public Object[] parametersFor(@Nullable Element runOn) {
        List<Object> parameters = new ArrayList<>(flattenArguments());
        parameters.add(runOn);
        return parameters.toArray();
    }

    /**
     * Gets the JavaScript that this call runs in a browser, as
     * {@link #declaredExpression(Method) declared} by the called method.
     * <p>
     * The expression is not sent to the client, which runs the function that
     * the build generated from the same declaration. It is available here for
     * the server side, for instance for a test that asserts what a browser
     * would run.
     *
     * @return the JavaScript expression, not <code>null</code>
     */
    public String getExpression() {
        return expressionOf(resolveMethod().method());
    }

    private String expressionOf(Method method) {
        String expression = declaredExpression(method);
        if (expression == null) {
            throw notDeclaredException();
        }
        return expression;
    }

    private IllegalStateException notDeclaredException() {
        return new IllegalStateException("Method " + methodName + " of "
                + definitionType.getName()
                + " declares no JavaScript. Annotate it with @JsExpression");
    }

    /**
     * Runs this call on an implementation of the JavaScript definition, which
     * is how a driver of the client side reproduces it without running the
     * JavaScript.
     *
     * @param implementation
     *            an implementation of {@link #definitionType()}, not
     *            <code>null</code>
     * @return the value returned by the implementation, or <code>null</code>
     *         for a void method
     * @throws IllegalArgumentException
     *             if the implementation does not implement
     *             {@link #definitionType()}
     */
    public Object invokeOn(Object implementation) {
        if (!definitionType.isInstance(implementation)) {
            throw new IllegalArgumentException(
                    implementation.getClass().getName() + " does not implement "
                            + definitionType.getName());
        }
        try {
            return resolveMethod().method().invoke(implementation,
                    arguments.toArray());
        } catch (IllegalAccessException | InvocationTargetException e) {
            Throwable cause = e instanceof InvocationTargetException
                    ? e.getCause()
                    : e;
            // What the implementation threw is what the caller wants to see
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(
                    "Could not run " + methodName + " on " + implementation,
                    cause);
        }
    }

    /**
     * Finds the called method by name and argument count. Overloads that differ
     * only in parameter types are not distinguishable this way, which is a
     * limitation of the prototype rather than of the idea.
     */
    private DeclaredMethod resolveMethod() {
        List<DeclaredMethod> candidates = declaredMethods.get(definitionType)
                .stream()
                .filter(declared -> declared.method().getName()
                        .equals(methodName)
                        && declared.method().getParameterCount() == arguments
                                .size())
                .toList();
        if (candidates.size() != 1) {
            throw new IllegalStateException("Expected exactly one method named "
                    + methodName + " with " + arguments.size()
                    + " parameters in " + definitionType.getName() + ", found "
                    + candidates.size());
        }
        return candidates.get(0);
    }

    private static List<DeclaredMethod> collectDeclaredMethods(
            Class<?> definitionType) {
        List<DeclaredMethod> declared = new ArrayList<>();
        // Not getMethods(), whose inherited methods keep the annotations they
        // had before the interface declaring them was hotswapped
        for (Method method : ReflectTools
                .getCurrentPublicMethods(definitionType)) {
            boolean declaresJavaScript = declaredExpression(method) != null;
            // Only a snippet wraps a function around its expression, so only
            // a snippet has names to check
            boolean declaresSnippet = declaresJavaScript
                    && JsSnippet.class.isAssignableFrom(method.getReturnType());
            declared.add(new DeclaredMethod(method,
                    declaresJavaScript
                            ? JsStringFallbacks.functionId(definitionType,
                                    method)
                            : null,
                    declaresSnippet ? getFunctionParameterNames(method)
                            : List.of()));
        }
        return List.copyOf(declared);
    }
}
