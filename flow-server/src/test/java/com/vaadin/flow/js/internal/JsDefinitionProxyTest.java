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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.apache.commons.lang3.SerializationUtils;
import org.jspecify.annotations.NullUnmarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.JavaScriptResult;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.component.page.PendingJavaScriptResult.JavaScriptException;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

// The assertions read exception messages and results that the code under
// test always provides
@NullUnmarked
class JsDefinitionProxyTest {

    @JsDefinition
    interface GreeterJs extends JsInvokers {
        @JsExpression("window.alert($0)")
        void showGreeting(String greeting);

        @JsExpression("return this.value;")
        PendingJavaScriptResult readValue();
    }

    public record Person(String name, int age) implements Serializable {
    }

    @JsDefinition
    interface TypedJs extends JsInvokers {
        @JsExpression("return 42;")
        JavaScriptResult<Integer> readAnswer();

        @JsExpression("return [{name: 'Ada', age: 36}];")
        JavaScriptResult<List<Person>> readPeople();

        @JsExpression("return this.dataset;")
        JavaScriptResult<JsonNode> readJson();
    }

    interface ValueJs<T> extends Serializable {
        @JsExpression("return this.value;")
        JavaScriptResult<T> readValue();
    }

    interface ListJs<T> extends ValueJs<List<T>> {
    }

    interface ArrayJs<T> extends ValueJs<T[]> {
    }

    @JsDefinition
    interface CounterJs extends JsInvokers, ValueJs<Integer> {
    }

    @JsDefinition
    interface NumbersJs extends JsInvokers, ListJs<Integer> {
    }

    @JsDefinition
    interface IntsJs extends JsInvokers, ArrayJs<Integer> {
    }

    @SuppressWarnings("rawtypes")
    @JsDefinition
    interface RawValueJs extends JsInvokers, ValueJs {
    }

    @JsDefinition
    interface StillGenericJs<T> extends JsInvokers, ValueJs<T> {
    }

    interface UnusedVariableJs<U> extends ValueJs<Integer> {
    }

    @SuppressWarnings("rawtypes")
    @JsDefinition
    interface RawUnusedVariableJs extends JsInvokers, UnusedVariableJs {
    }

    @JsDefinition
    interface UntypedJs<T> extends JsInvokers {
        @SuppressWarnings("rawtypes")
        @JsExpression("return 1;")
        JavaScriptResult readRaw();

        @JsExpression("return 1;")
        JavaScriptResult<?> readWildcard();

        @JsExpression("return [1];")
        JavaScriptResult<List<T>> readVariable();
    }

    // Does not extend JsInvokers, so a method without @JsExpression declares
    // nothing even when a definition mixes it in
    interface UndeclaredMixin {
        void undeclared();
    }

    @JsDefinition
    interface UndeclaredJs extends JsInvokers, UndeclaredMixin {
    }

    @JsDefinition
    interface UndeclaredSnippetsJs extends JsSnippets {
        JsFunction undeclared();
    }

    // Calls the method of the same name on the element
    @JsDefinition
    interface ShorthandJs extends JsInvokers {
        void showPopover(String source);

        PendingJavaScriptResult checkVisibility(String... options);
    }

    @JsDefinition
    @JsStringFallback
    interface ShorthandFallbacks extends JsInvokers {
        void focus();
    }

    @JsDefinition
    interface UnsupportedJs extends JsInvokers {
        @JsExpression("return this.value;")
        String readValue();
    }

    @JsDefinition
    interface ComposingJs extends JsInvokers {
        @JsExpression("this.method()")
        void method();

        default void twice() {
            method();
            method();
        }
    }

    @JsDefinition
    interface HelpingJs extends JsInvokers {
        @JsExpression("this.method()")
        void method();

        static String name() {
            return "HelpingJs";
        }
    }

    @JsDefinition
    interface LoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);

        @JsExpression("return (value) => console.log($0, value);")
        JsSnippet createSnippet(String prefix);
    }

    @JsFunctionParameterNames({ "html", "item" })
    interface TemplateSnippet extends JsSnippet {
        // Allowed, as it is not something the snippet has to implement
        static String describe() {
            return "template";
        }
    }

    @JsDefinition
    interface TemplateJs extends JsSnippets {
        @JsExpression("return html`<b>${$0}: ${item.name}</b>`;")
        TemplateSnippet label(String prefix);

        @JsExpression("return html`${$0}`;")
        TemplateSnippet echo(Object value);

        @JsExpression("return html`${$0.join(' ')}`;")
        TemplateSnippet join(String... parts);
    }

    @JsDefinition
    interface OtherTemplateJs extends JsSnippets {
        @JsExpression("return html`<i>${$0}: ${item.name}</i>`;")
        TemplateSnippet label(String prefix);
    }

    interface ActionSnippet extends JsSnippet {
        void run();

        default void runTwice() {
            run();
            run();
        }
    }

    @JsDefinition
    interface ActionJs extends JsSnippets {
        @JsExpression("console.log('run');")
        ActionSnippet createAction();
    }

    @JsDefinition
    interface EventJs extends JsSnippets {
        @JsExpression("return event.key === $0;")
        DomEventFilter isKey(String key);

        @JsExpression("return element.getAttribute($0);")
        DomEventData<String> attribute(String name);

        @JsExpression("return event.detail === $0;")
        DomEventFilter isDetail(Object detail);

        @JsExpression("return $0;")
        DomEventData<Object> echo(Object value);
    }

    /**
     * A bean that cannot be encoded since it refers to itself.
     */
    public static class SelfReference {
        public SelfReference getSelf() {
            return this;
        }
    }

    @JsDefinition
    interface FunctionParameterNamesInvalidNameJs extends JsSnippets {
        @JsExpression("console.log(value);")
        @JsFunctionParameterNames("not-a-name")
        JsFunction createLogger();
    }

    @JsDefinition
    interface SnippetAmongCallsJs extends JsInvokers {
        @JsExpression("console.log(value);")
        JsFunction createLogger();
    }

    static class GreeterDouble implements JsInvokers {
    }

    // Only an interface can be implemented by a proxy
    @JsDefinition
    static class AnnotatedDouble implements JsInvokers {
    }

    @JsDefinition
    interface BothKindsJs extends JsInvokers, JsSnippets {
        @JsExpression("console.log($0);")
        void log(String message);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js")
    interface ModuleAndElementJs extends JsModuleInvokers, JsInvokers {
        void refresh();
    }

    // Not found by the build, so its JavaScript would not be in the bundle
    interface UnannotatedJs extends JsInvokers {
        @JsExpression("console.log($0);")
        void log(String message);
    }

    @JsFunctionParameterNames("value")
    @JsDefinition
    interface FunctionParameterNamesOnDefinitionJs extends JsSnippets {
        @JsExpression("console.log(value);")
        JsFunction createLogger();
    }

    @JsDefinition
    interface MixedJs extends JsSnippets {
        @JsExpression("console.log($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);

        @JsExpression("console.log($0);")
        void log(String message);
    }

    @JsDefinition
    interface FunctionParameterNamesWhenRunJs extends JsInvokers {
        @JsExpression("console.log(value);")
        @JsFunctionParameterNames("value")
        void log();
    }

    @JsDefinition
    interface SnippetWithExecutionContextJs extends JsSnippets {
        @JsExpression("console.log($executionContext);")
        @JsWithExecutionContext
        JsFunction createLogger();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", defaultExport = "grid")
    @JsDefinitionImport(from = "./grid.js", namespace = "gridModule", exports = {
            "init", "refresh" })
    @JsDefinitionImport(from = "@vaadin/tooltip", exports = "Tooltip")
    interface ImportingJs extends JsInvokers {
        @JsExpression("grid.init(this, Tooltip)")
        void init();
    }

    @JsDefinitionImport(from = "./grid.js", namespace = "inherited")
    interface ImportingParentJs extends JsInvokers {
        @JsExpression("inherited.refresh(this)")
        void refresh();
    }

    @JsDefinition
    interface ImportingChildJs extends ImportingParentJs {
    }

    @JsDefinition
    @JsDefinitionImport(from = "./list.js", namespace = "inherited")
    interface ImportingOtherModuleJs extends JsInvokers {
        @JsExpression("inherited.refresh(this)")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", namespace = "grid")
    interface ImportingElementMethodJs extends JsInvokers {
        void refresh(String value);
    }

    @JsDefinition
    interface ElementMethodJs extends JsInvokers {
        void refresh(String value);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", namespace = "grid")
    interface ImportOnlyInheritingJs extends ImportingParentJs {
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js")
    interface ImportWithoutNamesOnlyInheritingJs extends ImportingParentJs {
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js")
    interface ImportWithoutNamesJs extends JsInvokers {
        @JsExpression("this.refresh()")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", defaultExport = "this")
    interface ImportOfReservedWordJs extends JsInvokers {
        @JsExpression("this.refresh()")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", exports = "grid-connector")
    interface ImportOfNonIdentifierJs extends JsInvokers {
        @JsExpression("this.refresh()")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", namespace = "$0")
    interface ImportOfArgumentNameJs extends JsInvokers {
        @JsExpression("this.refresh($0)")
        void refresh(String value);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", namespace = "$executionContext")
    interface ImportOfExecutionContextNameJs extends JsInvokers {
        @JsExpression("this.refresh()")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", defaultExport = "grid", namespace = "grid")
    interface ImportOfNameTwiceJs extends JsInvokers {
        @JsExpression("grid.refresh()")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", exports = "refresh")
    @JsDefinitionImport(from = "./list.js", exports = "refresh")
    interface ImportOfNameFromTwoModulesJs extends JsInvokers {
        @JsExpression("refresh()")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", namespace = "grid")
    interface ImportingSnippetsJs extends JsSnippets {
        @JsExpression("grid.refresh()")
        JsFunction refresh();
    }

    @JsDefinition
    interface InheritingImportSnippetsJs
            extends JsSnippets, ImportingSnippetsParentJs {
    }

    @JsDefinitionImport(from = "./grid.js", namespace = "grid")
    interface ImportingSnippetsParentJs {
        @JsExpression("grid.refresh()")
        JsFunction refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js")
    interface SnippetsImportWithoutNamesJs extends JsSnippets {
        @JsExpression("this.refresh()")
        JsFunction refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", exports = "item")
    interface ImportOfSnippetParameterNameJs extends JsSnippets {
        @JsExpression("item.refresh()")
        @JsFunctionParameterNames("item")
        JsFunction refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid-connector.js")
    @JsDefinitionImport(from = "./grid-connector.js", exports = "refresh")
    @JsDefinitionImport(from = "@vaadin/tooltip", exports = "Tooltip")
    interface ConnectorJs extends JsModuleInvokers {
        void initLazy(Element grid);

        @JsExpression("refresh(this, Tooltip)")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid-connector.js", exports = "refresh")
    @JsDefinitionImport(from = "@vaadin/tooltip", exports = "Tooltip")
    interface ElementConnectorJs extends JsInvokers {
        void initLazy(Element grid);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid-connector.js", exports = "refresh")
    interface ModuleWithoutThisJs extends JsModuleInvokers {
        void initLazy(Element grid);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid-connector.js")
    @JsDefinitionImport(from = "./list-connector.js")
    interface ModuleWithTwoThisJs extends JsModuleInvokers {
        void initLazy(Element grid);
    }

    @JsDefinition
    @JsStringFallback
    @JsDefinitionImport(from = "./grid.js", namespace = "grid")
    interface ImportingFallbacks extends JsInvokers {
        @JsExpression("grid.refresh()")
        void refresh();
    }

    // Only extended, and without the import of the module it calls
    interface ModuleParentWithoutThisJs extends JsModuleInvokers {
        void initLazy(Element grid);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid-connector.js")
    interface ModuleChildOfParentWithoutThisJs
            extends ModuleParentWithoutThisJs {
        void refresh();
    }

    // Only extended, with the import of the module its methods call
    @JsDefinitionImport(from = "./list-connector.js")
    interface ModuleParentJs extends JsModuleInvokers {
        void initLazy(Element grid);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid-connector.js")
    interface ModuleChildJs extends ModuleParentJs {
        void refresh();
    }

    // Repeats the import of the parent, but declares no method to give it to
    @JsDefinition
    @JsDefinitionImport(from = "./list-connector.js")
    interface ModuleOnlyInheritingJs extends ModuleParentJs {
    }

    @JsDefinition
    @JsStringFallback
    @JsDefinitionImport(from = "./grid-connector.js")
    interface ModuleFallbacksJs extends JsModuleInvokers {
        @JsExpression("this.initLazy($0)")
        void initLazy(Element grid);
    }

    private final List<JsCall> calls = new ArrayList<>();

    private final RecordingResult result = new RecordingResult();

    /** A pending result that keeps its handlers for a test to complete. */
    private static class RecordingResult implements PendingJavaScriptResult {
        private final List<SerializableConsumer<JsonNode>> resultHandlers = new ArrayList<>();
        private final List<SerializableConsumer<String>> errorHandlers = new ArrayList<>();

        @Override
        public boolean cancelExecution() {
            return false;
        }

        @Override
        public boolean isSentToBrowser() {
            return false;
        }

        @Override
        public void then(SerializableConsumer<JsonNode> resultHandler,
                SerializableConsumer<String> errorHandler) {
            resultHandlers.add(resultHandler);
            if (errorHandler != null) {
                errorHandlers.add(errorHandler);
            }
        }

        private void complete(String json) {
            JsonNode value = JacksonUtils.getMapper().readTree(json);
            resultHandlers.forEach(handler -> handler.accept(value));
        }

        private void fail(String message) {
            errorHandlers.forEach(handler -> handler.accept(message));
        }
    }

    // Raw, so that a type the signature refuses can still reach the check
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private <T> T proxy(Class<T> definitionType) {
        return (T) JsDefinitionProxy.create((Class) definitionType,
                JsDefinitionProxy.Role.ELEMENT, call -> {
                    calls.add(call);
                    return result;
                });
    }

    @Test
    void create_callOfADeclaredMethod_runsItAsACall() {
        GreeterJs greeter = proxy(GreeterJs.class);

        greeter.showGreeting("Hello");

        assertEquals(List.of(
                new JsCall(GreeterJs.class, "showGreeting", List.of("Hello"))),
                calls);
        assertNotNull(greeter.toString(),
                "the implementation should answer the methods of Object");
    }

    @Test
    void create_callOfAPackagePrivateDefinition_runsOnAnImplementation() {
        // A driver of the client side in the package of the definition, such
        // as a tester, replays the call on its own implementation. The case
        // has to stay outside the package of JsCall, which can access a
        // package-private definition of its own package without the fix.
        proxy(GreeterJs.class).showGreeting("Hello");
        List<String> greetings = new ArrayList<>();
        GreeterJs implementation = new GreeterJs() {
            @Override
            public void showGreeting(String greeting) {
                greetings.add(greeting);
            }

            @Override
            public PendingJavaScriptResult readValue() {
                throw new UnsupportedOperationException();
            }
        };

        calls.get(0).invokeOn(implementation);

        assertEquals(List.of("Hello"), greetings);
    }

    @Test
    void create_methodDeclaringAResult_answersWithWhatRanIt() {
        assertSame(result, proxy(GreeterJs.class).readValue(),
                "a method that declares a result answers with the pending one");
        assertSame(result, proxy(TypedJs.class).readJson(),
                "the pending result already is a result of JSON");
    }

    @Test
    void create_methodDeclaringATypedResult_convertsTheValue() {
        List<Person> people = new ArrayList<>();
        JavaScriptResult<List<Person>> typed = proxy(TypedJs.class)
                .readPeople();
        assertTrue(result.resultHandlers.isEmpty(),
                "a result nobody reads should not be sent back");

        typed.then(people::addAll);
        result.complete("[{\"name\":\"Ada\",\"age\":36}]");

        assertEquals(List.of(new Person("Ada", 36)), people);
    }

    @Test
    void create_methodDeclaringATypedResult_completesTheFutureWithTheValue() {
        CompletableFuture<Integer> answer = proxy(TypedJs.class).readAnswer()
                .toCompletableFuture();

        result.complete("42");

        assertEquals(42, answer.getNow(null));
    }

    @Test
    void create_methodDeclaringATypedResult_failsTheFutureWithTheError() {
        CompletableFuture<Integer> answer = proxy(TypedJs.class).readAnswer()
                .toCompletableFuture();

        result.fail("not thinking");

        CompletionException exception = assertThrows(CompletionException.class,
                () -> answer.getNow(null));
        assertInstanceOf(JavaScriptException.class, exception.getCause());
        assertEquals("not thinking", exception.getCause().getMessage());
    }

    @Test
    void create_valueThatCanNotBeConverted_failsWithTheConversionError() {
        List<String> errors = new ArrayList<>();
        JavaScriptResult<Integer> answer = proxy(TypedJs.class).readAnswer();
        answer.then(value -> errors.add("converted " + value), errors::add);
        CompletableFuture<Integer> future = answer.toCompletableFuture();

        result.complete("\"forty-two\"");

        assertEquals(1, errors.size());
        assertTrue(errors.get(0).contains("Integer"), errors.get(0));
        CompletionException exception = assertThrows(CompletionException.class,
                () -> future.getNow(null));
        JavaScriptException javaScriptException = assertInstanceOf(
                JavaScriptException.class, exception.getCause());
        assertInstanceOf(IllegalArgumentException.class,
                javaScriptException.getCause());
    }

    @Test
    void create_valueThatCanNotBeConvertedWithoutAnErrorHandler_runsLaterHandlers() {
        JavaScriptResult<Integer> answer = proxy(TypedJs.class).readAnswer();
        answer.then(value -> {
        });
        CompletableFuture<Integer> future = answer.toCompletableFuture();

        result.complete("\"forty-two\"");

        assertThrows(CompletionException.class, () -> future.getNow(null));
    }

    @Test
    void create_typedResultFromAGenericInterface_convertsToTheBoundType() {
        List<Integer> counts = new ArrayList<>();
        proxy(CounterJs.class).readValue().then(counts::add);
        result.complete("7");
        assertEquals(List.of(7), counts);

        result.resultHandlers.clear();
        List<Integer> numbers = new ArrayList<>();
        proxy(NumbersJs.class).readValue().then(numbers::addAll);
        result.complete("[4, 2]");
        assertEquals(List.of(4, 2), numbers);

        result.resultHandlers.clear();
        List<Integer> ints = new ArrayList<>();
        proxy(IntsJs.class).readValue()
                .then(array -> ints.addAll(List.of(array)));
        result.complete("[4, 2]");
        assertEquals(List.of(4, 2), ints);
    }

    @Test
    void create_methodDeclaringATypedResult_isSerializable() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(proxy(TypedJs.class).readPeople());
        }
        try (ObjectInputStream in = new ObjectInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))) {
            assertInstanceOf(JavaScriptResult.class, in.readObject());
        }
    }

    @Test
    void create_typedResultWithoutAHandler_throws() {
        JavaScriptResult<Integer> answer = proxy(TypedJs.class).readAnswer();

        assertThrows(IllegalArgumentException.class, () -> answer.then(null));
    }

    @JsDefinition
    interface OptionalStringJs extends JsInvokers {
        @JsExpression("window.alert($0)")
        void showGreeting(@OptionalElement String greeting);
    }

    @JsDefinition
    interface OptionalSnippetJs extends JsSnippets {
        @OptionalElement
        @JsExpression("return 1")
        JsFunction one();
    }

    @Test
    void checkDefinition_optionalElementWhereItHoldsNothing_throws() {
        String onString = assertThrows(IllegalArgumentException.class,
                () -> JsDefinitionProxy.checkDefinition(OptionalStringJs.class))
                .getMessage();
        assertTrue(onString.contains("showGreeting")
                && onString.contains("parameter 0"), onString);

        String onSnippet = assertThrows(IllegalArgumentException.class,
                () -> JsDefinitionProxy
                        .checkDefinition(OptionalSnippetJs.class))
                .getMessage();
        assertTrue(onSnippet.contains("one")
                && onSnippet.contains("@OptionalElement"), onSnippet);
    }

    @Test
    void create_typedResultWithoutAConcreteType_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> proxy(UntypedJs.class));

        String message = exception.getMessage();
        assertTrue(
                message.contains("readRaw") && message.contains("readWildcard")
                        && message.contains("readVariable"),
                "the message should name every method: " + message);
        assertTrue(message.contains("PendingJavaScriptResult"),
                "the message should say what to declare instead: " + message);
        for (Class<?> unbound : List.of(RawValueJs.class, StillGenericJs.class,
                RawUnusedVariableJs.class)) {
            String unboundMessage = assertThrows(IllegalArgumentException.class,
                    () -> proxy(unbound)).getMessage();
            assertTrue(unboundMessage.contains("readValue"),
                    unbound.getSimpleName()
                            + " leaves the type variable unbound: "
                            + unboundMessage);
        }
    }

    @Test
    void create_notAnInterface_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> proxy(JsDefinitionProxyTest.class),
                "only an interface can declare JavaScript methods");
    }

    @Test
    void create_interfaceExtendingNeitherMarker_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> proxy(Serializable.class),
                "an interface the build does not collect should be refused");

        assertTrue(exception.getMessage().contains("none of"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("JsInvokers"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("JsModuleInvokers"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("JsSnippets"),
                exception.getMessage());
    }

    @Test
    void checkDefinition_snippetAmongJavaScriptToRun_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .checkDefinition(SnippetAmongCallsJs.class));

        assertTrue(exception.getMessage().contains("createLogger"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("JsInvokers"),
                exception.getMessage());
    }

    @Test
    void create_interfaceWithoutJsDefinition_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> proxy(UnannotatedJs.class),
                "an interface the build does not find should be refused");

        assertTrue(exception.getMessage().contains("UnannotatedJs"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("@JsDefinition"),
                exception.getMessage());
    }

    @Test
    void isDefinition_onlyAnnotatedInterfaces() {
        assertTrue(JsDefinitionProxy.isDefinition(GreeterJs.class));
        assertTrue(JsDefinitionProxy.isDefinition(LoggerJs.class));
        assertFalse(JsDefinitionProxy.isDefinition(UnannotatedJs.class));
        assertFalse(JsDefinitionProxy.isDefinition(JsInvokers.class));
        assertFalse(JsDefinitionProxy.isDefinition(JsSnippets.class));
        assertFalse(JsDefinitionProxy.isDefinition(GreeterDouble.class));
        assertFalse(JsDefinitionProxy.isDefinition(AnnotatedDouble.class));
        assertFalse(JsDefinitionProxy.isDefinition(Serializable.class));
    }

    @ParameterizedTest
    @ValueSource(classes = { BothKindsJs.class, ModuleAndElementJs.class })
    void checkDefinition_interfaceExtendingTwoMarkers_throws(
            Class<?> definition) {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsDefinitionProxy.checkDefinition(definition));

        assertTrue(exception.getMessage().contains(definition.getName()),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("more than one marker"),
                exception.getMessage());
    }

    @Test
    void checkDefinition_moduleInvokersWithStringFallback_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .checkDefinition(ModuleFallbacksJs.class));

        // The combination is refused, not the import that binds this
        assertTrue(exception.getMessage().contains(
                "extends JsModuleInvokers and is annotated with @JsStringFallback"),
                exception.getMessage());
        assertFalse(exception.getMessage().contains("@JsDefinitionImport"),
                exception.getMessage());
    }

    @JsDefinition
    @JsConnectorModule("./connector.js")
    interface ConnectorSnippetsJs extends JsSnippets {
        @JsExpression("return 1;")
        JsFunction one();
    }

    @JsDefinition
    @JsConnectorModule(" ")
    interface ConnectorWithoutModuleJs extends JsInvokers {
        void doSomething();
    }

    @JsDefinition
    @JsConnectorModule(value = "./connector.js", name = "")
    interface ConnectorWithoutNameJs extends JsInvokers {
        void doSomething();
    }

    static Stream<Arguments> connectorModulesThatCanNotWork() {
        return Stream.of(
                Arguments.of(ConnectorSnippetsJs.class,
                        "only to an interface that extends JsInvokers"),
                Arguments.of(ConnectorWithoutModuleJs.class,
                        "without a module"),
                Arguments.of(ConnectorWithoutNameJs.class,
                        "with an empty name"));
    }

    @ParameterizedTest
    @MethodSource("connectorModulesThatCanNotWork")
    void checkDefinition_connectorModuleThatCanNotWork_throws(Class<?> type,
            String reason) {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsDefinitionProxy.checkDefinition(type));

        assertTrue(exception.getMessage().contains(type.getName()),
                exception.getMessage());
        assertTrue(exception.getMessage().contains(reason),
                exception.getMessage());
    }

    @JsDefinition
    @JsStringFallback
    interface BundledFallbacksJs extends JsInvokers {
        @JsExpression(value = "this.hidden = !VITE_ENABLED", requiresBundle = true)
        void hide();
    }

    interface BundledParent extends JsInvokers {
        @JsExpression(value = "this.hidden = !VITE_ENABLED", requiresBundle = true)
        void hide();
    }

    @JsDefinition
    @JsStringFallback
    interface InheritingFallbacksJs extends BundledParent {
    }

    @Test
    void checkDefinition_stringFallbackInheritingRequiresBundle_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .checkDefinition(InheritingFallbacksJs.class));

        assertEquals(InheritingFallbacksJs.class.getName()
                + " is annotated with @JsStringFallback, which does not apply"
                + " to a method that requires the bundle, but has hide,"
                + " declared by " + BundledParent.class.getName() + ", with"
                + " @JsExpression(requiresBundle = true). Remove"
                + " requiresBundle, or call the method through an interface"
                + " without @JsStringFallback", exception.getMessage());
    }

    @Test
    void checkDefinition_stringFallbackRequiringTheBundle_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .checkDefinition(BundledFallbacksJs.class));

        assertEquals(BundledFallbacksJs.class.getName()
                + " is annotated with @JsStringFallback, which does not apply"
                + " to a method that requires the bundle, but has hide with"
                + " @JsExpression(requiresBundle = true). Remove"
                + " requiresBundle, or call the method through an interface"
                + " without @JsStringFallback", exception.getMessage());
    }

    @Test
    void create_methodWithoutDeclaredJavaScript_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> proxy(UndeclaredJs.class));

        assertTrue(exception.getMessage().contains("undeclared"),
                "the message should name the method that declares nothing: "
                        + exception.getMessage());
        // A definition that fails the check is not remembered as checked
        assertThrows(IllegalArgumentException.class,
                () -> proxy(UndeclaredJs.class));
    }

    @Test
    void createSnippets_methodWithoutExpression_throws() {
        // Snippets are not called on the element, so there is no shorthand
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .createSnippets(UndeclaredSnippetsJs.class));

        assertTrue(exception.getMessage().contains("undeclared"),
                exception.getMessage());
        assertFalse(exception.getMessage().contains("JsInvokers"),
                "a snippet can only be declared with @JsExpression: "
                        + exception.getMessage());
    }

    @Test
    void create_methodsWithoutExpression_runAsCallsOfTheElementMethod() {
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            ShorthandJs shorthand = JsDefinitionProxy.create(ShorthandJs.class,
                    JsDefinitionProxy.Role.ELEMENT, call -> {
                        calls.add(call);
                        return result;
                    });

            shorthand.showPopover("menu");

            assertEquals(List.of(new JsCall(ShorthandJs.class, "showPopover",
                    List.of("menu"))), calls);
            // Checked against the bundle like any declared JavaScript
            assertEquals(Set.of(
                    JsCall.functionId("return this.showPopover($0);", 1, false),
                    JsCall.functionId("return this.checkVisibility(...$0);", 1,
                            true)),
                    captureCheckedIds(bundleUtils, ShorthandJs.class));
        }
    }

    // Refused on an element for its @OptionalElement method and through the
    // page for its method without @JsExpression
    @JsDefinition
    public interface EitherRoleJs extends JsInvokers {
        @OptionalElement
        @JsExpression("window.alert($0)")
        void alert(String message);

        void showPopover(String source);
    }

    @Test
    void create_testRole_skipsTheChecksOfWhereCallsRun() {
        assertThrows(IllegalArgumentException.class,
                () -> JsDefinitionProxy.create(EitherRoleJs.class,
                        JsDefinitionProxy.Role.ELEMENT, call -> null));
        assertThrows(IllegalArgumentException.class,
                () -> JsDefinitionProxy.create(EitherRoleJs.class,
                        JsDefinitionProxy.Role.PAGE, call -> null));

        EitherRoleJs recorder = JsDefinitionProxy.create(EitherRoleJs.class,
                JsDefinitionProxy.Role.TEST, call -> {
                    calls.add(call);
                    return null;
                });
        recorder.alert("Hello");
        recorder.showPopover("menu");

        assertEquals(List.of(
                new JsCall(EitherRoleJs.class, "alert", List.of("Hello")),
                new JsCall(EitherRoleJs.class, "showPopover", List.of("menu"))),
                calls);
    }

    @Test
    void create_testRole_stillChecksTheDefinition() {
        assertThrows(IllegalArgumentException.class,
                () -> JsDefinitionProxy.create(UnannotatedJs.class,
                        JsDefinitionProxy.Role.TEST, call -> null));
    }

    @Test
    void create_stringFallbackMethodWithoutExpression_throws() {
        // A string is matched by the text of the declared expression
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> proxy(ShorthandFallbacks.class));

        assertTrue(exception.getMessage().contains("focus"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("@JsStringFallback"),
                exception.getMessage());
    }

    @Test
    void create_methodWithAnotherReturnType_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> proxy(UnsupportedJs.class));

        assertTrue(exception.getMessage().contains("readValue"),
                "the message should name the method: "
                        + exception.getMessage());
    }

    @Test
    void create_methodImplementedInJava_throws() {
        // A default method and a static one are both Java on an interface that
        // is about JavaScript, so neither is quietly left aside
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> proxy(ComposingJs.class)).getMessage().contains("twice"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> proxy(HelpingJs.class)).getMessage().contains("name"));
    }

    @Test
    void createSnippets_callOfADeclaredMethod_answersWithTheFunctionItDeclares() {
        LoggerJs logger = JsDefinitionProxy.createSnippets(LoggerJs.class);

        JsFunction function = logger.createLogger("Greeting:");

        assertEquals(
                new JsCall(LoggerJs.class, "createLogger",
                        List.of("Greeting:")),
                function.getDeclaredCall(),
                "the function should name what declared it, for the client to look it up by");
        assertEquals(List.of("Greeting:"), function.getCaptures());
        assertEquals(
                new JsCall(LoggerJs.class, "createSnippet", List.of("Unit")),
                ((JsFunction) logger.createSnippet("Unit")).getDeclaredCall(),
                "a method returning any snippet should answer with a function");
        assertNotNull(logger.toString(),
                "the implementation should answer the methods of Object");
    }

    @Test
    void createSnippets_domEventSnippets_answerWithTheTypeTheyDeclare() {
        EventJs events = JsDefinitionProxy.createSnippets(EventJs.class);

        assertEquals(new JsCall(EventJs.class, "isKey", List.of("Enter")),
                events.isKey("Enter").getDeclaredCall());
        assertEquals(new JsCall(EventJs.class, "attribute", List.of("id")),
                events.attribute("id").getDeclaredCall());
    }

    @Test
    void findDeclaredCall_everySnippetOfAJsSnippetsMethod_answersItsCall() {
        EventJs events = JsDefinitionProxy.createSnippets(EventJs.class);
        LoggerJs loggers = JsDefinitionProxy.createSnippets(LoggerJs.class);
        TemplateJs templates = JsDefinitionProxy
                .createSnippets(TemplateJs.class);

        assertEquals(new JsCall(LoggerJs.class, "createLogger", List.of("A")),
                JsDefinitionProxy.findDeclaredCall(loggers.createLogger("A")));
        assertEquals(new JsCall(EventJs.class, "isKey", List.of("Enter")),
                JsDefinitionProxy.findDeclaredCall(events.isKey("Enter")));
        assertEquals(new JsCall(EventJs.class, "attribute", List.of("id")),
                JsDefinitionProxy.findDeclaredCall(events.attribute("id")));
        assertEquals(new JsCall(TemplateJs.class, "label", List.of("Name")),
                JsDefinitionProxy.findDeclaredCall(templates.label("Name")));
    }

    @Test
    void findDeclaredCall_snippetNotDeclared_answersNull() {
        assertNull(
                JsDefinitionProxy.findDeclaredCall(JsFunction.of("return 1;")));
        assertNull(JsDefinitionProxy.findDeclaredCall(new JsSnippet() {
        }));
    }

    @Test
    void createSnippets_snippetTypeOfTheApplication_answersWithAnImplementationOfIt() {
        TemplateJs templates = JsDefinitionProxy
                .createSnippets(TemplateJs.class);

        TemplateSnippet label = templates.label("Name");

        assertEquals(new JsCall(TemplateJs.class, "label", List.of("Name")),
                JsDefinitionProxy.findDeclaredCall(label),
                "the snippet should name what declared it, for the client to look it up by");
        assertEquals(templates.label("Name"), label);
        assertEquals(templates.label("Name").hashCode(), label.hashCode());
        assertNotEquals(templates.label("Other"), label);
        assertNotEquals(templates.echo("Name"), label);
        assertNotEquals(
                JsDefinitionProxy.createSnippets(OtherTemplateJs.class)
                        .label("Name"),
                label,
                "a method of the same name in another definition declares another function");
        // Including a proxy that is not a snippet, such as the definition
        for (Object other : Arrays.asList(null, JsFunction.of("return 1"),
                templates)) {
            assertNotEquals((Object) label, other,
                    "a snippet should not be equal to " + other);
        }
        assertTrue(label.toString().contains("TemplateSnippet"),
                label.toString());
        assertEquals(label, SerializationUtils.roundtrip(label));
        SelfReference unencodable = new SelfReference();
        assertThrows(RuntimeException.class, () -> templates.echo(unencodable),
                "a capture the client can not receive should fail when declared");
    }

    @Test
    void createSnippets_snippetTypeOfTheApplication_equalWhenArgumentsHaveEqualContents() {
        TemplateJs templates = JsDefinitionProxy
                .createSnippets(TemplateJs.class);

        TemplateSnippet joined = templates.join("a", "b");
        assertEquals(templates.join("a", "b"), joined,
                "trailing arguments should be compared by their contents");
        assertEquals(templates.join("a", "b").hashCode(), joined.hashCode());
        assertNotEquals(templates.join("a", "c"), joined);
        assertEquals(joined, SerializationUtils.roundtrip(joined));

        TemplateSnippet echoed = templates.echo(new String[] { "a" });
        assertEquals(templates.echo(new String[] { "a" }), echoed,
                "an array argument should be compared by its contents");
        assertEquals(templates.echo(new String[] { "a" }).hashCode(),
                echoed.hashCode());
        assertNotEquals(templates.echo(new String[] { "b" }), echoed);
    }

    @Test
    void checkDefinition_snippetTypeOfTheApplicationWithMethods_throws() {
        // Nothing could implement them, as the snippet only exists on the
        // client
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsDefinitionProxy.checkDefinition(ActionJs.class));

        assertTrue(
                exception.getMessage().contains(ActionSnippet.class.getName())
                        && exception.getMessage().contains("run, runTwice"),
                exception.getMessage());
    }

    @Test
    void createSnippets_domEventSnippetCaptureTheClientCanNotReceive_throwsWhenDeclared() {
        EventJs events = JsDefinitionProxy.createSnippets(EventJs.class);
        SelfReference unencodable = new SelfReference();

        assertThrows(RuntimeException.class,
                () -> events.isDetail(unencodable));
        assertThrows(RuntimeException.class, () -> events.echo(unencodable));
    }

    @Test
    void createSnippets_plainCaptures_equalKeysForEqualValues() {
        EventJs events = JsDefinitionProxy.createSnippets(EventJs.class);

        assertEquals(events.echo(42).getSnippetKey(),
                events.echo(42).getSnippetKey());
        assertEquals(events.echo(new BigDecimal("1.5")).getSnippetKey(),
                events.echo(new BigDecimal("1.5")).getSnippetKey());
        // A number that can change later is not a plain value
        AtomicInteger counter = new AtomicInteger(42);
        assertNotEquals(events.echo(counter).getSnippetKey(),
                events.echo(counter).getSnippetKey());
    }

    @Test
    void createSnippets_domEventSnippets_surviveSerialization() {
        EventJs events = JsDefinitionProxy.createSnippets(EventJs.class);
        DomEventFilter filter = events.isKey("Enter");
        DomEventData<String> data = events.attribute("id");
        // An element capture has a random key, which must be kept
        DomEventData<Object> elementData = events.echo(new Element("span"));

        DomEventFilter filterCopy = SerializationUtils.roundtrip(filter);
        DomEventData<String> dataCopy = SerializationUtils.roundtrip(data);
        DomEventData<Object> elementDataCopy = SerializationUtils
                .roundtrip(elementData);

        assertEquals(filter.getDeclaredCall(), filterCopy.getDeclaredCall());
        assertEquals(filter.getSnippetKey(), filterCopy.getSnippetKey());
        assertEquals(ElementListenerMap.getEventDataKey(elementData),
                ElementListenerMap.getEventDataKey(elementDataCopy));
        // Still read by the same key, as the type the method declares
        assertEquals(ElementListenerMap.getEventDataKey(data),
                ElementListenerMap.getEventDataKey(dataCopy));
        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put(ElementListenerMap.getEventDataKey(data), "value");
        assertEquals("value",
                new DomEvent(new Element("div"), "click", eventData)
                        .getEventData(dataCopy));
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void createSnippets_rawInvokersType_throws() {
        // The signature refuses it, so only a raw class gets this far
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .createSnippets((Class) GreeterJs.class));

        assertTrue(exception.getMessage().contains("GreeterJs"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("JsSnippets"),
                exception.getMessage());
    }

    @Test
    void createSnippets_parameterNameAFunctionCanNotDeclare_throws() {
        // When the implementation is handed out, rather than when the snippet
        // is evaluated and the browser reports a syntax error
        assertThrows(IllegalArgumentException.class, () -> JsDefinitionProxy
                .createSnippets(FunctionParameterNamesInvalidNameJs.class));
    }

    @Test
    void checkDefinition_functionParameterNamesOnTheDefinition_throws() {
        // The names would otherwise be ignored, and the expression would fail
        // in the browser on the first call
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsDefinitionProxy.checkDefinition(
                        FunctionParameterNamesOnDefinitionJs.class));

        assertTrue(exception.getMessage().contains("@JsFunctionParameterNames"),
                exception.getMessage());
    }

    @Test
    void checkDefinition_javaScriptToRunAmongSnippets_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsDefinitionProxy.checkDefinition(MixedJs.class));

        assertTrue(exception.getMessage().contains("log"),
                "the message should name the method that does not fit: "
                        + exception.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> JsDefinitionProxy.createSnippets(MixedJs.class));
    }

    @Test
    void create_rawSnippetsType_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> proxy(LoggerJs.class));

        assertTrue(exception.getMessage().contains("LoggerJs"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("JsInvokers"),
                exception.getMessage());
    }

    @Test
    void create_functionParameterNamesOnAMethodRunningJavaScript_throws() {
        // A call runs the expression rather than a function around it, so the
        // names would never be declared
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> proxy(FunctionParameterNamesWhenRunJs.class));

        assertTrue(exception.getMessage().contains("@JsFunctionParameterNames"),
                exception.getMessage());
    }

    @Test
    void createSnippets_executionContextOnASnippet_throws() {
        // Only a call runs against an element with the context beside it, a
        // snippet is evaluated by whatever it is passed to
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .createSnippets(SnippetWithExecutionContextJs.class));

        assertTrue(exception.getMessage().contains("@JsWithExecutionContext"),
                exception.getMessage());
    }

    @Test
    void createAndCreateSnippets_checkEveryFunctionIsBundled()
            throws NoSuchMethodException {
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            JsDefinitionProxy.create(GreeterJs.class,
                    JsDefinitionProxy.Role.ELEMENT, call -> null);
            JsDefinitionProxy.createSnippets(TemplateJs.class);

            assertEquals(
                    Set.of(JsCall.functionId("window.alert($0)", 1, false),
                            JsCall.functionId("return this.value;", 0, false)),
                    captureCheckedIds(bundleUtils, GreeterJs.class));
            assertEquals(
                    Set.of(JsCall.functionId(
                            TemplateJs.class.getMethod("label", String.class)),
                            JsCall.functionId(TemplateJs.class.getMethod("echo",
                                    Object.class)),
                            JsCall.functionId(TemplateJs.class.getMethod("join",
                                    String[].class))),
                    captureCheckedIds(bundleUtils, TemplateJs.class));
        }
    }

    @JsDefinition
    @JsConnectorModule("./connector.js")
    public interface StatusConnectorJs extends JsInvokers {
        void setStatus(String status);
    }

    @ParameterizedTest
    @EnumSource(value = JsDefinitionProxy.Role.class, mode = EnumSource.Mode.EXCLUDE, names = {
            "CONNECTOR", "TEST" })
    void create_connectorOutsideTheConnectorRole_throws(
            JsDefinitionProxy.Role role) {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> JsDefinitionProxy
                        .create(StatusConnectorJs.class, role, call -> null));

        assertTrue(
                exception.getMessage().contains(
                        "Use it through Element.initializeConnector(Class)"),
                exception.getMessage());
    }

    @Test
    void create_connector_checksTheInitializerIsBundled() {
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            JsDefinitionProxy.create(StatusConnectorJs.class,
                    JsDefinitionProxy.Role.CONNECTOR, call -> null);

            assertEquals(
                    Set.of(JsCall.functionId("return this.setStatus($0);", 1,
                            false),
                            JsConnectors.getInitializerFunctionId(
                                    StatusConnectorJs.class.getAnnotation(
                                            JsConnectorModule.class))),
                    captureCheckedIds(bundleUtils, StatusConnectorJs.class));
        }
    }

    @JsDefinition
    @JsStringFallback
    public interface FocusFallbacks extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @Test
    void create_stringFallback_checksTheIdsTheCallSends()
            throws NoSuchMethodException {
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            JsDefinitionProxy.create(FocusFallbacks.class,
                    JsDefinitionProxy.Role.ELEMENT, call -> null);

            // The build registers the function under the identifier of a
            // string fallback, not under that of its JavaScript
            Method focus = FocusFallbacks.class.getMethod("focus");
            String fallbackId = JsStringFallbacks
                    .functionId(FocusFallbacks.class, focus);
            assertNotEquals(JsCall.functionId(focus), fallbackId);
            assertEquals(Set.of(fallbackId),
                    captureCheckedIds(bundleUtils, FocusFallbacks.class));
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<String> captureCheckedIds(
            MockedStatic<BundleUtils> bundleUtils, Class<?> definition) {
        ArgumentCaptor<Supplier<Collection<String>>> ids = ArgumentCaptor
                .forClass(Supplier.class);
        bundleUtils.verify(() -> BundleUtils.verifyJsFunctionsBundled(
                eq(definition), ids.capture(), anyBoolean()));
        return Set.copyOf(ids.getValue().get());
    }

    @SuppressWarnings("unchecked")
    private static Set<String> captureRequiredIds(
            MockedStatic<BundleUtils> bundleUtils, Class<?> definition) {
        ArgumentCaptor<Supplier<Collection<String>>> ids = ArgumentCaptor
                .forClass(Supplier.class);
        bundleUtils.verify(() -> BundleUtils
                .requireJsFunctionsBundled(eq(definition), ids.capture()));
        return Set.copyOf(ids.getValue().get());
    }

    @JsDefinition
    interface ContextJs extends JsInvokers {
        @JsExpression("console.log($executionContext);")
        @JsWithExecutionContext
        void log();
    }

    @JsDefinition
    interface BuildConstantJs extends JsInvokers {
        // The build replaces the constant, which the browser does not know
        @JsExpression(value = "this.hidden = !VITE_ENABLED", requiresBundle = true)
        void hide();

        @JsExpression("this.hidden = false")
        void show();
    }

    @JsDefinition
    interface ExtendingBuildConstantJs extends BuildConstantJs {
        @JsExpression("this.focus()")
        void focus();
    }

    static Stream<Arguments> sentAsExpression() {
        return Stream.of(
                Arguments.of(GreeterJs.class, "showGreeting",
                        ContentSecurityPolicyMode.OFF, false, true),
                // A snippet is sent as the function the bundle would have
                Arguments.of(LoggerJs.class, "createLogger",
                        ContentSecurityPolicyMode.OFF, false, true),
                // The browser may not compile the string
                Arguments.of(GreeterJs.class, "showGreeting",
                        ContentSecurityPolicyMode.WARN, false, false),
                Arguments.of(GreeterJs.class, "showGreeting",
                        ContentSecurityPolicyMode.STRICT, false, false),
                Arguments.of(GreeterJs.class, "showGreeting",
                        ContentSecurityPolicyMode.OFF, true, false),
                // Only the generated function gets the imports or the context
                Arguments.of(ImportingJs.class, "init",
                        ContentSecurityPolicyMode.OFF, false, false),
                Arguments.of(ImportingChildJs.class, "refresh",
                        ContentSecurityPolicyMode.OFF, false, false),
                Arguments.of(ImportingSnippetsJs.class, "refresh",
                        ContentSecurityPolicyMode.OFF, false, false),
                Arguments.of(InheritingImportSnippetsJs.class, "refresh",
                        ContentSecurityPolicyMode.OFF, false, false),
                Arguments.of(ContextJs.class, "log",
                        ContentSecurityPolicyMode.OFF, false, false),
                // Calls what only the bundle imports
                Arguments.of(ModuleChildJs.class, "refresh",
                        ContentSecurityPolicyMode.OFF, false, false),
                // Declared to need what the build does with it, which applies
                // to the other methods and to an extending definition too
                Arguments.of(BuildConstantJs.class, "hide",
                        ContentSecurityPolicyMode.OFF, false, false),
                Arguments.of(BuildConstantJs.class, "show",
                        ContentSecurityPolicyMode.OFF, false, false),
                Arguments.of(ExtendingBuildConstantJs.class, "focus",
                        ContentSecurityPolicyMode.OFF, false, false),
                // Only the bundle creates the connector the call runs on
                Arguments.of(StatusConnectorJs.class, "setStatus",
                        ContentSecurityPolicyMode.OFF, false, false));
    }

    @ParameterizedTest
    @MethodSource("sentAsExpression")
    void isSentAsExpression_onlyUnbundledCallThatCanRunAsString(
            Class<?> definition, String methodName,
            ContentSecurityPolicyMode mode, boolean bundled, boolean expected) {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(configuration.getContentSecurityPolicyMode()).thenReturn(mode);
        int parameterCount = Stream.of(definition.getMethods())
                .filter(method -> method.getName().equals(methodName))
                .findFirst().orElseThrow().getParameterCount();
        JsCall call = new JsCall(definition, methodName,
                Collections.nCopies(parameterCount, "value"));
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            bundleUtils
                    .when(() -> BundleUtils.lacksJsFunction(
                            call.getFunctionId(), configuration))
                    .thenReturn(!bundled);

            assertEquals(expected,
                    JsDefinitionProxy.isSentAsExpression(call, configuration));
        }
    }

    @Test
    void renderSnippetSource_variadicSnippet_rendersTheFunctionOfTheBundle() {
        JsCall snippet = new JsCall(VariadicSnippetsJs.class, "join",
                List.of("-", new Object[] { "a", "b" }));

        assertEquals("""
                function ($0, ...$1) {
                  return function (value) {
                return [$0, ...$1, value].join('');
                  };
                }""", JsDefinitionProxy.renderSnippetSource(snippet));
    }

    @JsDefinition
    interface VariadicSnippetsJs extends JsSnippets {
        @JsExpression("return [$0, ...$1, value].join('');")
        @JsFunctionParameterNames("value")
        JsFunction join(String separator, String... parts);
    }

    @Test
    void create_productionModeWithoutPolicy_checksOnlyWhatCannotRunAsString() {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(configuration.isProductionMode()).thenReturn(true);
        when(configuration.getContentSecurityPolicyMode())
                .thenReturn(ContentSecurityPolicyMode.OFF);
        VaadinService service = mock(VaadinService.class);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            VaadinService.setCurrent(service);
            JsDefinitionProxy.create(GreeterJs.class,
                    JsDefinitionProxy.Role.ELEMENT, call -> null);
            JsDefinitionProxy.create(ImportingJs.class,
                    JsDefinitionProxy.Role.ELEMENT, call -> null);
            JsSnippets.of(LoggerJs.class);

            // A missing function of the first and the last is sent as its
            // JavaScript, so only the second is reported when the bundle
            // lacks it
            bundleUtils.verify(() -> BundleUtils
                    .checkJsFunctionsBundled(eq(GreeterJs.class), any()),
                    never());
            bundleUtils.verify(
                    () -> BundleUtils
                            .checkJsFunctionsBundled(eq(LoggerJs.class), any()),
                    never());
            bundleUtils.verify(() -> BundleUtils
                    .checkJsFunctionsBundled(eq(ImportingJs.class), any()));
            bundleUtils.verify(
                    () -> BundleUtils.requireJsFunctionsBundled(any(), any()),
                    never());
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @Test
    void create_connectorWithoutPolicy_reportsWhatTheBundleLacks() {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(configuration.isProductionMode()).thenReturn(true);
        when(configuration.getContentSecurityPolicyMode())
                .thenReturn(ContentSecurityPolicyMode.OFF);
        VaadinService service = mock(VaadinService.class);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            VaadinService.setCurrent(service);
            JsDefinitionProxy.create(StatusConnectorJs.class,
                    JsDefinitionProxy.Role.CONNECTOR, call -> null);

            // Only the bundle creates the connector, so a missing function is
            // reported even though the calls could otherwise run as strings
            bundleUtils.verify(() -> BundleUtils.checkJsFunctionsBundled(
                    eq(StatusConnectorJs.class), any()));
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @ParameterizedTest
    @EnumSource(value = ContentSecurityPolicyMode.class, names = { "WARN",
            "STRICT" })
    void create_productionModeWithPolicy_requiresTheBundleForEveryInvokersProxy(
            ContentSecurityPolicyMode mode) throws NoSuchMethodException {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(configuration.isProductionMode()).thenReturn(true);
        when(configuration.getContentSecurityPolicyMode()).thenReturn(mode);
        VaadinService service = mock(VaadinService.class);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            IllegalStateException missing = new IllegalStateException(
                    "missing");
            bundleUtils.when(
                    () -> BundleUtils.requireJsFunctionsBundled(any(), any()))
                    .thenThrow(missing);
            VaadinService.setCurrent(service);

            // Could be sent as a string in the OFF mode, and fails again for
            // the next proxy rather than only for the first
            for (int i = 0; i < 2; i++) {
                assertSame(missing,
                        assertThrows(IllegalStateException.class,
                                () -> JsDefinitionProxy.create(GreeterJs.class,
                                        JsDefinitionProxy.Role.ELEMENT,
                                        call -> null)));
            }
            // A snippet is checked where it is used instead, as it is often
            // created in a static initializer
            JsDefinitionProxy.createSnippets(LoggerJs.class);
            assertThrows(IllegalStateException.class,
                    () -> JsDefinitionProxy.create(FocusFallbacks.class,
                            JsDefinitionProxy.Role.ELEMENT, call -> null));

            bundleUtils.verify(() -> BundleUtils
                    .requireJsFunctionsBundled(eq(GreeterJs.class), any()),
                    times(2));
            bundleUtils.verify(() -> BundleUtils
                    .requireJsFunctionsBundled(eq(LoggerJs.class), any()),
                    never());
            // Checks the identifiers that the calls are sent with
            Method focus = FocusFallbacks.class.getMethod("focus");
            assertEquals(
                    Set.of(JsStringFallbacks.functionId(FocusFallbacks.class,
                            focus)),
                    captureRequiredIds(bundleUtils, FocusFallbacks.class));
            bundleUtils.verify(
                    () -> BundleUtils.checkJsFunctionsBundled(any(), any()),
                    never());
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @JsDefinition
    interface InitJs extends JsSnippets {
        @JsExpression("return null;")
        JsFunction init();
    }

    static Stream<Arguments> snippetUses() {
        LoggerJs logger = JsSnippets.of(LoggerJs.class);
        EventJs events = JsSnippets.of(EventJs.class);
        TemplateJs template = JsSnippets.of(TemplateJs.class);
        InitJs init = JsSnippets.of(InitJs.class);
        JsFunction function = logger.createLogger("x");
        TemplateSnippet snippet = template.label("x");
        DomEventData<String> data = events.attribute("id");
        DomEventFilter filter = events.isKey("Enter");
        JsFunction initializer = init.init();
        return Stream.of(
                Arguments.of("call argument", function.getDeclaredCall(),
                        (Runnable) () -> new Element("div").executeJs("$0",
                                function)),
                Arguments.of("context function", function.getDeclaredCall(),
                        (Runnable) () -> new Element("div")
                                .executeJs(GreeterJs.class, function)
                                .showGreeting("Hello")),
                Arguments.of("in a list",
                        JsDefinitionProxy.findDeclaredCall(snippet),
                        (Runnable) () -> new Element("div").executeJs("$0",
                                List.of(snippet))),
                Arguments.of("in a map",
                        JsDefinitionProxy.findDeclaredCall(snippet),
                        (Runnable) () -> new Element("div").executeJs("$0",
                                Map.of("key", snippet))),
                Arguments.of("in an array",
                        JsDefinitionProxy.findDeclaredCall(snippet),
                        (Runnable) () -> new Element("div").executeJs("$0",
                                (Object) new Object[] { snippet })),
                Arguments.of("capture of a function",
                        JsDefinitionProxy.findDeclaredCall(snippet),
                        (Runnable) () -> new Element("div").executeJs("$0",
                                JsFunction.of("return $0;", snippet))),
                Arguments.of("argument of another snippet",
                        JsDefinitionProxy.findDeclaredCall(snippet),
                        (Runnable) () -> new Element("div").executeJs("$0",
                                template.echo(snippet))),
                Arguments.of("event data", data.getDeclaredCall(),
                        (Runnable) () -> new Element("div")
                                .addEventListener("click", event -> {
                                }).addEventData(data)),
                Arguments.of("event filter", filter.getDeclaredCall(),
                        (Runnable) () -> new Element("div")
                                .addEventListener("click", event -> {
                                }).setFilterExpression(filter)),
                Arguments.of("initializer", initializer.getDeclaredCall(),
                        (Runnable) () -> new Element("div")
                                .addJsInitializer(initializer)),
                Arguments.of("dynamic import", initializer.getDeclaredCall(),
                        (Runnable) () -> new UI().getPage()
                                .addDynamicImport(initializer)),
                Arguments.of("shortcut element locator",
                        initializer.getDeclaredCall(),
                        (Runnable) () -> Shortcuts
                                .setShortcutListenOnElementLocator(initializer,
                                        new UI())));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("snippetUses")
    void useSnippet_productionModeWithPolicy_requiresItsFunction(String name,
            JsCall missing, Runnable use) {
        Class<?> definition = missing.definitionType();
        runWithMissingFunction(ContentSecurityPolicyMode.WARN, true,
                missing.getFunctionId(), () -> {
                    IllegalStateException exception = assertThrows(
                            IllegalStateException.class, use::run);
                    assertTrue(
                            exception.getMessage().contains("@Uses("
                                    + definition.getSimpleName() + ".class)"),
                            exception.getMessage());
                });
    }

    @ParameterizedTest
    @CsvSource({ "STRICT, true, true", "OFF, true, false",
            "WARN, false, false" })
    void requireSnippetsBundled_onlyInProductionModeWithPolicy(
            ContentSecurityPolicyMode mode, boolean productionMode,
            boolean throwsException) {
        JsFunction function = JsSnippets.of(LoggerJs.class).createLogger("x");
        runWithMissingFunction(mode, productionMode,
                function.getDeclaredCall().getFunctionId(), () -> {
                    if (throwsException) {
                        assertThrows(IllegalStateException.class,
                                () -> JsDefinitionProxy
                                        .requireSnippetsBundled(function));
                    } else {
                        JsDefinitionProxy.requireSnippetsBundled(function);
                    }
                });
    }

    /**
     * Runs the given checks with a current service in the given modes and a
     * bundle that lacks only the function with the given identifier.
     */
    private static void runWithMissingFunction(ContentSecurityPolicyMode mode,
            boolean productionMode, String missingId, Runnable checks) {
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(configuration.isProductionMode()).thenReturn(productionMode);
        when(configuration.getContentSecurityPolicyMode()).thenReturn(mode);
        VaadinService service = mock(VaadinService.class);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        when(service.getClassLoader())
                .thenReturn(JsDefinitionProxyTest.class.getClassLoader());
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            bundleUtils.when(() -> BundleUtils.lacksJsFunction(any()))
                    .thenAnswer(invocation -> missingId
                            .equals(invocation.getArgument(0)));
            VaadinService.setCurrent(service);
            checks.run();
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @Test
    void checkDefinition_importsMergedAndInherited_pass() {
        assertEquals(JsDefinitionProxy.Kind.CALLS,
                JsDefinitionProxy.checkDefinition(ImportingJs.class));
        assertEquals(JsDefinitionProxy.Kind.CALLS,
                JsDefinitionProxy.checkDefinition(ImportingChildJs.class));
        assertEquals(JsDefinitionProxy.Kind.MODULE_CALLS,
                JsDefinitionProxy.checkDefinition(ModuleChildJs.class));
        assertEquals(JsDefinitionProxy.Kind.SNIPPETS,
                JsDefinitionProxy.checkDefinition(ImportingSnippetsJs.class));
        assertEquals(JsDefinitionProxy.Kind.SNIPPETS, JsDefinitionProxy
                .checkDefinition(InheritingImportSnippetsJs.class));
    }

    static Stream<Arguments> refusedImports() {
        return Stream.of(Arguments.of(ImportWithoutNamesJs.class, "@JsModule"),
                // Declares no method of its own to find the import through
                Arguments.of(ImportWithoutNamesOnlyInheritingJs.class,
                        "@JsModule"),
                // The inherited method gets the imports of its own interface
                Arguments.of(ImportOnlyInheritingJs.class,
                        "declares no method of its own"),
                Arguments.of(ModuleOnlyInheritingJs.class,
                        "declares no method of its own"),
                Arguments.of(ImportOfReservedWordJs.class, "'this'"),
                Arguments.of(ImportOfNonIdentifierJs.class, "'grid-connector'"),
                Arguments.of(ImportOfArgumentNameJs.class, "'$0'"),
                Arguments.of(ImportOfExecutionContextNameJs.class,
                        "'$executionContext'"),
                Arguments.of(ImportOfNameTwiceJs.class,
                        "'grid' more than once"),
                Arguments.of(ImportOfNameFromTwoModulesJs.class,
                        "'refresh' more than once"),
                // Unlike for JsModuleInvokers, an import without names is
                // not a module that a snippet runs on
                Arguments.of(SnippetsImportWithoutNamesJs.class, "@JsModule"),
                Arguments.of(ImportOfSnippetParameterNameJs.class,
                        "called with item"),
                Arguments.of(ImportingFallbacks.class, "@JsStringFallback"),
                Arguments.of(ModuleWithoutThisJs.class, "imports no module"),
                // Imports are not inherited, so the inherited method would
                // run with no module as this
                Arguments.of(ModuleChildOfParentWithoutThisJs.class,
                        ModuleParentWithoutThisJs.class.getName()
                                + ", which imports no module"),
                Arguments.of(ModuleWithTwoThisJs.class,
                        "\"./grid-connector.js\", \"./list-connector.js\""));
    }

    @ParameterizedTest
    @MethodSource("refusedImports")
    void checkDefinition_importThatCanNotBeGenerated_throws(Class<?> definition,
            String expectedInMessage) {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsDefinitionProxy.checkDefinition(definition));

        assertTrue(exception.getMessage().contains("@JsDefinitionImport"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains(expectedInMessage),
                exception.getMessage());
    }

    @Test
    void elementMethodWithImports_isAnotherFunctionOfTheElementMethod()
            throws NoSuchMethodException {
        assertEquals(JsDefinitionProxy.Kind.CALLS, JsDefinitionProxy
                .checkDefinition(ImportingElementMethodJs.class));
        Method importing = ImportingElementMethodJs.class.getMethod("refresh",
                String.class);
        assertEquals("return this.refresh($0);",
                JsCall.declaredExpression(importing));
        assertNotEquals(JsCall.functionId(
                ElementMethodJs.class.getMethod("refresh", String.class)),
                JsCall.functionId(importing));
    }

    @Test
    void createModuleInvokers_callOfAnExport_runsItAsACallOnTheModule()
            throws NoSuchMethodException {
        Element grid = new Element("vaadin-grid");
        ConnectorJs connector = JsDefinitionProxy
                .createModuleInvokers(ConnectorJs.class, call -> {
                    calls.add(call);
                    return result;
                });

        connector.initLazy(grid);

        assertEquals(List
                .of(new JsCall(ConnectorJs.class, "initLazy", List.of(grid))),
                calls);
        Method initLazy = ConnectorJs.class.getMethod("initLazy",
                Element.class);
        assertEquals("return this.initLazy($0);",
                JsCall.declaredExpression(initLazy));
        // The same JavaScript with the same names, run on an element, is
        // another function
        assertNotEquals(JsCall.functionId(
                ElementConnectorJs.class.getMethod("initLazy", Element.class)),
                JsCall.functionId(initLazy));
    }

    @Test
    void create_moduleDefinition_throws() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> proxy(ConnectorJs.class));

        assertTrue(
                exception.getMessage()
                        .contains(ConnectorJs.class.getName()
                                + " does not extend JsInvokers"),
                exception.getMessage());
    }

    @Test
    void createModuleInvokers_inheritedMethod_runsOnTheModuleOfItsInterface()
            throws NoSuchMethodException {
        Element grid = new Element("vaadin-grid");
        ModuleChildJs connector = JsDefinitionProxy
                .createModuleInvokers(ModuleChildJs.class, call -> {
                    calls.add(call);
                    return result;
                });

        connector.initLazy(grid);
        connector.refresh();

        assertEquals(2, calls.size());
        String inherited = JsCall.functionId(
                ModuleParentJs.class.getMethod("initLazy", Element.class));
        String own = JsCall
                .functionId(ModuleChildJs.class.getMethod("refresh"));
        // Run on ./list-connector.js, which the parent imports, and on
        // ./grid-connector.js, which the child imports
        assertEquals(inherited, calls.get(0).getFunctionId());
        assertEquals(own, calls.get(1).getFunctionId());
        assertNotEquals(
                JsCall.functionId(
                        ConnectorJs.class.getMethod("initLazy", Element.class)),
                inherited);
    }

    @Test
    void functionId_imports_tellApartTheSameJavaScript()
            throws NoSuchMethodException {
        String importing = JsCall
                .functionId(ImportingParentJs.class.getMethod("refresh"));
        String plain = JsCall.functionId("inherited.refresh(this)", 0, false);
        assertNotEquals(plain, importing);
        assertNotEquals(
                JsCall.functionId(
                        ImportingOtherModuleJs.class.getMethod("refresh")),
                importing);
        // Called through the child, the method still has its parent's imports
        assertEquals(importing,
                JsCall.functionId(ImportingChildJs.class.getMethod("refresh")));
    }
}
