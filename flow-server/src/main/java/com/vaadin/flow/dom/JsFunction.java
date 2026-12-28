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
package com.vaadin.flow.dom;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonValue;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.internal.ContentSecurityPolicyViolationReporter;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.ContentSecurityPolicyViolationException;

/**
 * A JavaScript function value with captured parameters that can be passed to
 * {@link Element#executeJs(String, Object...)} as a parameter and reified on
 * the client as an actual callable JS function.
 * <p>
 * The {@link #getBody() body} is a JavaScript function body. Captures are
 * referenced positionally as {@code $0}, {@code $1}, &hellip; (the same naming
 * convention as {@code executeJs} parameters). Additional named runtime
 * arguments can be declared with {@link #withArguments(String...)}: the
 * materialised function then accepts them positionally and the body references
 * them by name. On the client the value materialises as a function with the
 * captures pre-bound, so the parent {@code executeJs} can invoke it as
 * {@code $N(arg1, arg2, ...)} without ever concatenating user-supplied
 * JavaScript with framework boilerplate.
 * <p>
 * Captures may be any value accepted as a parameter to
 * {@link Element#executeJs(String, Object...) executeJs}, including
 * {@link Element} (attached elements arrive as DOM nodes, detached ones as
 * {@code null}) and nested {@link JsFunction} instances. Capture types are
 * validated when the value is created.
 * <p>
 * Inside the body, {@code this} is whatever the caller of the materialised
 * function chooses (i.e. it follows normal JavaScript call semantics &ndash;
 * not the host element). To use the host element from within the body, pass it
 * as a capture.
 * <p>
 * A function created with {@link #of(String, Object...)} is compiled in the
 * browser from its body, which a content security policy that does not allow
 * <code>unsafe-eval</code> forbids. A function can instead be declared as a
 * {@link JsSnippet} by a method of a {@link JsSnippets} interface, whose
 * JavaScript the build collects into the bundle, so the browser is sent the
 * identifier of the function and the captures rather than a body:
 *
 * <pre>
 * &#64;JsDefinition
 * public interface LoggerJs extends JsSnippets {
 *
 *     &#64;JsExpression("console.log($0, value);")
 *     &#64;JsFunctionParameterNames("value")
 *     JsFunction createLogger(String prefix);
 * }
 *
 * &#64;JsDefinition
 * public interface ClickJs extends JsInvokers {
 *
 *     &#64;JsExpression("this.addEventListener('click', () =&gt; $0('clicked'));")
 *     void onClick(JsFunction handler);
 * }
 *
 * button.getElement().executeJs(ClickJs.class)
 *         .onClick(JsSnippets.of(LoggerJs.class).createLogger("Button:"));
 * </pre>
 *
 * Such a function has no body on the server, and its runtime arguments are
 * declared by {@link JsFunctionParameterNames} rather than with
 * {@link #withArguments(String...)}.
 *
 * @author Vaadin Ltd
 * @since 25.2
 */
public final class JsFunction implements JsSnippet {

    private final @Nullable String body;
    private final @Nullable JsCall declaredCall;
    // The function of the bundle that no JsSnippets method declares, such as
    // the initializer of a connector, which the build generates on its own
    private final @Nullable String bundledFunctionId;
    // Written by writeObject, which keeps the Java objects in a JSON capture
    private transient List<@Nullable Object> captures;
    private final List<String> argumentNames;

    private JsFunction(@Nullable String body, @Nullable JsCall declaredCall,
            List<@Nullable Object> captures, List<String> argumentNames) {
        this(body, declaredCall, null, captures, argumentNames);
    }

    private JsFunction(@Nullable String body, @Nullable JsCall declaredCall,
            @Nullable String bundledFunctionId, List<@Nullable Object> captures,
            List<String> argumentNames) {
        this.body = body;
        this.declaredCall = declaredCall;
        this.bundledFunctionId = bundledFunctionId;
        this.captures = captures;
        this.argumentNames = argumentNames;
    }

    /**
     * Creates a JavaScript function value with the given body and captured
     * parameters.
     * <p>
     * The function is compiled in the browser from its body, which a content
     * security policy without <code>unsafe-eval</code> does not allow, so the
     * {@link ContentSecurityPolicyMode} of the application reports or refuses
     * it. A function declared by a method of a {@link JsSnippets} interface is
     * collected into the bundle instead, and the browser is sent only its
     * identifier and the captures. The class documentation shows how to declare
     * one.
     *
     * @param body
     *            the JavaScript function body, with captures referenced as
     *            {@code $0}, {@code $1}, &hellip;; not {@code null}
     * @param captures
     *            the values to capture; each must be a type supported as a
     *            parameter to {@link Element#executeJs(String, Object...)}
     * @return a new {@code JsFunction} instance
     * @see JsSnippets#of(Class)
     * @throws IllegalArgumentException
     *             if any capture has a type that cannot be sent to the client
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, unless the string is declared in an
     *             interface marked with
     *             {@link com.vaadin.flow.js.JsStringFallback}
     */
    public static JsFunction of(String body, @Nullable Object... captures) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(captures, "captures");
        JsCall fallback = JsStringFallbacks.findDeclaredFunction(body,
                captures);
        if (fallback != null) {
            // Keeps the body, which withArguments falls back to when the names
            // it is given are not the declared ones
            JsFunction declared = ofDeclaredCall(fallback);
            return new JsFunction(body, fallback, declared.captures,
                    declared.argumentNames);
        }
        ContentSecurityPolicyViolationReporter.reportStringFunction(body,
                captures.length);
        @Nullable
        Object[] copy = captures.clone();
        // Dry-run encode each capture so unsupported types fail fast. Mirrors
        // the validation done by the JavaScriptInvocation constructor for
        // executeJs parameters.
        for (@Nullable
        Object capture : copy) {
            JacksonCodec.encodeWithTypeInfo(capture);
        }
        return new JsFunction(body, null,
                Collections.unmodifiableList(Arrays.asList(copy)),
                Collections.emptyList());
    }

    /**
     * Creates the function that a call of a method of a {@link JsSnippets}
     * interface declares, which the build collects into the bundle.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     * Application code should not call this method. Instead, obtain the
     * function by calling the relevant method on the implementation returned by
     * {@link JsSnippets#of(Class)}.
     *
     * @param call
     *            the call of a method that returns a function, not
     *            <code>null</code>
     * @return a new {@code JsFunction} instance
     * @throws IllegalArgumentException
     *             if the called method does not declare a {@link JsSnippet}
     * @throws RuntimeException
     *             if any argument of the call cannot be encoded to be sent to
     *             the client
     * @since 25.4
     */
    public static JsFunction ofDeclaredCall(JsCall call) {
        Objects.requireNonNull(call, "call");
        // Fail fast at the call that captures an unsupported value, as of does
        call.encodeSnippetCaptures();
        List<Object> captures = call.flattenArguments();
        return new JsFunction(null, call, captures,
                call.getFunctionParameterNames());
    }

    /**
     * Creates a function of the bundle that the build generates without a
     * {@link JsSnippets} method declaring it, such as the initializer of a
     * {@link com.vaadin.flow.js.JsConnectorModule connector}. The client calls
     * the function registered under the identifier with the captures, and calls
     * what that returns, as for a function a snippet declares.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param functionId
     *            the identifier the bundle registers the function under, not
     *            <code>null</code>
     * @param captures
     *            the values to capture, not <code>null</code>
     * @return a new {@code JsFunction} instance
     * @throws IllegalArgumentException
     *             if any capture has a type that cannot be sent to the client
     */
    public static JsFunction ofBundledFunction(String functionId,
            @Nullable Object... captures) {
        Objects.requireNonNull(functionId, "functionId");
        Objects.requireNonNull(captures, "captures");
        @Nullable
        Object[] copy = captures.clone();
        for (@Nullable
        Object capture : copy) {
            JacksonCodec.encodeWithTypeInfo(capture);
        }
        return new JsFunction(null, null, functionId,
                Collections.unmodifiableList(Arrays.asList(copy)),
                Collections.emptyList());
    }

    /**
     * Gets the call of a {@link JsSnippets} method that declared this function,
     * which names the function of the bundle it runs.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @return the declaring call, or <code>null</code> for a function created
     *         from a body with {@link #of(String, Object...)}
     * @since 25.4
     */
    public @Nullable JsCall getDeclaredCall() {
        return declaredCall;
    }

    /**
     * Gets the JSON that Jackson writes for this function, such as in the JSON
     * text of a tree that holds it: the function as the client gets it. Not the
     * properties of the function, since a declared function has no body to
     * read.
     *
     * @return the function as the client gets it
     */
    @JsonValue
    private JsonNode toJson() {
        return JacksonCodec.encodeWithTypeInfo(this);
    }

    /**
     * Returns a copy of this function that declares the given names as
     * positional runtime arguments. The materialised function accepts these
     * arguments at call time, and the body references them by name.
     * <p>
     * Example:
     *
     * <pre>
     * JsFunction alerter = JsFunction.of("alert(message);")
     *         .withArguments("message");
     * element.executeJs("$0('Hello')", alerter);
     * </pre>
     *
     * @param argumentNames
     *            the names of runtime arguments, in positional order; each must
     *            be a valid JavaScript identifier
     * @return a new {@code JsFunction} with the given argument names
     * @throws IllegalStateException
     *             if argument names have already been set on this instance, or
     *             if this function is declared by a {@link JsSnippets}
     *             interface, which declares its arguments with
     *             {@link JsFunctionParameterNames}
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} Content
     *             Security Policy mode, if {@link #of(String, Object...)} used
     *             a function declared in an interface marked with
     *             {@link com.vaadin.flow.js.JsStringFallback} that does not
     *             declare the same names with {@link JsFunctionParameterNames}
     */
    public JsFunction withArguments(String... argumentNames) {
        if (declaredCall != null && body != null) {
            // Created by of from a string that a @JsStringFallback interface
            // declares, which declares the names the function is called with
            List<String> names = List.of(argumentNames);
            if (names.equals(this.argumentNames)) {
                return this;
            }
            ContentSecurityPolicyViolationReporter.reportStringFunction(body,
                    captures.size(), names);
            return new JsFunction(body, null, captures, names);
        }
        if (declaredCall != null || bundledFunctionId != null) {
            throw new IllegalStateException(
                    "The arguments of a function declared by a JsSnippets"
                            + " interface are declared with @JsFunctionParameterNames,"
                            + " as they are part of the JavaScript in the bundle");
        }
        if (!this.argumentNames.isEmpty()) {
            throw new IllegalStateException(
                    "withArguments has already been called on this JsFunction");
        }
        return new JsFunction(body, null, captures, List.of(argumentNames));
    }

    /**
     * The JavaScript function body.
     *
     * @return the body string
     * @throws IllegalStateException
     *             if this function is declared by a {@link JsSnippets}
     *             interface, whose JavaScript is in the bundle rather than in
     *             the function, and was not created with
     *             {@link #of(String, Object...)}
     */
    public String getBody() {
        if (body == null) {
            throw new IllegalStateException(
                    "A function declared by a JsSnippets interface has no"
                            + " body, as its JavaScript is in the bundle");
        }
        return body;
    }

    /**
     * The captured values, in declaration order. For a function declared by a
     * {@link JsSnippets} interface, these are the arguments of the call that
     * declared it.
     *
     * @return an unmodifiable list of captures
     */
    public List<@Nullable Object> getCaptures() {
        return captures;
    }

    /**
     * The names of the runtime arguments declared via
     * {@link #withArguments(String...)}, or with
     * {@link JsFunctionParameterNames} for a function declared by a
     * {@link JsSnippets} interface, in positional order.
     *
     * @return an unmodifiable list of argument names; empty if none were
     *         declared
     */
    public List<String> getArgumentNames() {
        return argumentNames;
    }

    /**
     * Checks whether the given object is a function that runs the same
     * JavaScript with the same captures: the same function of the bundle, or
     * the same body, together with the same argument names and captures. A
     * captured array is compared by its current contents.
     *
     * @param obj
     *            the object to compare with
     * @return <code>true</code> if the object is an equal function
     * @since 25.4
     */
    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) {
            return true;
        }
        return obj instanceof JsFunction other
                && Objects.equals(body, other.body)
                && Objects.equals(getFunctionId(), other.getFunctionId())
                && argumentNames.equals(other.argumentNames)
                && Arrays.deepEquals(captures.toArray(),
                        other.captures.toArray());
    }

    @Override
    public int hashCode() {
        return Objects.hash(body, getFunctionId(), argumentNames,
                Arrays.deepHashCode(captures.toArray()));
    }

    /**
     * Gets the identifier of the function of the bundle that this function
     * runs, which the client is sent with the captures instead of a body.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @return the identifier, or <code>null</code> for a function created from
     *         a body with {@link #of(String, Object...)}
     */
    public @Nullable String getFunctionId() {
        return declaredCall == null ? bundledFunctionId
                : declaredCall.getFunctionId();
    }

    /*
     * A function can be kept in the session by an initializer or a call that
     * waits. The captures are written so that a JSON capture keeps the Java
     * objects that server code put into it, such as a declared snippet. The
     * function itself keeps its default form, so that an object that the
     * captures refer back to, such as the component of a captured element, gets
     * this same function back.
     */

    @Serial
    private void writeObject(ObjectOutputStream out) throws IOException {
        out.defaultWriteObject();
        out.writeObject(JacksonCodec.toSerializableArguments(captures));
    }

    @Serial
    private void readObject(ObjectInputStream in)
            throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        if (!(in.readObject() instanceof List<?> written)) {
            throw new InvalidObjectException("The captures are missing");
        }
        captures = Collections.unmodifiableList(
                JacksonCodec.fromSerializableArguments(written));
    }
}
