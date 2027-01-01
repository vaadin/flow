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
package com.vaadin.flow.server.frontend;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.DomEvent;
import com.vaadin.flow.component.EventData;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.component.internal.PrebuiltEventData;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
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
import com.vaadin.flow.js.internal.JsConnectors;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.js.internal.JsWithExecutionContext;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.communication.UidlRequestHandler.MprPushStateJs;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.ClassFinder.DefaultClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;
import com.vaadin.flow.shared.JsonConstants;

import static com.vaadin.flow.internal.FrontendUtils.FRONTEND;
import static com.vaadin.flow.internal.FrontendUtils.GENERATED;
import static com.vaadin.flow.internal.FrontendUtils.JS_DEFINITIONS_FILE_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaskGenerateJsDefinitionsTest {

    private static final String GREETING_EXPRESSION = "window.alert({ text: $0, kind: 'greeting' })";

    private static final String SCROLL_EXPRESSION = "this.scrollTop = $0";

    private static final String SCROLL_TO_END_EXPRESSION = "this.scrollTop = this.scrollHeight";

    private static final String SCROLL_OVERRIDE_EXPRESSION = "this.scrollTop = $0 * 2";

    private static final String COUNT_EXPRESSION = "this.count = ($0 || 0) + 1";

    private static final String SHOUT_EXPRESSION = "window.alert([$0, ...$1].join(' '))";

    private static final String LOG_EXPRESSION = "console.log($0, value);";

    private static final String TICK_EXPRESSION = "console.log($0, Date.now());";

    private static final String KEY_EXPRESSION = "return event.key === $0;";

    private static final String TEMPLATE_EXPRESSION = "return html`${$0}: ${item.name}`;";

    private static final String SNIPPETS_REGISTRY = "window.Vaadin.Flow.jsSnippets = window.Vaadin.Flow.jsSnippets || {};";

    private static final String CONTEXT_REGISTRY = "window.Vaadin.Flow.jsDefinitionsWithExecutionContext = window.Vaadin.Flow.jsDefinitionsWithExecutionContext || {};";

    private static final String NAMES_REGISTRY = "window.Vaadin.Flow.jsDefinitionNames = window.Vaadin.Flow.jsDefinitionNames || {};";

    @JsDefinition
    public interface GreeterJs extends JsInvokers {
        @JsExpression(GREETING_EXPRESSION)
        void showGreeting(String greeting);

        @JsExpression("window.alert('Hello')")
        void showGreeting();
    }

    // The same JavaScript as GreeterJs, under a name that sorts after it
    @JsDefinition
    public interface GreeterTwinJs extends JsInvokers {
        @JsExpression(GREETING_EXPRESSION)
        void greet(String greeting);
    }

    @JsDefinition
    public interface InheritingGreeterJs extends GreeterJs {
    }

    // Only extended, so it does not need the annotation
    public interface ScrollableJs extends JsInvokers {
        @JsExpression(SCROLL_EXPRESSION)
        void scrollTo(int top);
    }

    @JsDefinition
    public interface ScrollingListJs extends ScrollableJs {
        @JsExpression(SCROLL_TO_END_EXPRESSION)
        void scrollToEnd();
    }

    @JsDefinition
    public interface OverridingListJs extends ScrollableJs {
        @Override
        @JsExpression(SCROLL_OVERRIDE_EXPRESSION)
        void scrollTo(int top);
    }

    @JsDefinition
    public interface LoggerJs extends JsSnippets {
        @JsExpression(LOG_EXPRESSION)
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);

        @JsExpression(TICK_EXPRESSION)
        JsFunction createTicker(String label);
    }

    @JsFunctionParameterNames({ "html", "item" })
    public interface TemplateSnippet extends JsSnippet {
    }

    @JsDefinition
    public interface TemplateJs extends JsSnippets {
        @JsExpression(TEMPLATE_EXPRESSION)
        TemplateSnippet label(String prefix);
    }

    @JsDefinition
    public interface EventJs extends JsSnippets {
        @JsExpression(KEY_EXPRESSION)
        DomEventFilter isKey(String key);
    }

    @JsDefinition
    public interface NeitherKindJs {
    }

    @JsDefinition
    public interface InvalidNameJs extends JsSnippets {
        @JsExpression(LOG_EXPRESSION)
        @JsFunctionParameterNames("class")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    public interface CounterJs extends JsInvokers {
        @JsExpression(COUNT_EXPRESSION)
        void count(Integer from);
    }

    // Calls the method of the same name on the element
    @JsDefinition
    public interface PopoverJs extends JsInvokers {
        void showPopover(String source, Object... options);
    }

    @JsDefinition
    public interface ShouterJs extends JsInvokers {
        @JsExpression(SHOUT_EXPRESSION)
        void shout(String greeting, Object... names);
    }

    @JsDefinition
    public interface StopperJs extends JsInvokers {
        @JsExpression(GREETING_EXPRESSION)
        @JsWithExecutionContext
        void stop(String greeting);

        @JsExpression("$executionContext.stopApplication()")
        @JsWithExecutionContext
        void stop();
    }

    private static final String OFFSET_EXPRESSION = "event.clientX - element.getBoundingClientRect().left";

    @DomEvent(value = "offset", filter = "event.isTrusted")
    public static class OffsetEvent extends ComponentEvent<Component> {
        public OffsetEvent(Component source, boolean fromClient,
                @EventData(OFFSET_EXPRESSION) double offset,
                @EventData("event.clientX") double clientX,
                @EventData("event.composedPath()[0]") Element target) {
            super(source, fromClient);
        }
    }

    private static final String COMMENTED_EXPRESSION = "event.clientY // y\n + 1";

    private static final String FILTER = "event.button === 2";

    @DomEvent(value = "other-offset", filter = FILTER)
    public static class OtherOffsetEvent extends ComponentEvent<Component> {
        public OtherOffsetEvent(Component source, boolean fromClient,
                @EventData(OFFSET_EXPRESSION) double offset,
                @EventData(COMMENTED_EXPRESSION) double commented) {
            super(source, fromClient);
        }
    }

    /**
     * Listened to as a DOM event through the annotation of its superclass.
     */
    public static class InheritingOffsetEvent extends OffsetEvent {
        public InheritingOffsetEvent(Component source, boolean fromClient,
                @EventData(INHERITING_EXPRESSION) double offset) { // NOSONAR
            super(source, fromClient, 0, 0, null);
        }
    }

    private static final String INHERITING_EXPRESSION = "event.pageX - 1";

    @DomEvent("no-dom-event-constructor")
    public static class NoDomEventConstructorEvent
            extends ComponentEvent<Component> {
        public NoDomEventConstructorEvent(Component source) {
            super(source, false);
        }
    }

    @DomEvent("prebuilt")
    @PrebuiltEventData
    public static class PrebuiltEvent extends ComponentEvent<Component> {
        public PrebuiltEvent(Component source, boolean fromClient,
                @EventData("values[0]") String value) {
            super(source, fromClient);
        }
    }

    @TempDir
    File temporaryFolder;

    private TaskGenerateJsDefinitions task;
    private Options options;
    private File frontendFolder;

    @JsDefinition
    @JsDefinitionImport(from = "./project.js", defaultExport = "project")
    @JsDefinitionImport(from = "./project.js", namespace = "projectModule")
    @JsDefinitionImport(from = "./addon.js", exports = { "init", "refresh" })
    @JsDefinitionImport(from = "./addon.css?inline", defaultExport = "addonStyles")
    @JsDefinitionImport(from = "@vaadin/tooltip", namespace = "tooltip")
    public interface ImportingJs extends JsInvokers {
        @JsExpression("init(this, project, projectModule, tooltip, $0);")
        void init(String value);
    }

    @JsDefinition
    public interface InheritingImportsJs extends ImportingJs {
    }

    @JsDefinitionImport(from = "./project.js", namespace = "project")
    public static class NotADefinition {
    }

    // An interface with imports that extends no marker interface. Not
    // reported here: the definitions that extend it check its imports.
    @JsDefinitionImport(from = "./project.js", namespace = "project")
    @JsDefinitionImport(from = "./addon.js", namespace = "addon")
    public interface ImportingMixin {
        @JsExpression("project.run(this, addon)")
        void run();
    }

    @JsDefinitionImport(from = "./project.js", namespace = "project")
    @JsDefinitionImport(from = "./addon.js", namespace = "addon")
    public static class TwiceNotADefinition {
    }

    @JsDefinition
    @JsDefinitionImport(from = "./project.js", namespace = "project")
    public interface ImportingElementMethodJs extends JsInvokers {
        void refresh(String value);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./connector.js")
    @JsDefinitionImport(from = "./project.js", namespace = "project")
    public interface ConnectorJs extends JsModuleInvokers {
        void initLazy(String id);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./connector.js")
    public interface OnlyModuleConnectorJs extends JsModuleInvokers {
        void initLazy(String id);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./project.js", namespace = "project", exports = "format")
    @JsDefinitionImport(from = "./format.js", defaultExport = "formatter")
    public interface ImportingSnippetsJs extends JsSnippets {
        @JsExpression("return format(project, formatter, $0, value, this);")
        @JsFunctionParameterNames("value")
        JsFunction createFormatter(String prefix);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./project.js", namespace = "project")
    public interface ImportingStopperJs extends JsInvokers {
        @JsExpression("project.stop($executionContext, $0);")
        @JsWithExecutionContext
        void stop(String reason);
    }

    @JsDefinitionImport(from = "./mixin", namespace = "mixin")
    public interface FoundImportMixin {
        @JsExpression("mixin.run(this)")
        void run();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./missing.js")
    public interface MissingThisModuleJs extends JsModuleInvokers {
        void initLazy();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./missing.js", namespace = "missing")
    public interface MissingModuleSnippetsJs extends JsSnippets {
        @JsExpression("return missing.format($0);")
        JsFunction createFormatter(String pattern);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./missing.js", namespace = "missing")
    public interface MissingModuleJs extends JsInvokers, FoundImportMixin {
        @JsExpression("missing.init(this)")
        void init();

        @JsExpression("missing.start(this)")
        void start();
    }

    @JsDefinition
    public interface DynamicImportJs extends JsSnippets {
        @JsExpression("return import('./addon/dyn.js');")
        JsFunction loadAddon();

        @JsExpression("return import(\"./project.js\");")
        JsFunction loadProject();
    }

    @JsDefinition
    public interface DynamicImportInvokerJs extends JsInvokers {
        @JsExpression("await import('./addon/dyn.js'); this.ready = true;")
        void load();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./addon.js", namespace = "addon")
    public interface AnnotatedAndDynamicImportJs extends JsInvokers {
        @JsExpression("addon.run(await import('./addon/dyn.js'));")
        void run();
    }

    @JsDefinition
    public interface CommentedOrQuotedDynamicImportJs extends JsSnippets {
        @JsExpression("// import('./removed.js')\nreturn \"import('./removed.js')\";")
        JsFunction load();
    }

    @JsDefinition
    public interface PartlyImportingJs extends JsInvokers {
        @JsExpression("return import('lit');")
        Object loadLit();

        @JsExpression("return 1;")
        Object one();
    }

    @JsDefinition
    public interface MissingDynamicImportJs extends JsSnippets {
        @JsExpression("return import('./missing/dyn.js');")
        JsFunction load();
    }

    // A default of Flow and one declared with @NpmPackage, which the build
    // writes into package.json after rendering
    @JsDefinition
    @JsDefinitionImport(from = "lit", namespace = "lit")
    @JsDefinitionImport(from = "@scanned/package/sub", namespace = "scanned")
    @JsDefinitionImport(from = "scanned-dev", namespace = "scannedDev")
    public interface DeclaredPackagesJs extends JsInvokers {
        @JsExpression("scanned.run(lit, scannedDev)")
        void run();
    }

    @JsDefinition
    @JsDefinitionImport(from = "a-package/sub", namespace = "project")
    @JsDefinitionImport(from = "dev-package", namespace = "dev")
    public interface ProjectPackageJs extends JsInvokers {
        @JsExpression("project.run(dev)")
        void run();
    }

    @JsDefinition
    @JsDefinitionImport(from = "not-a-dependency", namespace = "missing")
    public interface UndeclaredPackageJs extends JsInvokers {
        @JsExpression("missing.run()")
        void run();
    }

    @BeforeEach
    void setUp() throws IOException {
        frontendFolder = new File(temporaryFolder, FRONTEND);
        frontendFolder.mkdirs();
        // What the importing definitions below import from the project
        for (String module : List.of("project.js", "addon.js", "addon.css")) {
            Files.writeString(new File(frontendFolder, module).toPath(), "");
        }
        options = new Options(mock(Lookup.class),
                new DefaultClassFinder(
                        Set.of(GreeterJs.class, PopoverJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(false);
        task = new TaskGenerateJsDefinitions(options);
    }

    @Test
    void generatesAFunctionPerDeclaredExpression()
            throws ExecutionFailedException {
        task.execute();
        String content = task.getFileContent();

        assertTrue(
                content.contains("window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(GREETING_EXPRESSION, 1, false)
                        + "\"] = async function ($0) {"),
                "a function should be registered under the identifier of the JavaScript it runs: "
                        + content);
        assertTrue(content.contains(GREETING_EXPRESSION),
                "the declared expression should be the body of the function, as it was written: "
                        + content);
        assertTrue(
                content.contains("window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId("window.alert('Hello')", 0, false)
                        + "\"] = async function () {"),
                "the overload that takes no arguments is another function: "
                        + content);
    }

    @Test
    void inheritedMethods_areCollectedWithTheDefinition() {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(ScrollingListJs.class), false);

        assertTrue(
                content.contains("window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(SCROLL_EXPRESSION, 1, false)
                        + "\"] = async function ($0) {"),
                "a method inherited from an interface without the annotation should be collected with the definition: "
                        + content);
        assertTrue(
                content.contains("window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(SCROLL_TO_END_EXPRESSION, 0, false)
                        + "\"] = async function () {"),
                "the method the definition declares itself should be collected too: "
                        + content);
    }

    @Test
    void overriddenMethod_collectsTheJavaScriptOfTheOverride() {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(OverridingListJs.class), false);

        assertTrue(
                content.contains(JsCall.functionId(SCROLL_OVERRIDE_EXPRESSION,
                        1, false)),
                "the override declares what runs through the sub-interface: "
                        + content);
        assertFalse(
                content.contains(
                        JsCall.functionId(SCROLL_EXPRESSION, 1, false)),
                "what the override replaces is not part of the sub-interface: "
                        + content);
    }

    @Test
    void variadicMethod_collectsItsTrailingArgumentsIntoARestParameter() {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(ShouterJs.class), false);

        assertTrue(
                content.contains("window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(SHOUT_EXPRESSION, 2, true)
                        + "\"] = async function ($0, ...$1) {"),
                "the last parameter should collect the arguments that follow the fixed ones, as it does in Java: "
                        + content);
    }

    @Test
    void executionContextMethod_registersAFunctionTakingTheContextFirst()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(StopperJs.class), false);

        assertTrue(content.contains(CONTEXT_REGISTRY),
                "the registry the function is assigned into has to be there, or the module throws: "
                        + content);
        assertTrue(content.contains(
                "window.Vaadin.Flow.jsDefinitionsWithExecutionContext[\""
                        + JsCall.functionId(
                                StopperJs.class.getMethod("stop", String.class))
                        + "\"] = async function ($executionContext, $0) {"),
                "the context should lead the arguments of the call: "
                        + content);
        assertTrue(content.contains(
                "window.Vaadin.Flow.jsDefinitionsWithExecutionContext[\""
                        + JsCall.functionId(StopperJs.class.getMethod("stop"))
                        + "\"] = async function ($executionContext) {"),
                "a method without arguments should take only the context: "
                        + content);
        assertFalse(content.contains("jsDefinitions[\""),
                "the client tells a function that gets the context by the registry it is in: "
                        + content);
    }

    @Test
    void snippetMethod_registersASynchronousFunctionOfTheCaptures()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(LoggerJs.class), false);
        String separator = System.lineSeparator();

        assertTrue(content.contains(SNIPPETS_REGISTRY),
                "the registry a snippet is assigned into has to be there, or the module throws: "
                        + content);
        assertTrue(
                content.contains(String.join(separator,
                        "window.Vaadin.Flow.jsSnippets[\""
                                + JsCall.functionId(LoggerJs.class.getMethod(
                                        "createLogger", String.class))
                                + "\"] = function ($0) {",
                        "  return function (value) {", LOG_EXPRESSION, "  };",
                        "};")),
                "the expression should be the body of a function of the declared parameters, returned by one of the captures: "
                        + content);
        String tickerId = JsCall.functionId(
                LoggerJs.class.getMethod("createTicker", String.class));
        assertTrue(
                content.contains(String.join(separator,
                        "window.Vaadin.Flow.jsSnippets[\"" + tickerId
                                + "\"] = function ($0) {",
                        "  return function () {", TICK_EXPRESSION, "  };",
                        "};")),
                "without declared parameters the expression should be the body of a function without parameters: "
                        + content);
        assertFalse(content.contains("jsDefinitions[\""),
                "a snippet is not run by a call: " + content);
    }

    @Test
    void variadicSnippetMethod_registersTheFunctionTheServerSendsWhenNotBundled()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(JoinerJs.class), false);
        JsCall call = new JsCall(JoinerJs.class, "join",
                List.of("-", new Object[] { "a" }));

        assertTrue(
                content.contains(String.join(System.lineSeparator(),
                        "window.Vaadin.Flow.jsSnippets[\""
                                + JsCall.functionId(JoinerJs.class.getMethod(
                                        "join", String.class, String[].class))
                                + "\"] = function ($0, ...$1) {",
                        "  return function (value) {", JOIN_EXPRESSION, "  };",
                        "};")),
                "the last parameter should collect the variadic arguments: "
                        + content);
        assertTrue(
                content.contains(JsDefinitionProxy.renderSnippetSource(call)
                        .replace("\n", System.lineSeparator()) + ";"),
                "the build should register the function that the server sends as a string when the bundle lacks it: "
                        + content);
    }

    private static final String JOIN_EXPRESSION = "return [$0, ...$1, value].join('');";

    @JsDefinition
    interface JoinerJs extends JsSnippets {
        @JsExpression(JOIN_EXPRESSION)
        @JsFunctionParameterNames("value")
        JsFunction join(String separator, String... parts);
    }

    @Test
    void domEventSnippet_isCalledWithTheNamesItsTypeDeclares()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(EventJs.class), false);

        assertTrue(
                content.contains(String.join(System.lineSeparator(),
                        "window.Vaadin.Flow.jsSnippets[\""
                                + JsCall.functionId(EventJs.class
                                        .getMethod("isKey", String.class))
                                + "\"] = function ($0) {",
                        "  return function (event, element) {", KEY_EXPRESSION,
                        "  };", "};")),
                "a DOM event filter should be a function of the event and the element: "
                        + content);
    }

    @Test
    void snippetTypeOfTheApplication_isCalledWithTheNamesItsTypeDeclares()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(TemplateJs.class), false);

        assertTrue(
                content.contains(String.join(System.lineSeparator(),
                        "window.Vaadin.Flow.jsSnippets[\""
                                + JsCall.functionId(TemplateJs.class
                                        .getMethod("label", String.class))
                                + "\"] = function ($0) {",
                        "  return function (html, item) {", TEMPLATE_EXPRESSION,
                        "  };", "};")),
                "a snippet type that is not Flow's own should be generated like one of Flow's: "
                        + content);
    }

    @Test
    void domEventClass_registersASnippetPerEventDataTheClientWouldCompile() {
        String functionId = BundledEventData.getFunctionId(OFFSET_EXPRESSION);
        Options withEvents = new Options(mock(Lookup.class),
                // An event that can not be listened to is left out without
                // failing the build
                new DefaultClassFinder(Set.of(OffsetEvent.class,
                        OtherOffsetEvent.class, PrebuiltEvent.class,
                        NoDomEventConstructorEvent.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(false);
        String content = new TaskGenerateJsDefinitions(withEvents)
                .getFileContent();
        String function = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsSnippets[\"" + functionId
                        + "\"] = function () {",
                "  return function (event, element) {", "    return (",
                OFFSET_EXPRESSION, "    );", "  };", "};");

        assertTrue(content.contains(function),
                "the value should be a function of the event and the element, under the identifier the server sends: "
                        + content);
        assertEquals(content.indexOf(function), content.lastIndexOf(function),
                "a value that two events declare should be registered once: "
                        + content);
        assertTrue(
                content.contains("window.Vaadin.Flow.jsDefinitionNames[\""
                        + functionId + "\"] = \"" + OffsetEvent.class.getName()
                        + " @EventData(\\\"" + OFFSET_EXPRESSION + "\\\")\";"),
                "a development bundle should name what declared the value: "
                        + content);
        String commentedId = BundledEventData
                .getFunctionId(COMMENTED_EXPRESSION);
        assertTrue(
                content.contains(
                        String.join(System.lineSeparator(), "    return (",
                                "event.clientY // y", " + 1", "    );")),
                "a value ending with a comment should not comment out what closes it: "
                        + content);
        assertTrue(content.contains("window.Vaadin.Flow.jsDefinitionNames[\""
                + commentedId + "\"] = \"" + OtherOffsetEvent.class.getName()
                + " @EventData(\\\"event.clientY // y\\n + 1\\\")\";"),
                "the name of a value on several lines should stay on one line: "
                        + content);
        assertFalse(content.contains("event.clientX" + System.lineSeparator()),
                "the client reads a property path without compiling it: "
                        + content);
        String filterId = BundledEventData.getFunctionId(FILTER);
        assertTrue(
                content.contains(String.join(System.lineSeparator(),
                        "window.Vaadin.Flow.jsSnippets[\"" + filterId
                                + "\"] = function () {",
                        "  return function (event, element) {", "    return (",
                        FILTER, "    );")),
                "a filter should be a function like event data: " + content);
        assertTrue(content.contains("window.Vaadin.Flow.jsDefinitionNames[\""
                + filterId + "\"] = \"" + OtherOffsetEvent.class.getName()
                + " @DomEvent(filter = \\\"" + FILTER + "\\\")\";"),
                "a development bundle should name what declared the filter: "
                        + content);
        assertFalse(content.contains("event.isTrusted"),
                "the client reads a filter that is a property path without compiling it: "
                        + content);
        // The client maps what the function of a value of an element returns
        // to a state node, so the function is the expression without the
        // prefix, shared with the same expression used as a plain value
        String mappedId = BundledEventData
                .getFunctionId(JsonConstants.MAP_STATE_NODE_EVENT_DATA
                        + "event.composedPath()[0]");
        assertEquals(BundledEventData.getFunctionId("event.composedPath()[0]"),
                mappedId);
        assertTrue(
                content.contains(String.join(System.lineSeparator(),
                        "window.Vaadin.Flow.jsSnippets[\"" + mappedId
                                + "\"] = function () {",
                        "  return function (event, element) {", "    return (",
                        "event.composedPath()[0]", "    );")),
                "a value of an element should be a function of its expression: "
                        + content);
        assertFalse(
                content.contains(JsonConstants.MAP_STATE_NODE_EVENT_DATA
                        + "event.composedPath()"),
                "the prefix of a value of an element is not JavaScript: "
                        + content);
        assertFalse(content.contains("values[0]"),
                "the event data of a prebuilt event are keys, not JavaScript: "
                        + content);
    }

    @Test
    void domEventSubclass_inheritingTheAnnotation_registersItsEventData() {
        // Like the class finder of a build, which reports only the classes an
        // annotation is written on
        DefaultClassFinder declaredOnly = new DefaultClassFinder(
                Set.of(OffsetEvent.class, InheritingOffsetEvent.class)) {
            @Override
            public Set<Class<?>> getAnnotatedClasses(
                    Class<? extends Annotation> annotation) {
                return super.getAnnotatedClasses(annotation).stream().filter(
                        type -> type.getDeclaredAnnotation(annotation) != null)
                        .collect(Collectors.toSet());
            }
        };
        String content = new TaskGenerateJsDefinitions(
                new Options(mock(Lookup.class), declaredOnly, null)
                        .withFrontendDirectory(frontendFolder)
                        .withProductionMode(true))
                .getFileContent();

        assertTrue(content.contains("window.Vaadin.Flow.jsSnippets[\""
                + BundledEventData.getFunctionId(INHERITING_EXPRESSION)
                + "\"]"), content);
    }

    @Test
    void viteConfig_copiesTheFunctionIdsIntoTheStats() throws IOException {
        // The stats of a bundle list its functions and their names from the
        // file this task writes, and the bundle check reads them under these
        // keys
        try (InputStream config = getClass().getClassLoader()
                .getResourceAsStream("vite.generated.ts")) {
            assertNotNull(config, "vite.generated.ts is on the class path");
            String content = new String(config.readAllBytes(),
                    StandardCharsets.UTF_8);
            assertTrue(content.contains("'"
                    + TaskGenerateJsDefinitions.FUNCTION_IDS_FILE_NAME + "'"),
                    "vite.generated.ts should read "
                            + TaskGenerateJsDefinitions.FUNCTION_IDS_FILE_NAME);
            for (String line : List.of(
                    BundleUtils.JS_DEFINITION_FUNCTION_IDS_STATS_KEY
                            + ": jsDefinitionIds."
                            + TaskGenerateJsDefinitions.FUNCTION_IDS_KEY + ",",
                    BundleValidationUtil.JS_DEFINITION_NAMES_STATS_KEY
                            + ": jsDefinitionIds."
                            + TaskGenerateJsDefinitions.NAMES_KEY + ",")) {
                assertTrue(content.contains(line),
                        "vite.generated.ts should write " + line);
            }
        }
    }

    @Test
    void render_listsEveryFunctionWithWhatDeclaresIt() {
        Map<String, String> expected = new HashMap<>();
        Stream.of(GreeterJs.class, StopperJs.class, TemplateJs.class)
                .forEach(definition -> Stream.of(definition.getMethods())
                        .forEach(method -> expected.put(
                                JsCall.functionId(method),
                                definition.getName())));
        BundledEventData.getBundledEventData(OffsetEvent.class).stream()
                .map(BundledEventData::getFunctionId)
                .forEach(id -> expected.put(id, OffsetEvent.class.getName()));

        // A function declared twice is one function, named after the
        // definition that sorts first
        TaskGenerateJsDefinitions.Rendered rendered = TaskGenerateJsDefinitions
                .render(List.of(GreeterTwinJs.class, GreeterJs.class,
                        StopperJs.class, TemplateJs.class),
                        List.of(OffsetEvent.class), false);

        assertEquals(expected, rendered.functionIds());
        assertTrue(rendered.names().isEmpty(),
                "a production file names nothing: " + rendered.names());
    }

    @Test
    void render_productionMode_writesAFunctionDeclaredTwiceOnce() {
        String content = TaskGenerateJsDefinitions
                .render(List.of(GreeterTwinJs.class, GreeterJs.class,
                        InheritingGreeterJs.class), List.of(), false)
                .content();

        String registration = "window.Vaadin.Flow.jsDefinitions[\""
                + JsCall.functionId(GREETING_EXPRESSION, 1, false)
                + "\"] = async function ($0) {";
        assertEquals(1,
                content.split(Pattern.quote(registration), -1).length - 1,
                "a function another definition declares too should be written once: "
                        + content);
        String inherited = "window.Vaadin.Flow.jsDefinitions[\""
                + JsCall.functionId("window.alert('Hello')", 0, false)
                + "\"] = async function () {";
        assertEquals(1, content.split(Pattern.quote(inherited), -1).length - 1,
                "a function a definition inherits from another one should be written once: "
                        + content);
    }

    @Test
    void render_developmentMode_listsTheNamesOfEveryFunction() {
        TaskGenerateJsDefinitions.Rendered rendered = TaskGenerateJsDefinitions
                .render(List.of(GreeterTwinJs.class, GreeterJs.class),
                        List.of(OffsetEvent.class), true);

        String greeting = JsCall.functionId(GREETING_EXPRESSION, 1, false);
        // Declared twice, so named after both, the one the file assigns last
        // at the end
        List<String> greetingNames = List.of(
                GreeterJs.class.getName() + ".showGreeting/1",
                GreeterTwinJs.class.getName() + ".greet/1");
        assertEquals(greetingNames, rendered.names().get(greeting));
        String content = rendered.content();
        assertTrue(
                content.indexOf("] = \"" + greetingNames.get(1)
                        + "\";") > content.indexOf(
                                "] = \"" + greetingNames.get(0) + "\";"),
                "the file should assign the last name last: " + content);
        BundledEventData.getBundledEventData(OffsetEvent.class)
                .forEach(
                        eventData -> assertEquals(
                                List.of(OffsetEvent.class.getName()
                                        + " @EventData(\""
                                        + BundledEventData.getExpression(
                                                eventData)
                                        + "\")"),
                                rendered.names().get(BundledEventData
                                        .getFunctionId(eventData))));
    }

    @Test
    void execute_writesTheFunctionIdsNextToTheFile()
            throws ExecutionFailedException, IOException {
        task.execute();

        File idsFile = new File(new File(frontendFolder, GENERATED),
                TaskGenerateJsDefinitions.FUNCTION_IDS_FILE_NAME);
        JsonNode written = JacksonUtils.getMapper()
                .readTree(Files.readString(idsFile.toPath()));
        List<String> ids = JacksonUtils
                .<JsonNode> stream((ArrayNode) written
                        .get(TaskGenerateJsDefinitions.FUNCTION_IDS_KEY))
                .map(JsonNode::asString).toList();
        assertEquals(List.copyOf(task.render().functionIds().keySet()), ids);
        String greeting = JsCall.functionId(GREETING_EXPRESSION, 1, false);
        assertTrue(ids.contains(greeting),
                "the ids should list the declared functions: " + ids);
        // Written for development, so with what a message names each by
        assertEquals(GreeterJs.class.getName() + ".showGreeting/1",
                written.get(TaskGenerateJsDefinitions.NAMES_KEY).get(greeting)
                        .asString());
    }

    @Test
    void byteCodeScanner_rendersReachedAndFlowDefinitionsOnly() {
        FrontendDependenciesScanner scanner = mock(
                FrontendDependenciesScanner.class);
        when(scanner.getClasses()).thenReturn(Set.of(GreeterJs.class.getName(),
                InheritingOffsetEvent.class.getName()));
        Options optimized = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(GreeterJs.class, LoggerJs.class,
                        OffsetEvent.class, InheritingOffsetEvent.class,
                        MprPushStateJs.class, TitleFallbacks.class,
                        EventFallbacks.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(true).useByteCodeScanner(true)
                .withFrontendDependenciesScanner(scanner);

        Set<String> functionIds = new TaskGenerateJsDefinitions(optimized)
                .render().functionIds().keySet();

        // Found by the string an add-on sends, not through a reference, so
        // carried whether reached or not, with their filters and event data
        Set<String> fallbackIds = TaskGenerateJsDefinitions
                .render(List.of(TitleFallbacks.class, EventFallbacks.class),
                        List.of(), false)
                .functionIds().keySet();
        assertTrue(fallbackIds.size() >= 3, "fallback ids: " + fallbackIds);
        assertTrue(functionIds.containsAll(fallbackIds),
                "string fallbacks are carried whether reached or not: "
                        + functionIds);

        assertTrue(functionIds.containsAll(collectDeclaredIds(GreeterJs.class)),
                "a reached definition is carried: " + functionIds);
        assertTrue(
                collectDeclaredIds(LoggerJs.class).stream()
                        .noneMatch(functionIds::contains),
                "a definition nothing reaches is not: " + functionIds);
        assertFalse(
                functionIds.contains(
                        BundledEventData.getFunctionId(OFFSET_EXPRESSION)),
                "nor the event data of an event type nothing reaches: "
                        + functionIds);
        assertTrue(
                functionIds.contains(
                        BundledEventData.getFunctionId(INHERITING_EXPRESSION)),
                "a reached event type keeps its event data: " + functionIds);
        assertTrue(
                functionIds
                        .containsAll(collectDeclaredIds(MprPushStateJs.class)),
                "Flow's own definitions are carried whether reached or not: "
                        + functionIds);
    }

    @Test
    void byteCodeScanner_importOnAClassNothingReaches_doesNotFailTheBuild() {
        FrontendDependenciesScanner scanner = mock(
                FrontendDependenciesScanner.class);
        when(scanner.getClasses())
                .thenReturn(Set.of(NotADefinition.class.getName()));
        Options optimized = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(NotADefinition.class,
                        TwiceNotADefinition.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(true).useByteCodeScanner(true)
                .withFrontendDependenciesScanner(scanner);

        // An add-on class that the application does not use can not break
        // its build, as for a definition
        assertEquals(List.of(NotADefinition.class.getName()),
                new TaskGenerateJsDefinitions(optimized).render().issues()
                        .misplacedImports());
    }

    @Test
    void byteCodeScanner_developmentMode_rendersEveryDefinition() {
        FrontendDependenciesScanner scanner = mock(
                FrontendDependenciesScanner.class);
        when(scanner.getClasses()).thenReturn(Set.of());
        Options development = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(LoggerJs.class)), null)
                .withFrontendDirectory(frontendFolder).withProductionMode(false)
                .useByteCodeScanner(true)
                .withFrontendDependenciesScanner(scanner);

        Set<String> functionIds = new TaskGenerateJsDefinitions(development)
                .render().functionIds().keySet();

        assertTrue(functionIds.containsAll(collectDeclaredIds(LoggerJs.class)),
                "a definition nothing reaches is still carried: "
                        + functionIds);
    }

    private static Set<String> collectDeclaredIds(Class<?> definition) {
        Set<String> ids = Stream.of(definition.getMethods()).filter(
                method -> method.isAnnotationPresent(JsExpression.class))
                .map(JsCall::functionId).collect(Collectors.toSet());
        assertFalse(ids.isEmpty(), definition + " declares no JavaScript");
        return ids;
    }

    @Test
    void domEventClass_productionMode_namesNothingOfTheJava() {
        Options production = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(OffsetEvent.class)), null)
                .withFrontendDirectory(frontendFolder).withProductionMode(true);
        String content = new TaskGenerateJsDefinitions(production)
                .getFileContent();

        assertTrue(content.contains("window.Vaadin.Flow.jsSnippets[\""
                + BundledEventData.getFunctionId(OFFSET_EXPRESSION) + "\"]"),
                "the value should still be in the bundle: " + content);
        assertFalse(content.contains(OffsetEvent.class.getName()),
                "a production bundle should not tell a browser what declared the value: "
                        + content);
    }

    @Test
    void definitionThatCanNotWork_isLeftOutWithoutFailingTheBuild()
            throws NoSuchMethodException {
        // A bad name would be a syntax error that breaks every function in
        // the module, and the definition may be in an add-on that the
        // application can not fix, so it is left out and fails when used
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(TaskGenerateJsDefinitions.class))
                    .thenReturn(logger);

            TaskGenerateJsDefinitions.Rendered rendered = TaskGenerateJsDefinitions
                    .render(List.of(InvalidNameJs.class, LoggerJs.class),
                            List.of(), false);
            // A build renders the file more than once, and logs what is
            // wrong only where it writes the file
            Mockito.verifyNoInteractions(logger);
            String content = rendered.content();
            assertFalse(content.contains("function (class)"), content);
            assertTrue(
                    content.contains(JsCall.functionId(LoggerJs.class
                            .getMethod("createLogger", String.class))),
                    "the other definitions should still be generated: "
                            + content);

            rendered.issues().log();
        }

        verify(logger).error(argThat((String message) -> message
                .contains(" - " + InvalidNameJs.class.getName() + ": ")));
        verify(logger, times(1)).error(anyString());
    }

    @Test
    void generatedFile_developmentMode_namesWhatDeclaredTheJavaScript()
            throws ExecutionFailedException {
        // Which is what a message about a call says instead of a hash, and is
        // of no use to a browser running the application
        task.execute();
        String content = task.getFileContent();

        assertTrue(content.contains(NAMES_REGISTRY),
                "the registry a name is assigned into has to be there, or the module throws: "
                        + content);
        assertTrue(content.contains("window.Vaadin.Flow.jsDefinitionNames[\""
                + JsCall.functionId(GREETING_EXPRESSION, 1, false) + "\"] = \""
                + GreeterJs.class.getName() + ".showGreeting/1\";"),
                "and the name should be registered next to the function: "
                        + content);
    }

    @Test
    void updateJsDefinitions_writesTheNamesAndWhatHoldsThem()
            throws IOException {
        // Into a file that a build wrote before names were rendered at all
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        generated.getParentFile().mkdirs();
        Files.writeString(generated.toPath(), TaskGenerateJsDefinitions
                .renderFileContent(List.of(GreeterJs.class), false));

        List<Class<?>> missing = TaskGenerateJsDefinitions
                .updateJsDefinitions(options, List.of(CounterJs.class));

        assertTrue(missing.isEmpty());
        String written = Files.readString(generated.toPath());
        assertTrue(written.contains(NAMES_REGISTRY),
                "the registry the names are assigned into should be added to a file that has none: "
                        + written);
        assertTrue(
                written.indexOf(NAMES_REGISTRY) < written
                        .indexOf("window.Vaadin.Flow.jsDefinitionNames[\""),
                "and it should come before the name it holds: " + written);
        assertTrue(written.contains("window.Vaadin.Flow.jsDefinitionNames[\""
                + JsCall.functionId(COUNT_EXPRESSION, 1, false) + "\"] = \""
                + CounterJs.class.getName() + ".count/1\";"),
                "the name of what was asked for should be in the file: "
                        + written);
        assertTrue(
                written.contains(
                        JsCall.functionId(GREETING_EXPRESSION, 1, false)),
                "and what the file held should still be in it: " + written);
    }

    @Test
    void updateJsDefinitions_intoAFileWithoutTheirRegistries_addsThem()
            throws IOException {
        // A file that a build wrote before snippets and functions that get
        // the execution context were generated at all
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        generated.getParentFile().mkdirs();
        Files.writeString(generated.toPath(), TaskGenerateJsDefinitions
                .renderFileContent(List.of(GreeterJs.class), true)
                .replace(SNIPPETS_REGISTRY + System.lineSeparator(), "")
                .replace(CONTEXT_REGISTRY + System.lineSeparator(), ""));

        TaskGenerateJsDefinitions.updateJsDefinitions(options,
                List.of(LoggerJs.class, StopperJs.class));

        String written = Files.readString(generated.toPath());
        assertTrue(written.contains(SNIPPETS_REGISTRY),
                "the registry should be added to a file that has none: "
                        + written);
        assertTrue(
                written.indexOf(SNIPPETS_REGISTRY) < written
                        .indexOf("window.Vaadin.Flow.jsSnippets[\""),
                "and it should come before the snippets it holds: " + written);
        assertTrue(written.indexOf(CONTEXT_REGISTRY) >= 0
                && written.indexOf(CONTEXT_REGISTRY) < written.indexOf(
                        "window.Vaadin.Flow.jsDefinitionsWithExecutionContext[\""),
                "the registry of functions that get the context should be added before them: "
                        + written);
    }

    @Test
    void updateJsDefinitions_nothingMissing_leavesTheFileAlone()
            throws IOException {
        // The same file a build writes: everything it is asked for is in it,
        // names and all, so there is nothing to add
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        generated.getParentFile().mkdirs();
        String carried = TaskGenerateJsDefinitions
                .renderFileContent(List.of(GreeterJs.class), true);
        Files.writeString(generated.toPath(), carried);

        TaskGenerateJsDefinitions.updateJsDefinitions(options,
                List.of(GreeterJs.class));

        assertEquals(carried, Files.readString(generated.toPath()),
                "a definition the file carries should not be written into it again");
    }

    @Test
    void generatedFile_productionMode_namesNothingOfTheJava() {
        String content = new TaskGenerateJsDefinitions(
                options.withProductionMode(true)).getFileContent();

        assertFalse(content.contains(GreeterJs.class.getName()),
                "a production bundle should not tell a browser what declared the JavaScript: "
                        + content);
        assertFalse(content.contains("showGreeting"),
                "and not what the methods are called either: " + content);
    }

    @Test
    void definitionOfMethodsWithoutExpression_registersCallsOfTheElementMethods()
            throws ExecutionFailedException {
        task.execute();
        String content = task.getFileContent();

        String expression = "return this.showPopover($0, ...$1);";
        assertTrue(
                content.contains("window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(expression, 2, true)
                        + "\"] = async function ($0, ...$1) {"
                        + System.lineSeparator() + expression),
                "a method without @JsExpression should call the method of the same name, with the variadic tail spread: "
                        + content);
    }

    @Test
    void updateJsDefinitions_fileNotWritable_answersWithWhatItDoesNotCarry()
            throws ExecutionFailedException {
        // A file that carries one of the two interfaces, and a folder nothing
        // can be written into
        task.execute();
        File generatedFolder = FrontendUtils
                .getFrontendGeneratedFolder(frontendFolder);
        assumeTrue(generatedFolder.setWritable(false),
                "the folder has to be made read only for this");

        try {
            List<Class<?>> missing = TaskGenerateJsDefinitions
                    .updateJsDefinitions(options,
                            List.of(GreeterJs.class, CounterJs.class));

            assertEquals(List.of(CounterJs.class), missing,
                    "the interface the file carries is not missing because the write failed");
        } finally {
            generatedFolder.setWritable(true);
        }
    }

    @Test
    void findMissingFromGeneratedFile_answersForWhatTheFileCarries()
            throws ExecutionFailedException, IOException {
        task.execute();
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        String carried = Files.readString(generated.toPath());

        assertTrue(
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(options,
                        List.of(GreeterJs.class)).isEmpty(),
                "the file was written from this interface");

        // The JavaScript it declared before it was shortened: the browser
        // would keep running the extra statement
        Files.writeString(generated.toPath(),
                carried.replace("window.alert({ text: $0, kind: 'greeting' })",
                        "window.alert($0)"));
        assertEquals(List.of(GreeterJs.class),
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(options,
                        List.of(GreeterJs.class)),
                "another version of the declarations is not the declarations");

        Files.delete(generated.toPath());
        assertEquals(List.of(GreeterJs.class),
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(options,
                        List.of(GreeterJs.class)),
                "no file carries nothing");
    }

    @Test
    void updateJsDefinitions_writesWhatIsAskedForBesideWhatTheFileHolds()
            throws ExecutionFailedException, IOException {
        // A file written before the other interface was annotated: nothing has
        // scanned for it, and what the file holds has to stay in it
        task.execute();
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);

        List<Class<?>> missing = TaskGenerateJsDefinitions
                .updateJsDefinitions(options, List.of(CounterJs.class));

        assertTrue(missing.isEmpty());
        String written = Files.readString(generated.toPath());
        assertTrue(
                written.contains(JsCall.functionId(COUNT_EXPRESSION, 1, false)),
                "the interface that was asked for should be in the file: "
                        + written);
        assertTrue(
                written.contains(
                        JsCall.functionId(GREETING_EXPRESSION, 1, false)),
                "what the file held should still be in it: " + written);
        assertTrue(
                written.indexOf("import.meta.hot") > written
                        .indexOf(JsCall.functionId(COUNT_EXPRESSION, 1, false)),
                "and what was added should be part of the module: " + written);
    }

    @Test
    void updateJsDefinitions_fileWrittenByAnotherVersion_keepsWhatItHolds()
            throws IOException {
        // What a file written by another version of this class looks like:
        // functions a browser has, and nothing this one recognizes to write
        // around
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        generated.getParentFile().mkdirs();
        Files.writeString(generated.toPath(),
                "window.Vaadin.Flow.jsDefinitions = {\n  \"fromsomewhereelse\": async function () {}\n};\n");

        List<Class<?>> missing = TaskGenerateJsDefinitions
                .updateJsDefinitions(options, List.of(CounterJs.class));

        assertTrue(missing.isEmpty());
        String written = Files.readString(generated.toPath());
        assertTrue(written.contains("fromsomewhereelse"),
                "a function a browser has should not be taken out of the file: "
                        + written);
        assertTrue(
                written.contains(JsCall.functionId(COUNT_EXPRESSION, 1, false)),
                "and the one that was asked for should be in it: " + written);
    }

    @Test
    void updateJsDefinitions_oneMethodEdited_writesOnlyThatFunction()
            throws ExecutionFailedException, IOException {
        // An interface of two methods, of which one declares something else
        // than what the file was written with
        task.execute();
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        String unchanged = "window.Vaadin.Flow.jsDefinitions[\""
                + JsCall.functionId("window.alert('Hello')", 0, false) + "\"]";
        Files.writeString(generated.toPath(),
                Files.readString(generated.toPath()).replace(
                        GREETING_EXPRESSION, "window.alert('what it was')"));

        TaskGenerateJsDefinitions.updateJsDefinitions(options,
                List.of(GreeterJs.class));

        String written = Files.readString(generated.toPath());
        assertEquals(1, countOf(written, unchanged),
                "the method that was not edited should not be written again: "
                        + written);
        assertTrue(written.contains(GREETING_EXPRESSION),
                "and the edited one should be in the file: " + written);
    }

    private static int countOf(String content, String value) {
        return content.split(Pattern.quote(value), -1).length - 1;
    }

    @Test
    void getFileContent_scansDefinitionsOfBothKinds() {
        Options scanning = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(GreeterJs.class, LoggerJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(true);

        String content = new TaskGenerateJsDefinitions(scanning)
                .getFileContent();

        assertEquals(
                TaskGenerateJsDefinitions.renderFileContent(
                        List.of(GreeterJs.class, LoggerJs.class), false),
                content);
    }

    @Test
    void acceptsItsOwnUpdate() throws ExecutionFailedException {
        task.execute();
        String content = task.getFileContent();

        assertTrue(content.contains("import.meta.hot.accept()"),
                "the file should accept its own update, or writing it again while the application runs is ignored by the browser instead of replacing the module: "
                        + content);
    }

    @Test
    void getFileContent_noClassFinder_saysWhatItIsFor() {
        // The options a caller that writes the file again while the
        // application runs builds: it knows the definitions, so it has nothing
        // to scan with, and going through the generating side is a mistake
        // that should say so
        Options withoutAClassFinder = new Options(mock(Lookup.class), null,
                null).withFrontendDirectory(frontendFolder);

        assertTrue(
                assertThrows(NullPointerException.class,
                        () -> new TaskGenerateJsDefinitions(withoutAClassFinder)
                                .getFileContent())
                        .getMessage().contains("scan"));
    }

    @Test
    void writesTheFileTheBootstrapImports() throws ExecutionFailedException {
        task.execute();

        assertTrue(
                new File(new File(frontendFolder, GENERATED),
                        JS_DEFINITIONS_FILE_NAME).exists(),
                "the generated file should be where the bootstrap imports it from");
    }

    @JsDefinition
    @JsStringFallback
    public interface TitleFallbacks extends JsInvokers {
        @JsExpression("document.title = $0")
        void setTitle(Object title);
    }

    @JsDefinition
    @JsStringFallback
    public interface FocusFallbacks extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsDefinition
    @JsStringFallback
    public interface VariadicFallbacks extends JsInvokers {
        @JsExpression("console.log(...$0)")
        void log(Object... values);
    }

    @Test
    void stringFallbacks_areListedByNameForTheServer() throws Exception {
        File resources = new File(temporaryFolder, "resources");
        Options withFallbacks = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(TitleFallbacks.class,
                        FocusFallbacks.class, GreeterJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withBuildResultFolders(new File(temporaryFolder, "webapp"),
                        resources);
        TaskGenerateJsDefinitions fallbackTask = new TaskGenerateJsDefinitions(
                withFallbacks);

        fallbackTask.execute();

        File list = new File(resources, Constants.JS_STRING_FALLBACKS_FILE);
        assertEquals(
                List.of(FocusFallbacks.class.getName(),
                        TitleFallbacks.class.getName()),
                JacksonUtils.getMapper().readTree(list).valueStream()
                        .map(JsonNode::asString).toList());
        assertTrue(
                fallbackTask.getFileContent()
                        .contains(JsStringFallbacks.functionId(
                                TitleFallbacks.class,
                                TitleFallbacks.class.getMethod("setTitle",
                                        Object.class))),
                "a fallback is a definition, so its function is in the bundle");
    }

    // Only extended, so not annotated
    public interface FocusableJs extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsDefinition
    public interface PlainFocusJs extends FocusableJs {
    }

    @JsDefinition
    @JsStringFallback
    public interface InheritedFocusFallbacks extends FocusableJs {
    }

    @Test
    void stringFallbackCall_seesTheElementAfterTheArgumentsLikeTheString()
            throws Exception {
        String content = TaskGenerateJsDefinitions.renderFileContent(
                List.of(FocusFallbacks.class, TitleFallbacks.class), true);

        // Element.executeJs(String) runs the string with the element as `this`
        // and as $<argument count>, so a string with no arguments can use $0
        assertTrue(
                content.contains("  return (async function ($0) {"
                        + System.lineSeparator() + "this.focus()"
                        + System.lineSeparator() + "  }).call(this, this);"),
                content);
        assertTrue(
                content.contains("  return (async function ($1) {"
                        + System.lineSeparator() + "document.title = $0"
                        + System.lineSeparator() + "  }).call(this, this);"),
                content);
    }

    @Test
    void stringFallbackCall_hasAFunctionOfItsOwn() throws Exception {
        // Both inherit the method from the same interface
        String fallback = JsStringFallbacks.functionId(
                InheritedFocusFallbacks.class,
                InheritedFocusFallbacks.class.getMethod("focus"));
        String plain = JsStringFallbacks.functionId(PlainFocusJs.class,
                PlainFocusJs.class.getMethod("focus"));

        assertNotEquals(plain, fallback,
                "the fallback is generated differently, so it must not replace"
                        + " the function of a definition with the same JavaScript");
        String content = TaskGenerateJsDefinitions.renderFileContent(
                List.of(InheritedFocusFallbacks.class, PlainFocusJs.class),
                true);
        assertTrue(content.contains("[\"" + plain + "\"] = async function () {"
                + System.lineSeparator() + "this.focus()"), content);
        assertTrue(content.contains("[\"" + fallback
                + "\"] = async function () {" + System.lineSeparator()
                + "  return (async function ($0) {"), content);
    }

    @Test
    void noStringFallbacks_removesAListLeftBehind() throws Exception {
        File resources = new File(temporaryFolder, "resources");
        File list = new File(resources, Constants.JS_STRING_FALLBACKS_FILE);
        list.getParentFile().mkdirs();
        Files.writeString(list.toPath(), "[\"com.example.Removed\"]");
        options.withBuildResultFolders(new File(temporaryFolder, "webapp"),
                resources);

        task.execute();

        assertFalse(list.exists());
    }

    @Test
    void stringFallback_thatCanNotMatchAStringCall_failsTheBuild() {
        File resources = new File(temporaryFolder, "resources");
        Options withVariadic = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(VariadicFallbacks.class)), null)
                .withFrontendDirectory(frontendFolder).withBuildResultFolders(
                        new File(temporaryFolder, "webapp"), resources);

        ExecutionFailedException exception = assertThrows(
                ExecutionFailedException.class,
                () -> new TaskGenerateJsDefinitions(withVariadic).execute());

        assertTrue(exception.getMessage().contains("log"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("variadic"),
                exception.getMessage());
    }

    @Test
    void updateStringFallbacks_listsNewlyMarkedAndDropsNoLongerMarked()
            throws Exception {
        File resources = new File(temporaryFolder, "resources");
        File list = new File(resources, Constants.JS_STRING_FALLBACKS_FILE);
        list.getParentFile().mkdirs();
        // GreeterJs stands for an interface whose annotation was removed
        Files.writeString(list.toPath(), "[\"" + GreeterJs.class.getName()
                + "\", \"" + TitleFallbacks.class.getName() + "\"]");

        boolean affected = TaskGenerateJsDefinitions.updateStringFallbacks(
                resources, Set.of(GreeterJs.class, FocusFallbacks.class));

        assertTrue(affected);
        assertEquals(
                List.of(FocusFallbacks.class.getName(),
                        TitleFallbacks.class.getName()),
                JacksonUtils.getMapper().readTree(list).valueStream()
                        .map(JsonNode::asString).toList());
    }

    @Test
    void updateStringFallbacks_interfaceAListedOneExtends_affected()
            throws Exception {
        File resources = new File(temporaryFolder, "resources");
        File list = new File(resources, Constants.JS_STRING_FALLBACKS_FILE);
        list.getParentFile().mkdirs();
        String listed = "[\"" + InheritedFocusFallbacks.class.getName() + "\"]";
        Files.writeString(list.toPath(), listed);

        assertTrue(
                TaskGenerateJsDefinitions.updateStringFallbacks(resources,
                        Set.of(FocusableJs.class)),
                "what the listed interface inherits changed");
        assertEquals(listed, Files.readString(list.toPath()));
    }

    @Test
    void updateStringFallbacks_unrelatedClass_listLeftAlone() throws Exception {
        File resources = new File(temporaryFolder, "resources");

        boolean affected = TaskGenerateJsDefinitions
                .updateStringFallbacks(resources, Set.of(PopoverJs.class));

        assertFalse(affected);
        assertFalse(new File(resources, Constants.JS_STRING_FALLBACKS_FILE)
                .exists());
    }

    @JsDefinition
    @JsStringFallback(filters = "event.key === 'Escape'", eventData = "event.target.value.trim().length")
    public interface EventFallbacks extends JsSnippets {
    }

    @Test
    void stringFallbackFiltersAndEventData_areBundledLikeEventAnnotations() {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(EventFallbacks.class), true);

        for (String expression : List.of("event.key === 'Escape'",
                "event.target.value.trim().length")) {
            assertTrue(content.contains("window.Vaadin.Flow.jsSnippets[\""
                    + BundledEventData.getFunctionId(expression)
                    + "\"] = function () {"), content);
            assertTrue(content.contains(expression), content);
        }
    }

    @Test
    void render_listsTheFunctionsOfStringFallbacksWithWhatDeclaresThem()
            throws Exception {
        Map<String, String> expected = new HashMap<>();
        expected.put(
                JsStringFallbacks.functionId(InheritedFocusFallbacks.class,
                        InheritedFocusFallbacks.class.getMethod("focus")),
                InheritedFocusFallbacks.class.getName());
        Stream.of("event.key === 'Escape'", "event.target.value.trim().length")
                .forEach(expression -> expected.put(
                        BundledEventData.getFunctionId(expression),
                        EventFallbacks.class.getName()));

        // A bundle is checked against these, so one without the functions of
        // the fallbacks would be taken as carrying everything
        TaskGenerateJsDefinitions.Rendered rendered = TaskGenerateJsDefinitions
                .render(List.of(InheritedFocusFallbacks.class,
                        EventFallbacks.class), List.of(), false);

        assertEquals(expected, rendered.functionIds());
    }

    @Test
    void updateJsDefinitions_stringFallbackListingNewEventData_addsTheirFunctions()
            throws IOException {
        // A class change that lists other filters and event data, with no
        // method that changed
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        generated.getParentFile().mkdirs();
        Files.writeString(generated.toPath(), TaskGenerateJsDefinitions
                .renderFileContent(List.of(GreeterJs.class), true));
        assertEquals(List.of(EventFallbacks.class),
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(options,
                        List.of(EventFallbacks.class)),
                "the file has no function for what the interface lists");

        List<Class<?>> missing = TaskGenerateJsDefinitions
                .updateJsDefinitions(options, List.of(EventFallbacks.class));

        assertTrue(missing.isEmpty());
        String written = Files.readString(generated.toPath());
        for (String expression : List.of("event.key === 'Escape'",
                "event.target.value.trim().length")) {
            String functionId = BundledEventData.getFunctionId(expression);
            assertTrue(written.contains("window.Vaadin.Flow.jsSnippets[\""
                    + functionId + "\"] = function () {"), written);
            assertTrue(
                    written.contains("window.Vaadin.Flow.jsDefinitionNames[\""
                            + functionId + "\"]"),
                    written);
        }
        assertTrue(
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(options,
                        List.of(EventFallbacks.class)).isEmpty(),
                "the file now has a function for everything listed");

        TaskGenerateJsDefinitions.updateJsDefinitions(options,
                List.of(EventFallbacks.class));
        assertEquals(written, Files.readString(generated.toPath()),
                "a second update should add nothing");
    }

    @Test
    void importingDefinition_loadsItsModulesWhenCalled()
            throws NoSuchMethodException {
        ClassFinder classFinder = mock(ClassFinder.class);
        when(classFinder.getAnnotatedClasses(JsDefinition.class)).thenReturn(
                Set.of(ImportingJs.class, InheritingImportsJs.class));
        when(classFinder.getResource(
                Constants.RESOURCES_FRONTEND_DEFAULT + "/addon.js"))
                .thenReturn(TaskGenerateJsDefinitionsTest.class
                        .getResource("TaskGenerateJsDefinitionsTest.class"));
        when(classFinder.getResource(
                Constants.RESOURCES_FRONTEND_DEFAULT + "/addon.css"))
                .thenReturn(TaskGenerateJsDefinitionsTest.class
                        .getResource("TaskGenerateJsDefinitionsTest.class"));
        Options importingOptions = new Options(mock(Lookup.class), classFinder,
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(false);

        String content = new TaskGenerateJsDefinitions(importingOptions)
                .render().content();

        // Files of a jar, one with a query, a file of the project and an npm
        // package, each taken from the registry once however many annotations
        // name it, and every name given as a parameter in the order of the
        // modules
        String function = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsDefinitions[\"" + JsCall.functionId(
                        ImportingJs.class.getMethod("init", String.class))
                        + "\"] = async function ($0) {",
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules([\"Frontend/generated/jar-resources/addon.css?inline\", \"Frontend/generated/jar-resources/addon.js\", \"Frontend/project.js\", \"@vaadin/tooltip\"]);",
                "  return (async function (addonStyles, init, refresh, project, projectModule, tooltip) {",
                "{", "init(this, project, projectModule, tooltip, $0);", "}",
                "  }).call(this, $modules[0][\"default\"], $modules[1][\"init\"], $modules[1][\"refresh\"], $modules[2][\"default\"], $modules[2], $modules[3]);",
                "};");
        assertTrue(content.contains(function),
                "the modules should be taken from the registry: " + content);
        // Once for each definition: the inherited method keeps the imports of
        // the interface that declares it
        assertEquals(2, content.split(Pattern.quote(function), -1).length - 1,
                "the inherited method is the function of the interface that declares it: "
                        + content);
        // The chunks of the views load the modules, as for @JsModule
        assertFalse(
                Pattern.compile("^import ", Pattern.MULTILINE).matcher(content)
                        .find(),
                "the definitions should load no module themselves: " + content);
        assertFalse(content.contains("import("),
                "a call should load no module: " + content);
    }

    @Test
    void importingSnippet_takesItsModulesWhenEvaluatedAndStaysSynchronous()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(ImportingSnippetsJs.class), false);

        // The modules are taken when the client evaluates the snippet with
        // its captures, and the function it returns is the one the invoker
        // calls, so its this and arguments are the invoker's
        String function = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsSnippets[\""
                        + JsCall.functionId(ImportingSnippetsJs.class
                                .getMethod("createFormatter", String.class))
                        + "\"] = function ($0) {",
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules([\"./format.js\", \"./project.js\"]);",
                "  return (function (formatter, format, project) {",
                "    return function (value) {",
                "return format(project, formatter, $0, value, this);", "    };",
                "  })($modules[0][\"default\"], $modules[1][\"format\"], $modules[1]);",
                "};");
        assertTrue(content.contains(function), content);
    }

    @Test
    void importingExecutionContextMethod_seesTheContextAndTheArguments()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(ImportingStopperJs.class), false);

        String function = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsDefinitionsWithExecutionContext[\""
                        + JsCall.functionId(ImportingStopperJs.class
                                .getMethod("stop", String.class))
                        + "\"] = async function ($executionContext, $0) {",
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules([\"./project.js\"]);",
                "  return (async function (project) {", "{",
                "project.stop($executionContext, $0);", "}",
                "  }).call(this, $modules[0]);", "};");
        assertTrue(content.contains(function),
                "the context and the arguments should be seen from the function around the expression: "
                        + content);
    }

    @Test
    void importingElementMethod_callsItInTheFunctionAroundTheExpression()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions.renderFileContent(
                List.of(ImportingElementMethodJs.class), false);

        String function = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(ImportingElementMethodJs.class
                                .getMethod("refresh", String.class))
                        + "\"] = async function ($0) {",
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules([\"./project.js\"]);",
                "  return (async function (project) {", "{",
                "return this.refresh($0);", "}",
                "  }).call(this, $modules[0]);", "};");
        assertTrue(content.contains(function), content);
    }

    @Test
    void moduleDefinition_callsTheExportWithTheRegisteredModuleAsThis()
            throws NoSuchMethodException {
        String content = TaskGenerateJsDefinitions
                .renderFileContent(List.of(ConnectorJs.class), false);

        String function = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(ConnectorJs.class
                                .getMethod("initLazy", String.class))
                        + "\"] = async function ($0) {",
                // Awaits nothing, so the export runs before the calls that
                // follow
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules([\"./connector.js\", \"./project.js\"]);",
                "  return (async function (project) {", "{",
                "return this.initLazy($0);", "}",
                "  }).call($modules[0], $modules[1]);", "};");
        assertTrue(content.contains(function), content);
        // Importing only the module, as a connector typically does
        String onlyModule = TaskGenerateJsDefinitions
                .renderFileContent(List.of(OnlyModuleConnectorJs.class), false);
        String onlyModuleFunction = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsDefinitions[\""
                        + JsCall.functionId(OnlyModuleConnectorJs.class
                                .getMethod("initLazy", String.class))
                        + "\"] = async function ($0) {",
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules([\"./connector.js\"]);",
                "  return (async function () {", "{",
                "return this.initLazy($0);", "}", "  }).call($modules[0]);",
                "};");
        assertTrue(onlyModule.contains(onlyModuleFunction), onlyModule);
        // What the function looks its modules up with has to be there, or
        // every call fails
        assertTrue(content.contains(
                "window.Vaadin.Flow.jsDefinitionModules = window.Vaadin.Flow.jsDefinitionModules || {};"),
                content);
        assertTrue(content.contains(
                "window.Vaadin.Flow.getJsDefinitionModules = window.Vaadin.Flow.getJsDefinitionModules || function (keys) {"),
                content);
    }

    @Test
    void unregisteredModule_errorSaysWhyForTheMode() {
        String production = TaskGenerateJsDefinitions
                .renderFileContent(List.of(ConnectorJs.class), false);
        assertTrue(production.contains("no view shown so far"), production);
        assertFalse(production.contains("A restart registers it"), production);

        // Development registers every module it finds when the application
        // starts, so no view is missing it
        String development = TaskGenerateJsDefinitions
                .renderFileContent(List.of(ConnectorJs.class), true);
        assertTrue(development.contains("A restart registers it"), development);
        assertFalse(development.contains("no view shown so far"), development);
    }

    @Test
    void execute_listsTheModulesTheFunctionsImport()
            throws ExecutionFailedException, IOException {
        Files.writeString(new File(frontendFolder, "format.js").toPath(), "");
        Options importingOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(
                        Set.of(ImportingJs.class, ImportingSnippetsJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(false);

        new TaskGenerateJsDefinitions(importingOptions).execute();

        File idsFile = new File(new File(frontendFolder, GENERATED),
                TaskGenerateJsDefinitions.FUNCTION_IDS_FILE_NAME);
        JsonNode written = JacksonUtils.getMapper()
                .readTree(Files.readString(idsFile.toPath()));
        // As the file imports them, which is what vite.generated.ts hashes,
        // those of snippets too
        assertEquals(
                List.of("@vaadin/tooltip", "Frontend/addon.css",
                        "Frontend/addon.js", "Frontend/format.js",
                        "Frontend/project.js"),
                JacksonUtils
                        .<JsonNode> stream((ArrayNode) written
                                .get(TaskGenerateJsDefinitions.IMPORTS_KEY))
                        .map(JsonNode::asString).toList());
    }

    @Test
    void dynamicImportOfAFile_resolvedLikeJsDefinitionImport()
            throws ExecutionFailedException, IOException,
            NoSuchMethodException {
        ClassFinder classFinder = mock(ClassFinder.class);
        when(classFinder.getAnnotatedClasses(JsDefinition.class)).thenReturn(
                Set.of(DynamicImportJs.class, DynamicImportInvokerJs.class,
                        AnnotatedAndDynamicImportJs.class));
        when(classFinder.getResource(
                Constants.RESOURCES_FRONTEND_DEFAULT + "/addon/dyn.js"))
                .thenReturn(TaskGenerateJsDefinitionsTest.class
                        .getResource("TaskGenerateJsDefinitionsTest.class"));
        Options importingOptions = new Options(mock(Lookup.class), classFinder,
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(false);

        new TaskGenerateJsDefinitions(importingOptions).execute();

        String content = Files
                .readString(new File(new File(frontendFolder, GENERATED),
                        JS_DEFINITIONS_FILE_NAME).toPath());
        // A file of a jar, from where the build copies it
        assertTrue(content.contains(String.join(
                System.lineSeparator(),
                "window.Vaadin.Flow.jsSnippets[\""
                        + JsCall.functionId(DynamicImportJs.class
                                .getMethod("loadAddon"))
                        + "\"] = function () {",
                "  return function () {",
                "return import('Frontend/generated/jar-resources/addon/dyn.js');")),
                content);
        assertTrue(content.contains(
                "await import('Frontend/generated/jar-resources/addon/dyn.js'); this.ready = true;"),
                content);
        // A file of the project
        assertTrue(content.contains("return import(\"Frontend/project.js\");"),
                content);
        assertTrue(content.contains(
                "addon.run(await import('Frontend/generated/jar-resources/addon/dyn.js'));"),
                content);

        // Hashed as the modules of @JsDefinitionImport are, with them
        JsonNode ids = JacksonUtils.getMapper().readTree(
                Files.readString(new File(new File(frontendFolder, GENERATED),
                        TaskGenerateJsDefinitions.FUNCTION_IDS_FILE_NAME)
                        .toPath()));
        assertEquals(
                List.of("Frontend/addon.js",
                        "Frontend/generated/jar-resources/addon/dyn.js",
                        "Frontend/project.js"),
                JacksonUtils
                        .<JsonNode> stream((ArrayNode) ids
                                .get(TaskGenerateJsDefinitions.IMPORTS_KEY))
                        .map(JsonNode::asString).toList());
    }

    @Test
    void dynamicImportOfAFileNotFound_failsTheBuildNamingTheInterfaceAndMethod() {
        Options importingOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(MissingDynamicImportJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(true);

        ExecutionFailedException exception = assertThrows(
                ExecutionFailedException.class,
                new TaskGenerateJsDefinitions(importingOptions)::execute);

        String message = exception.getMessage();
        assertTrue(message.contains(MissingDynamicImportJs.class.getName()
                + " (method load): the module './missing/dyn.js' that it"
                + " imports with import() in @JsExpression can not be found"),
                message);
        assertTrue(message.contains(Constants.RESOURCES_FRONTEND_DEFAULT),
                message);
        assertFalse(new File(new File(frontendFolder, GENERATED),
                JS_DEFINITIONS_FILE_NAME).exists());
    }

    @JsDefinition
    @JsConnectorModule("./connector.js")
    public interface ConnectorModuleJs extends JsInvokers {
        void doSomething(String a);
    }

    @JsDefinition
    @JsConnectorModule(value = "./connector.js", name = "$other")
    public interface SameModuleConnectorJs extends JsInvokers {
        void doSomethingElse();
    }

    @JsDefinition
    @JsConnectorModule("./missing/connector.js")
    public interface MissingConnectorJs extends JsInvokers {
    }

    @Test
    void connectorModule_rendersOneInitializerPerModuleUnderTheServerId()
            throws IOException {
        Files.writeString(new File(frontendFolder, "connector.js").toPath(),
                "");
        Options connectorOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(ConnectorModuleJs.class,
                        SameModuleConnectorJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(true);

        TaskGenerateJsDefinitions.Rendered rendered = new TaskGenerateJsDefinitions(
                connectorOptions).render();

        // The name is a capture, so connectors of the same module with other
        // names share the function
        String functionId = JsConnectors.getInitializerFunctionId(
                ConnectorModuleJs.class.getAnnotation(JsConnectorModule.class));
        String function = String.join(System.lineSeparator(),
                "window.Vaadin.Flow.jsSnippets[\"" + functionId
                        + "\"] = function ($0) {",
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules([\"Frontend/connector.js\"]);",
                "  return (function (Connector) {", "    return function () {",
                JsConnectors.INITIALIZER_EXPRESSION, "    };",
                "  })($modules[0][\"default\"]);", "};");
        String content = rendered.content();
        assertEquals(2, content.split(Pattern.quote(function), -1).length,
                "the initializer should be written once: " + content);
        assertTrue(rendered.functionIds().containsKey(functionId),
                "the bundle should list the initializer, so a stale bundle is noticed");
        assertEquals(List.of("Frontend/connector.js"), rendered.imports());
        // The chunks reaching the definitions register the module
        assertEquals(
                Map.of(ConnectorModuleJs.class.getName(),
                        List.of("./connector.js"),
                        SameModuleConnectorJs.class.getName(),
                        List.of("./connector.js")),
                TaskGenerateJsDefinitions.collectModuleImports(List.of(
                        ConnectorModuleJs.class, SameModuleConnectorJs.class)));
    }

    @Test
    void connectorModuleSharedByTwoDefinitions_bothFoundInTheGeneratedFile()
            throws IOException, ExecutionFailedException {
        Files.writeString(new File(frontendFolder, "connector.js").toPath(),
                "");
        Options connectorOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(ConnectorModuleJs.class,
                        SameModuleConnectorJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(false);
        new TaskGenerateJsDefinitions(connectorOptions).execute();

        // The file has the initializer once, so a hotswap should not find
        // it missing for the definition it is not written next to
        assertEquals(List.of(),
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(
                        connectorOptions, List.of(ConnectorModuleJs.class,
                                SameModuleConnectorJs.class)));
    }

    @Test
    void connectorModuleAddedByAHotswap_definitionFoundMissing()
            throws IOException, ExecutionFailedException {
        Files.writeString(new File(frontendFolder, "connector.js").toPath(),
                "");
        Options connectorOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(ConnectorModuleJs.class)), null)
                .withFrontendDirectory(frontendFolder)
                .withProductionMode(false);
        new TaskGenerateJsDefinitions(connectorOptions).execute();
        // As written before the annotation was added: the functions of the
        // methods, but not the initializer
        File generated = new File(new File(frontendFolder, GENERATED),
                JS_DEFINITIONS_FILE_NAME);
        String functionId = JsConnectors.getInitializerFunctionId(
                ConnectorModuleJs.class.getAnnotation(JsConnectorModule.class));
        String content = Files.readString(generated.toPath());
        String nameLine = "window.Vaadin.Flow.jsDefinitionNames[\"" + functionId
                + "\"]";
        int start = content.indexOf(
                "window.Vaadin.Flow.jsSnippets[\"" + functionId + "\"]");
        int end = content.indexOf(System.lineSeparator(),
                content.indexOf(nameLine));
        Files.writeString(generated.toPath(),
                content.substring(0, start) + content.substring(end + 1));

        assertEquals(List.of(ConnectorModuleJs.class),
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(
                        connectorOptions, List.of(ConnectorModuleJs.class)),
                "the definition should be found missing, so that the initializer is written");
    }

    @Test
    void connectorModuleNotFound_failsTheBuildNamingTheInterface() {
        Options connectorOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(MissingConnectorJs.class)), null)
                .withFrontendDirectory(frontendFolder).withProductionMode(true);

        ExecutionFailedException exception = assertThrows(
                ExecutionFailedException.class,
                new TaskGenerateJsDefinitions(connectorOptions)::execute);

        String message = exception.getMessage();
        assertTrue(message.contains(MissingConnectorJs.class.getName()
                + " (method initializeConnector): the module"
                + " './missing/connector.js' that it imports with"
                + " @JsConnectorModule can not be found"), message);
    }

    @Test
    void dynamicImportInACommentOrString_leftAsWrittenAndNotChecked()
            throws ExecutionFailedException, IOException {
        Options importingOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(
                        Set.of(CommentedOrQuotedDynamicImportJs.class)),
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(true);

        new TaskGenerateJsDefinitions(importingOptions).execute();

        File generatedFolder = new File(frontendFolder, GENERATED);
        String content = Files.readString(
                new File(generatedFolder, JS_DEFINITIONS_FILE_NAME).toPath());
        assertTrue(content.contains("// import('./removed.js')"), content);
        assertTrue(content.contains("return \"import('./removed.js')\";"),
                content);
        JsonNode ids = JacksonUtils.getMapper()
                .readTree(Files.readString(new File(generatedFolder,
                        TaskGenerateJsDefinitions.FUNCTION_IDS_FILE_NAME)
                        .toPath()));
        assertFalse(ids.has(TaskGenerateJsDefinitions.IMPORTS_KEY),
                ids.toString());
    }

    static Stream<Arguments> dynamicImports() {
        return Stream.of(
                Arguments.of("return import('./a.js');",
                        "return import('Frontend/a.js');"),
                Arguments.of("return import(\"./a.js\");",
                        "return import(\"Frontend/a.js\");"),
                Arguments.of("return import(`./a.js`);",
                        "return import(`Frontend/a.js`);"),
                Arguments.of("return import ( './a.js' , { with: {} });",
                        "return import ( 'Frontend/a.js' , { with: {} });"),
                Arguments.of("return import(/* @vite-ignore */ './a.js');",
                        "return import(/* @vite-ignore */ 'Frontend/a.js');"),
                Arguments.of("return `${await import('./a.js')}`;",
                        "return `${await import('Frontend/a.js')}`;"),
                // Each, in order
                Arguments.of("import('./a.js'); import('./b.js');",
                        "import('Frontend/a.js'); import('Frontend/b.js');"),
                // What looks like a comment in a literal hides nothing
                Arguments.of(
                        "const url = `https://host`; return import('./a.js');",
                        "const url = `https://host`; return import('Frontend/a.js');"),
                // Not a literal ./ path
                Arguments.of("return import('Frontend/a.js');",
                        "return import('Frontend/a.js');"),
                Arguments.of("return import('lit');", "return import('lit');"),
                Arguments.of("return import(`./${$0}.js`);",
                        "return import(`./${$0}.js`);"),
                Arguments.of("return import(`./a\n.js`);",
                        "return import(`./a\n.js`);"),
                Arguments.of("return import('./a' + $0);",
                        "return import('./a' + $0);"),
                Arguments.of("return import('./a\\x2ejs');",
                        "return import('./a\\x2ejs');"),
                // Not an import
                Arguments.of("return loader.import('./a.js');",
                        "return loader.import('./a.js');"),
                Arguments.of("return reimport('./a.js');",
                        "return reimport('./a.js');"),
                Arguments.of("// return import('./a.js');\nreturn null;",
                        "// return import('./a.js');\nreturn null;"),
                // A quote in a comment opens no string
                Arguments.of("// don't\nreturn import('./a.js');",
                        "// don't\nreturn import('Frontend/a.js');"),
                Arguments.of("/* import('./a.js') */ return null;",
                        "/* import('./a.js') */ return null;"),
                Arguments.of("return \"import('./a.js')\";",
                        "return \"import('./a.js')\";"),
                Arguments.of("return `import('./a.js')`;",
                        "return `import('./a.js')`;"));
    }

    @ParameterizedTest
    @MethodSource("dynamicImports")
    void resolveDynamicImports_resolvesOnlyLiteralFileImports(String expression,
            String expected) {
        List<TaskGenerateJsDefinitions.DynamicImport> imports = TaskGenerateJsDefinitions
                .findDynamicImports(expression);

        // The build checks that the files of the same imports exist
        assertEquals(expected, TaskGenerateJsDefinitions.resolveDynamicImports(
                expression, imports, path -> "Frontend/" + path.substring(2)));
    }

    static Stream<Arguments> importsOnlyTheBuildResolves() {
        return Stream.of(Arguments.of("return import('./a.js');", true),
                Arguments.of("return import('../a.js');", true),
                // A package that only the build finds in node_modules
                Arguments.of("return import('lit');", true),
                Arguments.of("return import(\"@vaadin/a/b.js\");", true),
                Arguments.of("return import('/VAADIN/a.js');", false),
                Arguments.of("return import('https://example.com/a.js');",
                        false),
                Arguments.of("return import('http://example.com/a.js');",
                        false),
                Arguments.of(
                        "return import('data:text/javascript,export default 1');",
                        false),
                Arguments.of("return import('blob:https://example.com/x');",
                        false),
                Arguments.of("return import('HTTPS://example.com/a.js');",
                        false),
                // A module of a Vite plugin
                Arguments.of("return import('virtual:my-module');", true),
                Arguments.of("return import(`lit`);", true),
                Arguments.of("return import('file:///a.js');", true),
                // Protocol-relative, the browser loads it from the page scheme
                Arguments.of("return import('//cdn.example.com/x.js');", false),
                Arguments.of(
                        "return import(/* @vite-ignore */ '/VAADIN/a.js');",
                        false),
                // Computed, which the build resolves and the browser would
                // resolve against the page
                Arguments.of("return import(`./${$0}.js`);", true),
                Arguments.of("return import($0);", true),
                // The quote in the regular expression literal hides the import
                // from the blanking of strings
                Arguments.of(
                        "const s = $0.replace(/'/g, ''); return (await import('lit')).html;",
                        true),
                // A string compiled as a function can not use import.meta
                Arguments.of("return import.meta.url;", true),
                Arguments.of("return import.meta.env.DEV;", true),
                // Errs on the side of the bundle
                Arguments.of("// import('lit')\nreturn null;", true),
                Arguments.of("return $0.import(1) + myimport.meta;", false),
                Arguments.of("return 1;", false));
    }

    @Test
    void render_oneMethodImportsWhatOnlyTheBuildResolves_onlyThatMethodRequiresTheBundle()
            throws NoSuchMethodException {
        TaskGenerateJsDefinitions.Rendered rendered = TaskGenerateJsDefinitions
                .render(List.of(PartlyImportingJs.class), List.of(), true);

        assertEquals(
                Set.of(JsCall.functionId(
                        PartlyImportingJs.class.getMethod("loadLit"))),
                rendered.requiringBundle());
    }

    @Test
    void render_eventDataAndFilterUsingImportMeta_requireTheBundle() {
        TaskGenerateJsDefinitions.Rendered rendered = TaskGenerateJsDefinitions
                .render(List.of(), List.of(ImportMetaEvent.class), true);

        assertEquals(
                Set.of(BundledEventData.getFunctionId(
                        "import.meta.env.DEV && event.isTrusted")),
                rendered.requiringBundle());
        assertTrue(
                rendered.functionIds()
                        .containsKey(BundledEventData
                                .getFunctionId("event.detail.count + 1")),
                "the value runs as a string, so it is rendered but not kept on the bundle");
    }

    @DomEvent(value = "import-meta", filter = "import.meta.env.DEV && event.isTrusted")
    public static class ImportMetaEvent extends ComponentEvent<Component> {
        public ImportMetaEvent(Component source, boolean fromClient,
                @EventData("event.detail.count + 1") int count) {
            super(source, fromClient);
        }
    }

    @Test
    void findRequiringBundle_decidesPerFunctionAgainstTheGeneratedFile()
            throws IOException {
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        List<Class<?>> definitions = List.of(PartlyImportingJs.class);

        assertEquals(definitions,
                TaskGenerateJsDefinitions.findRequiringBundle(options,
                        definitions),
                "no file carries the function that needs the bundle");

        TaskGenerateJsDefinitions.updateJsDefinitions(options, definitions);
        String carried = Files.readString(generated.toPath());
        assertEquals(
                List.of(), TaskGenerateJsDefinitions
                        .findRequiringBundle(options, definitions),
                "the file carries both functions");

        Files.writeString(generated.toPath(),
                carried.replace("return 1;", "return 2;"));
        assertEquals(List.of(),
                TaskGenerateJsDefinitions.findRequiringBundle(options,
                        definitions),
                "only the function that runs as a string differs");

        Files.writeString(generated.toPath(),
                carried.replace("import('lit')", "import('lit-html')"));
        assertEquals(definitions,
                TaskGenerateJsDefinitions.findRequiringBundle(options,
                        definitions),
                "the function that needs the bundle differs");

        assertEquals(List.of(InvalidNameJs.class),
                TaskGenerateJsDefinitions.findRequiringBundle(options,
                        List.of(InvalidNameJs.class)),
                "one that renders nothing is not taken for one that runs as a string");
    }

    @Test
    void findFunctionsRunningWithoutBundle_leavesOutWhatNeedsTheBundle()
            throws NoSuchMethodException {
        assertEquals(
                Set.of(JsCall
                        .functionId(PartlyImportingJs.class.getMethod("one"))),
                TaskGenerateJsDefinitions.findFunctionsRunningWithoutBundle(
                        PartlyImportingJs.class));
    }

    @Test
    void findFunctionsRequiringBundle_leavesOutWhatRunsWithoutIt()
            throws NoSuchMethodException {
        assertEquals(
                Set.of(JsCall.functionId(
                        PartlyImportingJs.class.getMethod("loadLit"))),
                TaskGenerateJsDefinitions
                        .findFunctionsRequiringBundle(PartlyImportingJs.class));
    }

    @Test
    void findFunctionsRequiringBundle_connector_requiresItForEveryFunction()
            throws NoSuchMethodException {
        // Only the bundle creates the connector, so its calls can not run as
        // strings even though their JavaScript could
        assertEquals(Set.of(
                JsCall.functionId(ConnectorModuleJs.class
                        .getMethod("doSomething", String.class)),
                JsConnectors.getInitializerFunctionId(ConnectorModuleJs.class
                        .getAnnotation(JsConnectorModule.class))),
                TaskGenerateJsDefinitions
                        .findFunctionsRequiringBundle(ConnectorModuleJs.class));
        assertEquals(Set.of(), TaskGenerateJsDefinitions
                .findFunctionsRunningWithoutBundle(ConnectorModuleJs.class));
    }

    @JsDefinition
    @JsStringFallback
    public interface ImportingFallbacks extends JsInvokers {
        @JsExpression("return import('lit');")
        Object loadLit();
    }

    @Test
    void findFunctionsRequiringBundle_stringFallback_givesTheBuildIdentifier()
            throws NoSuchMethodException {
        // A fallback function has an identifier of its own, not the call's
        Method loadLit = ImportingFallbacks.class.getMethod("loadLit");
        Set<String> ids = TaskGenerateJsDefinitions
                .findFunctionsRequiringBundle(ImportingFallbacks.class);
        assertEquals(Set.of(JsStringFallbacks
                .functionId(ImportingFallbacks.class, loadLit)), ids);
        assertNotEquals(Set.of(JsCall.functionId(loadLit)), ids);
    }

    @Test
    void findImportingMissingModule_onlyWhatImportsAModuleNotFound() {
        assertEquals(List.of(MissingDynamicImportJs.class),
                TaskGenerateJsDefinitions.findImportingMissingModule(options,
                        List.of(PartlyImportingJs.class,
                                MissingDynamicImportJs.class)));
    }

    @Test
    void findFunctionsRunningWithoutBundle_eventType_leavesOutWhatNeedsTheBundle() {
        // ImportMetaEvent has an import.meta filter and a plain value
        assertEquals(
                Set.of(BundledEventData
                        .getFunctionId("event.detail.count + 1")),
                TaskGenerateJsDefinitions.findFunctionsRunningWithoutBundle(
                        ImportMetaEvent.class));
    }

    @ParameterizedTest
    @MethodSource("importsOnlyTheBuildResolves")
    void needsBundle_trueForEveryImportTheBrowserCannotLoadAndImportMeta(
            String expression, boolean expected) {
        assertEquals(expected,
                TaskGenerateJsDefinitions.needsBundle(expression), expression);
    }

    @Test
    void importOnATypeThatIsNotADefinition_failsTheBuild() {
        ClassFinder classFinder = mock(ClassFinder.class);
        when(classFinder.getAnnotatedClasses(JsDefinitionImport.class))
                .thenReturn(Set.of(NotADefinition.class, ImportingJs.class,
                        ImportingMixin.class));
        // Found only through the container when annotated twice
        when(classFinder
                .getAnnotatedClasses(JsDefinitionImport.Container.class))
                .thenReturn(Set.of(TwiceNotADefinition.class, ImportingJs.class,
                        ImportingMixin.class));
        Options reportingOptions = new Options(mock(Lookup.class), classFinder,
                null).withFrontendDirectory(frontendFolder)
                .withProductionMode(false);
        Logger logger = mock(Logger.class);
        ExecutionFailedException exception;
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(TaskGenerateJsDefinitions.class))
                    .thenReturn(logger);

            // As the check of a bundle renders it, which leaves failing to
            // the task that writes the file
            new TaskGenerateJsDefinitions(reportingOptions).render();

            exception = assertThrows(ExecutionFailedException.class,
                    new TaskGenerateJsDefinitions(reportingOptions)::execute);
        }

        // One entry listing both, sorted. An interface is reported by the
        // definitions it is wrong for.
        assertEquals(String.join(System.lineSeparator(),
                "Can not use @JsDefinitionImport on these classes"
                        + ", as the annotation works only on interfaces. Put it on the"
                        + " interface whose methods use the imported names: a"
                        + " definition that extends JsInvokers,"
                        + " JsModuleInvokers or JsSnippets, or an interface it"
                        + " extends.",
                " - " + NotADefinition.class.getName(),
                " - " + TwiceNotADefinition.class.getName()),
                exception.getMessage());
        verify(logger, never()).error(anyString());
    }

    @Test
    void updateJsDefinitions_importingDefinition_resolvesItsModules()
            throws ExecutionFailedException, IOException {
        task.execute();
        File generated = new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
        assertEquals(List.of(ImportingJs.class),
                TaskGenerateJsDefinitions.findMissingFromGeneratedFile(options,
                        List.of(ImportingJs.class)));

        TaskGenerateJsDefinitions.updateJsDefinitions(options,
                List.of(ImportingJs.class));

        assertTrue(Files.readString(generated.toPath())
                .contains("\"Frontend/project.js\""));
        assertTrue(TaskGenerateJsDefinitions.findMissingFromGeneratedFile(
                options, List.of(ImportingJs.class)).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void moduleNotFound_failsTheBuildNamingTheInterfaceMethodsAndModule(
            boolean productionMode) throws Exception {
        // Found as Vite finds it, with an extension it tries
        Files.writeString(new File(frontendFolder, "mixin.ts").toPath(), "");
        Options importingOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(MissingModuleJs.class)), null)
                .withFrontendDirectory(frontendFolder)
                .withProductionMode(productionMode);
        Logger logger = mock(Logger.class);
        ExecutionFailedException exception;
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(TaskGenerateJsDefinitions.class))
                    .thenReturn(logger);

            // As the check of a bundle renders it, which leaves failing to
            // the task that writes the file
            new TaskGenerateJsDefinitions(importingOptions).render();

            exception = assertThrows(ExecutionFailedException.class,
                    new TaskGenerateJsDefinitions(importingOptions)::execute);
        }

        // Once for the definition and module, naming both methods
        String message = exception.getMessage();
        assertTrue(message.contains(
                MissingModuleJs.class.getName() + " (methods init, start)"),
                message);
        assertTrue(message.contains("'./missing.js'"), message);
        assertTrue(message.contains(frontendFolder.getPath()), message);
        assertFalse(message.contains("mixin"), message);
        verify(logger, never()).error(anyString());
        // Nor is a file written that the frontend build would stop on
        assertFalse(new File(new File(frontendFolder, GENERATED),
                JS_DEFINITIONS_FILE_NAME).exists());
    }

    static Stream<Arguments> definitionsImportingAMissingModule() {
        return Stream.of(
                // Runs this.initLazy(), with the module that is not found as
                // this
                Arguments.of(MissingThisModuleJs.class, "initLazy"),
                Arguments.of(MissingModuleSnippetsJs.class, "createFormatter"));
    }

    @ParameterizedTest
    @MethodSource("definitionsImportingAMissingModule")
    void moduleOfDefinitionNotFound_failsTheBuild(Class<?> definition,
            String method) {
        Options importingOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(definition)), null)
                .withFrontendDirectory(frontendFolder)
                .withProductionMode(false);

        ExecutionFailedException exception = assertThrows(
                ExecutionFailedException.class,
                new TaskGenerateJsDefinitions(importingOptions)::execute);

        assertTrue(exception.getMessage().startsWith(
                "Can not find the module that this JavaScript definition"
                        + " imports:"),
                exception.getMessage());
        assertTrue(
                exception.getMessage().contains(
                        definition.getName() + " (method " + method + ")"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("'./missing.js'"),
                exception.getMessage());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void npmPackageNotDeclared_isKeptAndOnlyNamed(boolean withPackageJson)
            throws Exception {
        File projectFolder = new File(temporaryFolder, "project");
        projectFolder.mkdirs();
        // A production build removes a package.json it created, so the next
        // one starts without it
        if (withPackageJson) {
            Files.writeString(new File(projectFolder, "package.json").toPath(),
                    """
                            {"dependencies": {"a-package": "1.0.0"},
                             "devDependencies": {"dev-package": "1.0.0"}}
                            """);
        }
        FrontendDependenciesScanner scanner = mock(
                FrontendDependenciesScanner.class);
        when(scanner.getPackages())
                .thenReturn(Map.of("@scanned/package", "1.0.0"));
        when(scanner.getDevPackages())
                .thenReturn(Map.of("scanned-dev", "1.0.0"));
        Options packageOptions = new Options(mock(Lookup.class),
                new DefaultClassFinder(Set.of(DeclaredPackagesJs.class,
                        ProjectPackageJs.class, UndeclaredPackageJs.class)),
                projectFolder).withFrontendDirectory(frontendFolder)
                .withProductionMode(false)
                .withFrontendDependenciesScanner(scanner);

        TaskGenerateJsDefinitions.Rendered rendered = new TaskGenerateJsDefinitions(
                packageOptions).render();
        Logger logger = mock(Logger.class);
        when(logger.isDebugEnabled()).thenReturn(true);
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(TaskGenerateJsDefinitions.class))
                    .thenReturn(logger);

            rendered.issues().log();
        }

        // It may be installed with another package or be a Vite alias, and
        // if it is neither, the frontend build stops on it
        assertEquals(List.of(), rendered.issues().unresolved());
        for (Class<?> definition : List.of(DeclaredPackagesJs.class,
                ProjectPackageJs.class, UndeclaredPackageJs.class)) {
            assertTrue(
                    rendered.functionIds().containsKey(
                            JsCall.functionId(definition.getMethod("run"))),
                    definition.getName());
        }
        Set<String> expected = new HashSet<>();
        expected.add(UndeclaredPackageJs.class.getName() + " not-a-dependency");
        if (!withPackageJson) {
            expected.add(ProjectPackageJs.class.getName() + " a-package");
            expected.add(ProjectPackageJs.class.getName() + " dev-package");
        }
        assertEquals(expected,
                rendered.issues().undeclaredPackages().stream()
                        .map(issue -> issue.definition() + " " + issue.detail())
                        .collect(Collectors.toSet()));
        verify(logger).debug(argThat((String message) -> message.contains(
                "for " + UndeclaredPackageJs.class.getName() + " (method run)")
                && message.contains("'not-a-dependency'")));
        verify(logger, never()).error(anyString());
    }

    @Test
    void issues_toldAsOneEntryForEachKindSortedByName() {
        TaskGenerateJsDefinitions.Issues issues = new TaskGenerateJsDefinitions.Issues(
                List.of(new TaskGenerateJsDefinitions.InvalidDefinition(
                        "b.WrongJs", "b.WrongJs declares 'class' as a name")),
                List.of(new TaskGenerateJsDefinitions.ImportIssue("c.MissingJs",
                        "start", "c.MissingJs", "./a.js", "no file a",
                        TaskGenerateJsDefinitions.ImportKind.ANNOTATION),
                        new TaskGenerateJsDefinitions.ImportIssue("c.MissingJs",
                                "init", "c.MissingJs", "./a.js", "no file a",
                                TaskGenerateJsDefinitions.ImportKind.ANNOTATION),
                        new TaskGenerateJsDefinitions.ImportIssue(
                                "a.ExtendingJs", "run", "a.Mixin", "./b.js",
                                "no file b",
                                TaskGenerateJsDefinitions.ImportKind.ANNOTATION)),
                List.of("d.ImportOnClass"), List.of());
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(TaskGenerateJsDefinitions.class))
                    .thenReturn(logger);

            issues.log();
        }

        ExecutionFailedException exception = assertThrows(
                ExecutionFailedException.class, issues::failOnBuildErrors);
        assertEquals(String.join(System.lineSeparator(),
                "Can not find the modules that these JavaScript definitions"
                        + " import:",
                " - a.ExtendingJs (method run): the module './b.js' that"
                        + " a.Mixin imports with @JsDefinitionImport can not"
                        + " be found, as no file b",
                " - c.MissingJs (methods init, start): the module './a.js'"
                        + " that it imports with @JsDefinitionImport can not"
                        + " be found, as no file a",
                "Can not use @JsDefinitionImport on this class"
                        + ", as the annotation works only on interfaces. Put it on the"
                        + " interface whose methods use the imported names: a"
                        + " definition that extends JsInvokers,"
                        + " JsModuleInvokers or JsSnippets, or an interface it"
                        + " extends.",
                " - d.ImportOnClass"), exception.getMessage());
        verify(logger).error(String.join(System.lineSeparator(),
                "Leaving the JavaScript of this definition out of the bundle,"
                        + " so calling it fails:",
                " - b.WrongJs: declares 'class' as a name"));
        verify(logger, times(1)).error(anyString());
    }

    @Test
    void hotswapOfDefinitionThatCanNotWork_isLoggedOnce()
            throws ExecutionFailedException {
        task.execute();
        String error = "Leaving the JavaScript of this definition out of the"
                + " bundle, so calling it fails:" + System.lineSeparator()
                + " - " + InvalidNameJs.class.getName() + ": ";
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(TaskGenerateJsDefinitions.class))
                    .thenReturn(logger);

            // As a hotswap with the dev server does
            TaskGenerateJsDefinitions.updateJsDefinitions(options,
                    List.of(InvalidNameJs.class));
            verify(logger).error(
                    argThat((String message) -> message.startsWith(error)));
            verify(logger, times(1)).error(anyString());

            // As a hotswap without it does, one entry for all of them
            TaskGenerateJsDefinitions.findMissingFromGeneratedFile(options,
                    List.of(InvalidNameJs.class, NeitherKindJs.class));
            verify(logger).error(argThat((String message) -> message
                    .startsWith("Leaving the JavaScript of these definitions")
                    && message.contains(
                            " - " + InvalidNameJs.class.getName() + ": ")
                    && message.contains(" - " + NeitherKindJs.class.getName()
                            + ": extends none of")));
            verify(logger, times(2)).error(anyString());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void hotswapOfDefinitionImportingAModuleNotFound_loggedAndNotWritten(
            boolean fileWritten) throws Exception {
        Files.writeString(new File(frontendFolder, "mixin.js").toPath(), "");
        if (fileWritten) {
            task.execute();
        }
        File generated = new File(new File(frontendFolder, GENERATED),
                JS_DEFINITIONS_FILE_NAME);
        String missingId = JsCall
                .functionId(MissingModuleJs.class.getMethod("init"));
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory
                            .getLogger(TaskGenerateJsDefinitions.class))
                    .thenReturn(logger);

            // Told by the error rather than as a change a restart applies,
            // as the build of the restart stops on it too: as a hotswap
            // without the dev server does
            assertEquals(List.of(),
                    TaskGenerateJsDefinitions.findMissingFromGeneratedFile(
                            options, List.of(MissingModuleJs.class)));
            // and as a hotswap with the dev server does
            assertEquals(List.of(),
                    TaskGenerateJsDefinitions.updateJsDefinitions(options,
                            List.of(MissingModuleJs.class)));
        }
        verify(logger).error(argThat((String message) -> message.contains(
                MissingModuleJs.class.getName() + " (methods init, start)")
                && message.contains("'./missing.js'")
                && message.endsWith("After you add the module, restart the"
                        + " application, so that the bundle is built with its"
                        + " JavaScript.")));
        verify(logger).error(argThat((String message) -> message.contains(
                MissingModuleJs.class.getName() + " (methods init, start)")
                && message.contains("'./missing.js'")
                && message.endsWith("After you add the module, restart the"
                        + " application or change the definition again, so"
                        + " that its JavaScript is written.")));
        verify(logger, times(2)).error(anyString());
        String content = Files.readString(generated.toPath());
        assertFalse(content.contains(missingId),
                "the dev server would fail on the import: " + content);
        assertFalse(content.contains("missing.js"), content);
        // Inherited with an import that is found, so written
        assertTrue(
                content.contains(JsCall
                        .functionId(FoundImportMixin.class.getMethod("run"))),
                content);

        Files.writeString(new File(frontendFolder, "missing.js").toPath(), "");
        TaskGenerateJsDefinitions.updateJsDefinitions(options,
                List.of(MissingModuleJs.class));
        assertTrue(Files.readString(generated.toPath()).contains(missingId));
    }
}
