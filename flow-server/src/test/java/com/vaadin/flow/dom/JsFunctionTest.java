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

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.SerializationUtils;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsFunctionTest {

    public static class Unencodable {
        public String getValue() {
            throw new UnsupportedOperationException("Not for the client");
        }
    }

    @JsDefinition
    interface LoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);

        @JsExpression("console.log($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createAnyLogger(Object prefix);

        @JsExpression("console.log($0);")
        JsFunction createPrefixLogger(String prefix);

        @JsExpression("console.log($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createTaggedLogger(String[] tags);
    }

    @JsDefinition
    interface OtherLoggerJs extends JsSnippets {
        @JsExpression("console.info($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    interface ConsoleJs extends JsInvokers {
        @JsExpression("console.log($0);")
        void log(String message);
    }

    @Test
    void ofDeclaredCall_callThatRunsJavaScript_throws() {
        // A call of a method that runs JavaScript names no function of the
        // snippet registry, so it can not become the value of a function
        JsCall call = new JsCall(ConsoleJs.class, "log", List.of("Hello"));

        assertThrows(IllegalArgumentException.class,
                () -> JsFunction.ofDeclaredCall(call));
    }

    @Test
    void withArguments_alreadySet_throws() {
        JsFunction fn = JsFunction.of("return a;").withArguments("a");
        assertThrows(IllegalStateException.class, () -> fn.withArguments("b"));
    }

    @Test
    void declaredFunction_hasNoBodyAndTakesNoFurtherArguments() {
        JsFunction fn = JsSnippets.of(LoggerJs.class).createLogger("Greeting:");

        assertThrows(IllegalStateException.class, fn::getBody,
                "the JavaScript is in the bundle rather than in the function");
        assertThrows(IllegalStateException.class,
                () -> fn.withArguments("other"),
                "the arguments are part of the JavaScript in the bundle");
        assertEquals(List.of("value"), fn.getArgumentNames());
        assertEquals(List.of(),
                JsSnippets.of(LoggerJs.class).createPrefixLogger("Greeting:")
                        .getArgumentNames(),
                "a function without @JsFunctionParameterNames declares no names");
    }

    @Test
    void declaredFunction_captureTheClientCanNotReceive_throwsWhenDeclared() {
        // Either kind of function encodes its captures when it is created, so
        // the failure points at the application code that passed the value
        // rather than at the response that would have sent it later
        LoggerJs logger = JsSnippets.of(LoggerJs.class);
        Unencodable capture = new Unencodable();

        assertThrows(RuntimeException.class,
                () -> logger.createAnyLogger(capture),
                "a declared function should refuse the capture when declared");
        assertThrows(RuntimeException.class,
                () -> JsFunction.of("console.log($0);", capture),
                "a function with a body should refuse the capture when created");
    }

    @Test
    void equals_sameJavaScriptAndCaptures_comparedByContent() {
        LoggerJs logger = JsSnippets.of(LoggerJs.class);
        JsFunction tagged = logger.createTaggedLogger(new String[] { "a" });

        assertEquals(tagged, logger.createTaggedLogger(new String[] { "a" }));
        assertEquals(tagged.hashCode(),
                logger.createTaggedLogger(new String[] { "a" }).hashCode());
        assertEquals(JsFunction.of("return $0;", JsFunction.of("return 1;")),
                JsFunction.of("return $0;", JsFunction.of("return 1;")));

        assertNotEquals(tagged,
                logger.createTaggedLogger(new String[] { "b" }));
        // The same JavaScript declared by another method is the same
        // function of the bundle
        assertEquals(logger.createLogger("Greeting:"),
                logger.createAnyLogger("Greeting:"));
        assertNotEquals(
                JsSnippets.of(OtherLoggerJs.class).createLogger("Greeting:"),
                logger.createLogger("Greeting:"));
        assertNotEquals(JsFunction.of("return a;"), JsFunction.of("return b;"));
        assertNotEquals(JsFunction.of("return a;"),
                JsFunction.of("return a;").withArguments("a"));
    }

    @Test
    void serialize_snippetInJsonCapture_sentAsFunctionAfterSerialization() {
        // An initializer keeps its function for as long as it is registered,
        // and runs it again on each attach, also after the session was
        // serialized
        ObjectNode options = JacksonUtils.createObjectNode();
        options.putPOJO("formatter",
                JsSnippets.of(LoggerJs.class).createPrefixLogger("Value:"));
        JsFunction fn = JsFunction.of("this.options = $0;", options);

        JsFunction copy = SerializationUtils.roundtrip(fn);

        JsonNode sent = JacksonCodec.encodeWithTypeInfo(copy);
        assertEquals(JacksonCodec.encodeWithTypeInfo(fn), sent);
        assertTrue(sent.get("@v-fn").get("captures").get(0).get("formatter")
                .has("@v-fn"));
    }

    @Test
    void toString_treeWithFunctions_writesFunctionsAsSent() {
        // A declared function has no body to read, so the JSON text of a tree
        // that holds one, such as in a log message, can not be built from its
        // properties
        JsFunction declared = JsSnippets.of(LoggerJs.class)
                .createPrefixLogger("Value:");
        JsFunction withBody = JsFunction.of("return $0;", "a");
        ObjectNode options = JacksonUtils.createObjectNode();
        options.putPOJO("declared", declared);
        options.putPOJO("withBody", withBody);

        assertEquals(
                "{\"declared\":" + JacksonCodec.encodeWithTypeInfo(declared)
                        + ",\"withBody\":"
                        + JacksonCodec.encodeWithTypeInfo(withBody) + "}",
                options.toString());
    }

    @Test
    void serialize_arrayCapture_staysTheArrayOfTheCaller() {
        // A captured array is sent with its current contents, so it stays the
        // array that the caller holds and may change later
        Object[] values = { "a" };
        JsFunction fn = JsFunction.of("return $0;", (Object) values);

        ArrayList<Object> copies = SerializationUtils
                .roundtrip(new ArrayList<>(List.of(values, fn)));

        assertSame(copies.get(0),
                ((JsFunction) copies.get(1)).getCaptures().get(0));
    }

    @Tag("div")
    public static class FunctionHolder extends Component {
        JsFunction function;
    }

    @Test
    void serialize_captureReferringBackToFunction_restoresSameFunction() {
        FunctionHolder holder = new FunctionHolder();
        holder.function = JsFunction.of("return $0;", holder.getElement());

        JsFunction copy = SerializationUtils.roundtrip(holder.function);

        // The captured element leads back to the function through its component
        Element element = (Element) copy.getCaptures().get(0);
        FunctionHolder restored = (FunctionHolder) element.getComponent()
                .orElseThrow();
        assertSame(copy, restored.function);
    }
}
