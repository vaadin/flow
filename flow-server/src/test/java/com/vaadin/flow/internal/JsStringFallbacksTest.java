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
package com.vaadin.flow.internal;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.description.annotation.AnnotationDescription;
import net.bytebuddy.description.type.TypeDescription;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.dom.DomListenerRegistration;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.change.MapPutChange;
import com.vaadin.flow.internal.change.NodeChange;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.ContentSecurityPolicyViolationException;
import com.vaadin.flow.server.MockServletServiceSessionSetup;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.tests.util.MockDeploymentConfiguration;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsStringFallbacksTest {

    private static final String FILTER = "event.key === 'Escape'";

    private static final String EVENT_DATA = "event.target.value.trim().length";

    private static final String IMPORT = "return Promise.resolve()";

    @JsDefinition
    @JsStringFallback(filters = FILTER, eventData = EVENT_DATA)
    interface AddonFallbacks extends JsInvokers {
        @JsExpression("return this.scrollTop")
        PendingJavaScriptResult scrollTop();

        @JsExpression("document.title = $0 + ' (' + $1 + ')'")
        void setTitle(Object title, Object count);
    }

    @JsDefinition
    @JsStringFallback
    interface FunctionFallbacks extends JsSnippets {
        @JsExpression("this.title = $0")
        JsFunction setTitle(Object title);

        @JsExpression(IMPORT)
        JsFunction load();

        @JsExpression("return (this.firstElementChild);")
        JsFunction locateFirstChild();
    }

    @JsDefinition
    @JsStringFallback
    interface NamedFunctionFallbacks extends JsSnippets {
        @JsExpression("return value * 2")
        @JsFunctionParameterNames("value")
        JsFunction twice();
    }

    @JsDefinition
    @JsStringFallback(filters = "event.detail")
    interface PathFilterFallbacks extends JsSnippets {
    }

    @JsDefinition
    @JsStringFallback
    interface FocusFallbacks extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsDefinition
    @JsStringFallback
    interface ElementMethodFallbacks extends JsInvokers {
        void click();
    }

    @JsDefinition
    @JsStringFallback
    interface DeclaredClickFallbacks extends JsInvokers {
        @JsExpression("return this.click();")
        void click();
    }

    @JsDefinition
    interface BlurJs extends JsInvokers {
        @JsExpression("this.blur()")
        void blur();
    }

    @JsDefinition
    @JsStringFallback
    interface InheritingFallbacks extends BlurJs {
    }

    @JsDefinition
    @JsStringFallback
    interface OtherInheritingFallbacks extends BlurJs {
    }

    @JsDefinition
    @JsStringFallback
    interface OverloadedFallbacks extends JsInvokers {
        @JsExpression("console.log('text', $0)")
        void log(String text);

        @JsExpression("console.log('number', $0)")
        void log(Integer number);
    }

    @JsDefinition
    @JsStringFallback
    interface DuplicateFallbacks extends JsInvokers {
        @JsExpression("return this.scrollTop")
        PendingJavaScriptResult readScrollTop();
    }

    @JsDefinition
    @JsStringFallback
    interface VariadicFallbacks extends JsInvokers {
        @JsExpression("console.log(...$0)")
        void log(Object... values);
    }

    @TempDir
    File resources;

    private MockServletServiceSessionSetup setup;
    private MockUI ui;

    @BeforeEach
    void setUp() throws Exception {
        setup = new MockServletServiceSessionSetup();
        ui = new MockUI(setup.getSession());
        listFallbacks("[\"" + AddonFallbacks.class.getName() + "\", \""
                + FunctionFallbacks.class.getName() + "\", \""
                + NamedFunctionFallbacks.class.getName() + "\"]");
    }

    @AfterEach
    void tearDown() {
        setup.cleanup();
        CurrentInstance.clearAll();
    }

    @ParameterizedTest
    @EnumSource(value = ContentSecurityPolicyMode.class, names = { "WARN",
            "STRICT" })
    void reportingMode_matchingElementCall_sendsDeclaredCall(
            ContentSecurityPolicyMode mode) {
        setup.getDeploymentConfiguration().setContentSecurityPolicyMode(mode);

        ui.getElement().executeJs("return this.scrollTop");

        JsCall call = ui.onlyScheduledJsCall();
        assertEquals(AddonFallbacks.class, call.definitionType());
        assertEquals("scrollTop", call.methodName());
        assertEquals(List.of(), call.arguments());
    }

    @Test
    void strict_nullParameterArray_matchesDeclaredCallWithoutParameters() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        ui.getElement().executeJs("return this.scrollTop", (Object[]) null);
        JsCall elementCall = ui.onlyScheduledJsCall();
        ui.getPage().executeJs("return this.scrollTop", (Object[]) null);
        JsCall pageCall = ui.onlyScheduledJsCall();

        for (JsCall call : List.of(elementCall, pageCall)) {
            assertEquals("scrollTop", call.methodName());
            assertEquals(List.of(), call.arguments());
        }
    }

    @Test
    void strict_matchingPageCall_sendsDeclaredCallWithParameters() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        ui.getPage().executeJs("document.title = $0 + ' (' + $1 + ')'", "Inbox",
                3);

        JsCall call = ui.onlyScheduledJsCall();
        assertEquals("setTitle", call.methodName());
        assertEquals(List.of("Inbox", 3), call.arguments());
    }

    @ParameterizedTest
    @EnumSource(value = ContentSecurityPolicyMode.class, names = { "WARN",
            "STRICT" })
    void reportingMode_matchingShortcutLocator_delegatesThroughDeclaredFunction(
            ContentSecurityPolicyMode mode) {
        setup.getDeploymentConfiguration().setContentSecurityPolicyMode(mode);

        Shortcuts.setShortcutListenOnElement("this.firstElementChild", ui);
        ui.addShortcutListener(() -> {
        }, Key.ENTER).listenOn(ui);

        JsCall delegate = ui.onlyScheduledJsCall();
        assertEquals("registerKeydownDelegate", delegate.methodName());
        JsCall locator = ((JsFunction) delegate.arguments().get(0))
                .getDeclaredCall();
        assertEquals(FunctionFallbacks.class, locator.definitionType());
        assertEquals("locateFirstChild", locator.methodName());
    }

    @Test
    void strict_otherTextOrParameterCount_isRefused() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        Element element = ui.getElement();
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> element.executeJs("return  this.scrollTop"));
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> element.executeJs("return this.scrollTop", 1));
    }

    @Test
    void off_matchingCall_sendsString() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.OFF);

        ui.getElement().executeJs("return this.scrollTop");

        assertNull(ui.onlyScheduledInvocation().getJsCall());
    }

    @Test
    void functionId_elementMethod_identifiedByTheJavaScriptItRuns()
            throws Exception {
        // A method without @JsExpression calls the element method of its name
        assertEquals(
                JsStringFallbacks.functionId(DeclaredClickFallbacks.class,
                        DeclaredClickFallbacks.class.getMethod("click")),
                JsStringFallbacks.functionId(ElementMethodFallbacks.class,
                        ElementMethodFallbacks.class.getMethod("click")));
    }

    @Test
    void strict_inheritedMethod_sendsCallThroughFallbackInterface()
            throws Exception {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        listFallbacks("[\"" + InheritingFallbacks.class.getName() + "\"]");

        ui.getElement().executeJs("this.blur()");

        // Only a call through the marked interface names the function the
        // bundle has for the string
        JsCall call = ui.onlyScheduledJsCall();
        assertEquals(InheritingFallbacks.class, call.definitionType());
        assertEquals(JsStringFallbacks.functionId(InheritingFallbacks.class,
                BlurJs.class.getMethod("blur")), call.getFunctionId());
    }

    @Test
    void strict_listNamesMissingClass_otherFallbacksStillMatch()
            throws IOException {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        // As after an interface is deleted while the application runs
        listFallbacks("[\"com.example.RemovedFallbacks\", \""
                + FocusFallbacks.class.getName() + "\"]");

        ui.getElement().executeJs("this.focus()");

        assertEquals(FocusFallbacks.class,
                ui.onlyScheduledJsCall().definitionType());
    }

    static List<String> unusableLists() {
        return List.of("not json",
                // Two interfaces that declare the same JavaScript, which the
                // build refuses
                "[\"" + AddonFallbacks.class.getName() + "\", \""
                        + DuplicateFallbacks.class.getName() + "\"]");
    }

    @ParameterizedTest
    @MethodSource("unusableLists")
    void listUnreadableOrNoLongerFits_stringsAreReportedAsIfNothingWasDeclared(
            String list) throws IOException {
        listFallbacks(list);

        assertReportedAsUndeclared("return this.scrollTop");
    }

    @Test
    void listedMethodNamesMissingType_stringsAreReportedAsIfNothingWasDeclared()
            throws IOException {
        // As after a type that a fallback method takes is deleted while the
        // application runs: the interface loads, its methods do not
        String name = "com.example.MissingTypeFallbacks";
        // Generated, but not saved where the class loader finds it
        TypeDescription missingType = new ByteBuddy().makeInterface()
                .name("com.example.MissingType").make().getTypeDescription();
        new ByteBuddy().makeInterface(JsInvokers.class).name(name)
                .annotateType(
                        AnnotationDescription.Builder.ofType(JsDefinition.class)
                                .build(),
                        AnnotationDescription.Builder
                                .ofType(JsStringFallback.class).build())
                .defineMethod("focus", void.class,
                        Modifier.PUBLIC | Modifier.ABSTRACT)
                .withParameter(missingType).withoutCode()
                .annotateMethod(
                        AnnotationDescription.Builder.ofType(JsExpression.class)
                                .define("value", "this.focus()").build())
                .make().saveIn(resources);
        listFallbacks("[\"" + name + "\"]");

        assertReportedAsUndeclared("this.focus()", "unused");
    }

    private void assertReportedAsUndeclared(String expression,
            Object... parameters) {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        Element element = ui.getElement();
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> element.executeJs(expression, parameters));
        // Reading the list again after a class change does not throw either
        assertDoesNotThrow(
                () -> JsStringFallbacks.reloadFallbacks(setup.getService()));
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> element.executeJs(expression, parameters));

        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        element.executeJs(expression, parameters);
        assertNull(ui.onlyScheduledInvocation().getJsCall());
    }

    @Test
    void strict_reloadAfterListChanged_matchesTheNewList() throws IOException {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        ui.getElement().executeJs("return this.scrollTop");
        ui.dumpPendingJsInvocations();
        listFallbacks("[\"" + FocusFallbacks.class.getName() + "\"]");

        JsStringFallbacks.reloadFallbacks(setup.getService());

        ui.getElement().executeJs("this.focus()");
        assertEquals(FocusFallbacks.class,
                ui.onlyScheduledJsCall().definitionType());
        Element element = ui.getElement();
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> element.executeJs("return this.scrollTop"));
    }

    @Test
    void developmentMode_listWrittenToProject_readInsteadOfClassPathCopy(
            @TempDir File project) throws IOException {
        // As when the application runs from a packaged jar: the class path
        // has another list than the one development mode wrote to the project
        MockDeploymentConfiguration configuration = setup
                .getDeploymentConfiguration();
        configuration.setProductionMode(false);
        configuration.setProjectFolder(project);
        configuration
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        writeProjectList(project,
                "[\"" + FocusFallbacks.class.getName() + "\"]");

        ui.getElement().executeJs("this.focus()");

        assertEquals(FocusFallbacks.class,
                ui.onlyScheduledJsCall().definitionType());
        Element element = ui.getElement();
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> element.executeJs("return this.scrollTop"));
    }

    @Test
    void productionMode_listInProject_classPathListRead(@TempDir File project)
            throws IOException {
        MockDeploymentConfiguration configuration = setup
                .getDeploymentConfiguration();
        configuration.setProductionMode(true);
        configuration.setProjectFolder(project);
        configuration
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        writeProjectList(project,
                "[\"" + FocusFallbacks.class.getName() + "\"]");

        ui.getElement().executeJs("return this.scrollTop");

        assertEquals(AddonFallbacks.class,
                ui.onlyScheduledJsCall().definitionType());
    }

    @Test
    void strict_matchingFunctionBody_usesDeclaredFunction() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        JsFunction function = JsFunction.of("this.title = $0", "tip");

        JsCall call = function.getDeclaredCall();
        assertEquals(FunctionFallbacks.class, call.definitionType());
        assertEquals("setTitle", call.methodName());
        assertEquals(List.of("tip"), call.arguments());
        // An initializer and a dynamic import are functions made from strings
        assertDoesNotThrow(() -> {
            ui.getElement().addJsInitializer("this.title = $0", "tip");
            ui.getPage().addDynamicImport(IMPORT);
        });
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> JsFunction.of("this.title = $0"));
    }

    @Test
    void strict_matchingFilterAndEventData_useBundledFunctions() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        DomListenerRegistration registration = ui.getElement()
                .addEventListener("keydown", event -> {
                });

        registration.setFilter(FILTER);
        registration.addEventData(EVENT_DATA);

        assertEquals(FILTER, registration.getFilter());
        // The client runs the functions of the bundle instead of the strings
        JsonNode settings = eventSettings(ui.getElement(), "keydown");
        for (String expression : List.of(FILTER, EVENT_DATA)) {
            assertEquals(BundledEventData.getFunctionId(expression),
                    settings.get(expression)
                            .get(JsonConstants.EVENT_SETTINGS_FUNCTION)
                            .asString());
        }
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> registration.setFilter("event.key === 'Enter'"));
        assertThrows(ContentSecurityPolicyViolationException.class,
                () -> registration
                        .addEventData("event.target.value.length + 1"));
    }

    private static JsonNode eventSettings(Element element, String eventType) {
        List<NodeChange> changes = new ArrayList<>();
        element.getNode().getFeature(ElementListenerMap.class)
                .collectChanges(changes::add);
        ConstantPoolKey key = (ConstantPoolKey) changes.stream()
                .filter(MapPutChange.class::isInstance)
                .map(MapPutChange.class::cast)
                .filter(change -> eventType.equals(change.getKey())).findFirst()
                .orElseThrow().getValue();
        ObjectNode constants = JacksonUtils.createObjectNode();
        key.export(constants);
        return constants.get(key.getId());
    }

    @Test
    void strict_functionWithDeclaredNames_withTheSameArguments_usesDeclaredFunction() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        JsFunction function = JsFunction.of("return value * 2")
                .withArguments("value");

        assertEquals(NamedFunctionFallbacks.class,
                function.getDeclaredCall().definitionType());
        assertEquals("twice", function.getDeclaredCall().methodName());
    }

    @Test
    void strict_functionWithoutDeclaredNames_withArguments_isRefusedWithTheNames() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        JsFunction function = JsFunction.of("this.title = $0", "tip");

        ContentSecurityPolicyViolationException exception = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> function.withArguments("event"));

        assertTrue(
                exception.getMessage()
                        .contains("@JsFunctionParameterNames({ \"event\" })"),
                exception.getMessage());
    }

    @Test
    void warn_functionWithOtherNames_withArguments_sendsTheString() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);

        JsFunction function = JsFunction.of("return value * 2")
                .withArguments("other");

        assertNull(function.getDeclaredCall());
        assertEquals("return value * 2", function.getBody());
        assertEquals(List.of("other"), function.getArgumentNames());
    }

    @Test
    void collectFallbacks_twoFallbacksInheritingSameMethod_callThroughEither() {
        JsStringFallbacks.Fallbacks fallbacks = JsStringFallbacks
                .collectFallbacks(List.of(InheritingFallbacks.class,
                        OtherInheritingFallbacks.class));

        Class<?> definitionType = fallbacks.calls()
                .get(JsCall.functionId("this.blur()", 0, false))
                .definitionType();
        assertTrue(
                definitionType == InheritingFallbacks.class
                        || definitionType == OtherInheritingFallbacks.class,
                definitionType::getName);
    }

    @Test
    void collectFallbacks_pathFilter_throws() {
        List<Class<?>> types = List.of(PathFilterFallbacks.class);
        IllegalArgumentException path = assertThrows(
                IllegalArgumentException.class,
                () -> JsStringFallbacks.collectFallbacks(types));
        assertTrue(path.getMessage().contains("event.detail"),
                path.getMessage());
    }

    @Test
    void collectFallbacks_sameNameAndParameterCount_throws() {
        List<Class<?>> types = List.of(OverloadedFallbacks.class);
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsStringFallbacks.collectFallbacks(types));

        assertTrue(exception.getMessage().contains("same name"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("log"),
                exception.getMessage());
    }

    @Test
    void collectFallbacks_variadicMethod_throws() {
        List<Class<?>> types = List.of(VariadicFallbacks.class);
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsStringFallbacks.collectFallbacks(types));

        assertTrue(exception.getMessage().contains("log"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("variadic"),
                exception.getMessage());
    }

    @Test
    void collectFallbacks_sameJavaScriptTwice_throws() {
        List<Class<?>> types = List.of(AddonFallbacks.class,
                DuplicateFallbacks.class);
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> JsStringFallbacks.collectFallbacks(types));

        assertTrue(exception.getMessage().contains("scrollTop"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("readScrollTop"),
                exception.getMessage());
    }

    /**
     * Writes a list where development mode writes it in a Maven project.
     */
    private static void writeProjectList(File project, String json)
            throws IOException {
        File list = new File(project,
                "target/classes/" + Constants.VAADIN_SERVLET_RESOURCES
                        + Constants.JS_STRING_FALLBACKS_FILE);
        list.getParentFile().mkdirs();
        Files.writeString(list.toPath(), json);
    }

    /**
     * Gives the service a class loader that finds the list the build writes,
     * with the given content.
     */
    private void listFallbacks(String json) throws IOException {
        File list = new File(resources, Constants.VAADIN_SERVLET_RESOURCES
                + Constants.JS_STRING_FALLBACKS_FILE);
        list.getParentFile().mkdirs();
        Files.writeString(list.toPath(), json);
        setup.getService()
                .setClassLoader(new URLClassLoader(
                        new URL[] { resources.toURI().toURL() },
                        getClass().getClassLoader()));
    }
}
