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
package com.vaadin.flow.server;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.ClickNotifier;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.DomEvent;
import com.vaadin.flow.component.EventData;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.KeyModifier;
import com.vaadin.flow.component.KeyUpEvent;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.clipboard.Clipboard;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.trigger.internal.SinkTrigger;
import com.vaadin.flow.component.webcomponent.WebComponentUI;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.DomListenerRegistration;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.ContentSecurityPolicyViolationReporter;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.js.FlowCodeReport;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.communication.UidlWriter;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.tests.csp.ApplicationView;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContentSecurityPolicyModeTest {

    @JsDefinition
    interface LoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value);")
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    interface EventJs extends JsSnippets {
        @JsExpression("return event.x == $0;")
        DomEventFilter isX(int x);

        @JsExpression("return event.x * $0;")
        DomEventData<Integer> scaledX(int factor);
    }

    @JsDefinition
    interface LocatorJs extends JsSnippets {
        @JsExpression("return this.firstElementChild;")
        JsFunction locateFirstChild();
    }

    record AsciiDetail(int x, String label) {
    }

    record NonAsciiDetail(int größe) {
    }

    @Tag("div")
    private static class Clickable extends Component
            implements ClickNotifier<Clickable> {
    }

    @Route("csp")
    @Tag("div")
    private static class RouteView extends Component {
    }

    @DomEvent(value = "offset-event", filter = "event.button === 0", preventDefault = true)
    public static class OffsetEvent extends ComponentEvent<Component> {
        // Only the event data annotations of the parameters are used
        public OffsetEvent(Component source, boolean fromClient,
                @EventData("event.clientX - element.offsetLeft") double offset) { // NOSONAR
            super(source, fromClient);
        }
    }

    @DomEvent("element-target-event")
    public static class ElementTargetEvent extends ComponentEvent<Component> {
        // Only the event data annotations of the parameters are used
        public ElementTargetEvent(Component source, boolean fromClient,
                @EventData("event.composedPath()[0]") Element target) { // NOSONAR
            super(source, fromClient);
        }
    }

    private MockServletServiceSessionSetup setup;
    private MockUI ui;

    @BeforeEach
    void setUp() {
        setup = new MockServletServiceSessionSetup();
        ui = new MockUI(setup.getSession());
    }

    @AfterEach
    void tearDown() {
        setup.cleanup();
        CurrentInstance.clearAll();
    }

    static Stream<Arguments> stringJavaScriptCalls() {
        return Stream.of(
                call(Element.class, "executeJs",
                        ui -> ui.getElement().executeJs("return 1")),
                // Reported once, by the JsFunction the initializer runs
                call(JsFunction.class, "of",
                        ui -> ui.getElement().addJsInitializer("return 1")),
                call(Page.class, "executeJs",
                        ui -> ui.getPage().executeJs("return 1")),
                call(Page.class, "addDynamicImport",
                        ui -> ui.getPage().addDynamicImport("return 1")),
                call(JsFunction.class, "of", ui -> JsFunction.of("return 1")),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventData("event.x * 2")),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ElementListenerMap.addEventData(
                                ui.getElement().addEventListener("click", e -> {
                                }),
                                List.of(JsonConstants.SYNCHRONIZE_PROPERTY_TOKEN
                                        + "value", "event.x[0]"))),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventDataElement("event.composedPath()[0]")),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventData("window.location")),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventData("event??.x")),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventData("event.?x")),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventDataElement("document.head")),
                // Not a property path the browser reads without compiling
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventDetail(NonAsciiDetail.class)),
                call(DomListenerRegistration.class, "addEventData",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).addEventData(AsciiDetail.class)),
                call(DomListenerRegistration.class, "setFilter",
                        ui -> ui.getElement().addEventListener("click", e -> {
                        }).setFilter("event.x == 1")),
                // The deprecated locator is an expression for the browser
                call(JsFunction.class, "of",
                        ApplicationView::listenOnFirstChild));
    }

    private static Arguments call(Class<?> api, String method,
            Consumer<UI> call) {
        return Arguments.of(api, method, call);
    }

    @ParameterizedTest(name = "{0}.{1}")
    @MethodSource("stringJavaScriptCalls")
    void strict_stringJavaScript_throwsWithTraceFromApiToCaller(Class<?> api,
            String method, Consumer<UI> call) {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        ContentSecurityPolicyViolationException exception = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> call.accept(ui));

        assertFalse(exception.getMessage().contains("The JavaScript is in"),
                exception.getMessage());
        assertTraceLeadsFromApiToTest(exception, api, method);
    }

    @Test
    void strict_javaScriptWithoutString_doesNotThrow() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        assertDoesNotThrow(() -> {
            ui.getElement().callJsFunction("focus");
            ui.getPage().reload();
            DomListenerRegistration registration = ui.getElement()
                    .addEventListener("click", e -> {
                    });
            registration.setFilter(null);
            ElementListenerMap.addEventData(registration, List.of());
            ElementListenerMap.addEventData(registration,
                    List.of(JsonConstants.SYNCHRONIZE_PROPERTY_TOKEN + "value",
                            JsonConstants.MAP_STATE_NODE_EVENT_DATA));
            registration.synchronizeProperty("value");
            registration.mapEventTargetElement();
            // The client reads property paths without compiling them
            registration.addEventData("event.detail.value");
            registration.addEventData("event.detail?.value");
            ElementListenerMap.addEventData(registration,
                    List.of("element.value", "event"));
            registration.addEventDataPath("event.detail?.value");
            registration.addEventDataElementPath("event.target.parentElement");
            registration.addEventDetail();
            registration.addEventDetail(AsciiDetail.class);
            registration.addEventDataElement("event.target.parentElement");
            registration.setFilter("event.isTrusted");
            registration.setFilterByProperty("event.key?.length");
            // The client runs these without compiling them, also when Flow
            // adds the always-true filter for the debounce
            registration.preventDefault();
            registration.stopPropagation();
            registration.debounce(300);
            // Its JavaScript is in the bundle rather than in a string
            JsSnippets.of(LoggerJs.class).createLogger("Greeting:");
            EventJs eventJs = JsSnippets.of(EventJs.class);
            registration.setFilterExpression(eventJs.isX(2))
                    .addEventData(eventJs.scaledX(2));
            // The click count filters are declared snippets too
            Clickable clickable = new Clickable();
            clickable.addSingleClickListener(e -> {
            });
            clickable.addDoubleClickListener(e -> {
            });
            // The filter of the key up event is a property path
            ComponentUtil.addListener(clickable, KeyUpEvent.class, e -> {
            });
            // The build puts the event data and the filter that are not
            // property paths into the bundle, also when the filter decides
            // whether the default is prevented
            ComponentUtil.addListener(clickable, OffsetEvent.class, e -> {
            });
            // also a value of an element, whose function returns the DOM node
            // that the client maps to a state node
            ComponentUtil.addListener(clickable, ElementTargetEvent.class,
                    e -> {
                    });
            // Loads the chunk of the route with a function from the bundle
            ui.getInternals().addComponentDependencies(RouteView.class);
            // Shortcuts send their keys and options as data to JavaScript in
            // the bundle, also when they listen on a browser-only element
            ui.addShortcutListener(() -> {
            }, Key.KEY_A, KeyModifier.CONTROL);
            Clickable owner = new Clickable();
            ui.add(owner);
            Shortcuts.setShortcutListenOnElementLocator(
                    JsSnippets.of(LocatorJs.class).locateFirstChild(), owner);
            owner.addClickShortcut(Key.ENTER).listenOn(owner);
            // A client action reads the value a template passes it from a
            // declared snippet, also when it reports the outcome back
            new SinkTrigger(owner.getElement(), action -> () -> {
            }).triggers(Clipboard.writeText(), Clipboard.writeText(text -> {
            }, error -> {
            }));
            ui.getInternals().getStateTree()
                    .runExecutionsBeforeClientResponse();
        });
    }

    @Test
    void strict_uiStartsWithoutViolation() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        // The constructor of Page adds the detail of an event, and the events
        // of the navigation and of connecting a web component carry keys of
        // data that client code builds, not expressions
        assertDoesNotThrow(() -> {
            new MockUI(setup.getSession()).doInit(null, 1, "app");
            WebComponentUI webComponentUI = new WebComponentUI();
            webComponentUI.getInternals().setSession(setup.getSession());
            webComponentUI.doInit(null, 2, "app");
        });
    }

    @Test
    void strict_stringJavaScriptWithoutCurrentService_doesNotThrow() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        // As for a component built in a background thread before attaching
        CurrentInstance.clearAll();

        assertDoesNotThrow(() -> {
            new Element("div").executeJs("return 1");
            JsFunction.of("return 1");
        });
        assertFalse(ContentSecurityPolicyViolationReporter.isEnabled());
    }

    @ParameterizedTest
    @CsvSource({ "OFF, false", "WARN, true", "STRICT, true" })
    void isEnabled_onlyInModesThatReport(ContentSecurityPolicyMode mode,
            boolean enabled) {
        setup.getDeploymentConfiguration().setContentSecurityPolicyMode(mode);

        assertEquals(enabled,
                ContentSecurityPolicyViolationReporter.isEnabled());
    }

    @ParameterizedTest
    @CsvSource({ "WARN, 2", "OFF, 0" })
    void warnOrOff_stringJavaScript_runsAndLogsOncePerCallSiteOnlyInWarn(
            ContentSecurityPolicyMode mode, int expectedWarnings) {
        setup.getDeploymentConfiguration().setContentSecurityPolicyMode(mode);
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            // Two callers of one line that calls the API are one call site
            executeJsOnUi();
            executeJsOnUi();
            ui.getElement().executeJs("return 2");
        }

        assertEquals(3, ui.dumpPendingJsInvocations().size());
        ArgumentCaptor<Throwable> warnings = ArgumentCaptor
                .forClass(Throwable.class);
        verify(logger, times(expectedWarnings)).warn(anyString(),
                warnings.capture());
        for (Throwable warning : warnings.getAllValues()) {
            assertTraceLeadsFromApiToTest(warning, Element.class, "executeJs");
        }
    }

    @Test
    void strict_stringJavaScriptWithDetail_throwsWithDetailAndTraceFromApi() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        ContentSecurityPolicyViolationException exception = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> reportFromComponent(
                        "the option \"series[2].formatter\""));
        // A Flow class that is not excluded from the call site, such as a
        // renderer, is not code outside Flow either
        String fromFlowClass = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> FlowCodeReport.reportStringJavaScript(
                        "the option \"series[2].formatter\""))
                .getMessage();

        // The package of this test, com.vaadin.flow.server, stands for Flow's
        // request handling, as while the response is written
        String expected = " The JavaScript was sent while the response was written, so the stack trace does not reach the code that set it. The JavaScript is in the option \"series[2].formatter\".";
        assertTrue(exception.getMessage().endsWith(expected),
                exception.getMessage());
        assertTrue(fromFlowClass.endsWith(expected), fromFlowClass);
        assertTraceLeadsFromApiToTest(exception,
                ContentSecurityPolicyModeTest.class, "reportFromComponent");
    }

    @Test
    void warn_stringJavaScriptWithDetail_logsOncePerCallSiteAndDetail() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            // One call site, as for a component that reports before the
            // client response
            reportFromComponent("the option \"tooltip.formatter\"");
            reportFromComponent("the option \"tooltip.formatter\"");
            reportFromComponent("the option \"series[2].formatter\"");
            reportFromOtherComponent("the option \"tooltip.formatter\"");
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Throwable> warnings = ArgumentCaptor
                .forClass(Throwable.class);
        verify(logger, times(3)).warn(messages.capture(), warnings.capture());
        assertTrue(
                messages.getAllValues().get(0).contains("tooltip.formatter"));
        assertTrue(
                messages.getAllValues().get(1).contains("series[2].formatter"));
        assertTrue(
                messages.getAllValues().get(2).contains("tooltip.formatter"));
        assertTraceLeadsFromApiToTest(warnings.getAllValues().get(0),
                ContentSecurityPolicyModeTest.class, "reportFromComponent");
        assertTraceLeadsFromApiToTest(warnings.getAllValues().get(1),
                ContentSecurityPolicyModeTest.class, "reportFromComponent");
        assertTraceLeadsFromApiToTest(warnings.getAllValues().get(2),
                ContentSecurityPolicyModeTest.class,
                "reportFromOtherComponent");
    }

    @Test
    void strict_stringJavaScriptWithDetailFromApplication_throwsWithTraceToCallerDetailAndFix() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        String detailOnly = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> ApplicationView.reportStringJavaScript(
                        "the template \"<b>${item.name}</b>\""))
                .getMessage();
        // A fix that already ends its sentence gets no second period
        String withFix = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> ApplicationView.reportStringJavaScript(
                        "the template \"<b>${item.name}</b>\"",
                        "Declare it in a JsSnippets interface."))
                .getMessage();

        // A Flow class that application code calls, such as a renderer
        String throughFlowClass = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> ApplicationView.reportThroughFlowClass(
                        "the template \"<b>${item.name}</b>\""))
                .getMessage();

        String expected = " blocks. The stack trace leads from the API to the code that called it. The JavaScript is in the template \"<b>${item.name}</b>\".";
        assertTrue(detailOnly.endsWith(expected), detailOnly);
        assertTrue(throughFlowClass.endsWith(expected), throughFlowClass);
        assertTrue(
                withFix.endsWith(
                        expected + " Declare it in a JsSnippets interface."),
                withFix);
    }

    @Test
    void stringJavaScriptWithNullDetailOrFix_throws() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);

        assertThrows(NullPointerException.class,
                () -> ContentSecurityPolicyViolationReporter
                        .reportStringJavaScript(null));
        assertThrows(NullPointerException.class,
                () -> ContentSecurityPolicyViolationReporter
                        .reportStringJavaScript(null, "fix"));
        assertThrows(NullPointerException.class,
                () -> ContentSecurityPolicyViolationReporter
                        .reportStringJavaScript("detail", null));
    }

    @Test
    void strict_stringExecuteJs_messageHasMethodToDeclareForIt() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        Element element = ui.getElement();
        ContentSecurityPolicyViolationException exception = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> ApplicationView.executeJs(element, "return \"a\"\n  + $0",
                        "b"));

        assertTrue(exception.getMessage().contains("@JsStringFallback"),
                exception.getMessage());
        assertTrue(
                exception.getMessage().contains(
                        """
                                    @JsDefinition
                                    public interface YourJs extends JsInvokers {
                                        @JsExpression("return \\"a\\"\\n  + $0")
                                        PendingJavaScriptResult applicationViewExecuteJs(Object arg0);
                                    }
                                """),
                exception.getMessage());
        // Own code calls the method, an add-on gets the interface marked
        assertTrue(exception.getMessage().contains(
                "element.executeJs(YourJs.class).applicationViewExecuteJs(arg0)"),
                exception.getMessage());
        assertTraceLeadsFromApiToTest(exception, Element.class, "executeJs");

        Page page = ui.getPage();
        ContentSecurityPolicyViolationException onPage = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> page.executeJs("return 1"));
        // Called from Flow's own package, which names no method
        assertTrue(
                onPage.getMessage()
                        .contains("page.executeJs(YourJs.class).call()"),
                onPage.getMessage());
    }

    @Test
    void strict_stringFunction_messageDeclaresFunctionForEachUse() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        String plain = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> ApplicationView.createFunction("this.title = $0", "tip"))
                .getMessage();
        Element element = ui.getElement();
        String initializer = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> element.addJsInitializer("this.title = $0", "tip"))
                .getMessage();
        Page page = ui.getPage();
        String dynamicImport = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> page.addDynamicImport("return Promise.resolve()"))
                .getMessage();

        assertTrue(plain.contains("""
                        @JsExpression("this.title = $0")
                        JsFunction applicationViewCreateFunction(Object arg0);
                """), plain);
        assertTrue(
                plain.contains(
                        "public interface YourFunctions extends JsSnippets {"),
                plain);
        assertTrue(plain.contains(": JsSnippets.of(YourFunctions.class)."),
                plain);
        assertTrue(initializer.contains(
                "element.addJsInitializer(JsSnippets.of(YourFunctions.class)."),
                initializer);
        assertTrue(dynamicImport.contains(
                "page.addDynamicImport(JsSnippets.of(YourFunctions.class)."),
                dynamicImport);
        assertTrue(dynamicImport.contains("@JsStringFallback"), dynamicImport);

        ContentSecurityPolicyViolationException locator = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> ApplicationView.listenOnFirstChild(ui));
        assertTrue(
                locator.getMessage().contains(
                        "@JsExpression(\"return (this.firstElementChild);\")"),
                locator.getMessage());
        assertTrue(locator.getMessage().contains(
                "Shortcuts.setShortcutListenOnElementLocator(JsSnippets.of(YourFunctions.class).applicationViewListenOnFirstChild(), listenOnComponent)"),
                locator.getMessage());
    }

    @Test
    void warn_stringLocator_loggedAtTheCallWithTraceToCaller() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            // Logged before any response is written
            ApplicationView.listenOnFirstChild(ui);
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Throwable> warning = ArgumentCaptor
                .forClass(Throwable.class);
        verify(logger).warn(messages.capture(), warning.capture());
        assertTraceLeadsFromApiToTest(warning.getValue(), JsFunction.class,
                "of");
        List<String> frames = Stream.of(warning.getValue().getStackTrace()).map(
                frame -> frame.getClassName() + "." + frame.getMethodName())
                .toList();
        int api = frames.indexOf(
                Shortcuts.class.getName() + ".setShortcutListenOnElement");
        assertTrue(api >= 0, frames.toString());
        assertEquals(ApplicationView.class.getName() + ".listenOnFirstChild",
                frames.get(api + 1));
        assertTrue(messages.getValue().contains(
                "The stack trace leads from the API to the code that called it."),
                messages.getValue());
        assertTrue(messages.getValue().contains(
                ".applicationViewListenOnFirstChild(), listenOnComponent)"),
                messages.getValue());
    }

    @Test
    void strict_stringLocatorSetWithoutCurrentService_reportedWhenResponseIsWritten() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        Clickable owner = new Clickable();
        ui.add(owner);
        owner.addClickShortcut(Key.ENTER).listenOn(owner);
        // As for a component built in a background thread before attaching
        VaadinService.setCurrent(null);
        ApplicationView.listenOnFirstChild(owner);
        VaadinService.setCurrent(setup.getService());
        UidlWriter writer = new UidlWriter();

        String message = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> writer.createUidl(ui, false)).getMessage();

        // No detail follows to tell which JavaScript it is
        assertTrue(message.contains(
                " The JavaScript was sent while the response was written, so the stack trace does not reach the code that set it. Declare"),
                message);
        // No method is named after the response writer
        assertTrue(message.contains(
                "Shortcuts.setShortcutListenOnElementLocator(JsSnippets.of(YourFunctions.class).call(), listenOnComponent)"),
                message);
    }

    @Test
    void strict_stringFilterAndEventData_messagesDeclareThemBothWays() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);
        DomListenerRegistration registration = ui.getElement()
                .addEventListener("click", e -> {
                });

        String filter = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> registration.setFilter("event.button == \"left\""))
                .getMessage();
        String eventData = assertThrows(
                ContentSecurityPolicyViolationException.class,
                () -> registration.addEventData("event.x * 2")).getMessage();

        // Own code declares a snippet, an add-on lists the string
        assertTrue(filter.contains(
                "@JsExpression(\"return (event.button == \\\"left\\\");\")"),
                filter);
        assertTrue(filter.contains("DomEventFilter "), filter);
        assertTrue(filter.contains(
                "@JsStringFallback(filters = \"event.button == \\\"left\\\"\")"),
                filter);
        assertTrue(eventData.contains("DomEventData<Object> "), eventData);
        assertTrue(
                eventData.contains(
                        "@JsStringFallback(eventData = \"event.x * 2\")"),
                eventData);
        for (String message : List.of(filter, eventData)) {
            assertTrue(message.contains(
                    "public interface YourEventJs extends JsSnippets {"),
                    message);
            assertTrue(message.contains(
                    "public interface YourFallbacks extends JsSnippets {"),
                    message);
        }
    }

    @Test
    void strict_callSiteSendingManyDifferentStrings_messageSaysOneDeclarationMatchesOneString() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.STRICT);

        // One call site, as for an add-on that concatenates a value into the
        // expression. A few different strings, as from a helper called with
        // constants, can each be declared, so they get no hint
        List<String> messages = new ArrayList<>();
        for (String color : List.of("orange", "orange", "blue", "green", "red",
                "black")) {
            messages.add(
                    assertThrows(ContentSecurityPolicyViolationException.class,
                            () -> executeJsOnUi("return '" + color + "'"))
                            .getMessage());
        }

        String hint = "different JavaScript strings, so the string is probably built";
        for (String message : messages.subList(0, 5)) {
            assertFalse(message.contains(hint), message);
        }
        String varying = messages.get(5);
        assertTrue(varying.contains(hint), varying);
        assertTrue(
                varying.contains(
                        "@JsStringFallback does not support strings like this"),
                varying);
    }

    @Test
    void warn_stringExecuteJs_logsOncePerCallSiteAndExpression() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            // One call site, as for an add-on that concatenates a value into
            // the expression
            executeJsOnUi("return 1");
            executeJsOnUi("return 1");
            executeJsOnUi("return 2");
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        verify(logger, times(2)).warn(messages.capture(), any(Throwable.class));
        assertTrue(messages.getAllValues().get(0)
                .contains("@JsExpression(\"return 1\")"));
        assertTrue(messages.getAllValues().get(1)
                .contains("@JsExpression(\"return 2\")"));
    }

    @Test
    void warn_callSiteSendingManyStrings_stopsLoggingAtTheLimit() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        Logger logger = mock(Logger.class);
        // The number of reports a call site logs at most
        int limit = 10;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            // One call site, as for an add-on that concatenates a changing
            // value into the expression
            for (int i = 0; i < limit + 5; i++) {
                executeJsOnUi("return " + i);
            }
            executeJsOnUi("return 0");
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        verify(logger, times(limit)).warn(messages.capture(),
                any(Throwable.class));
        assertFalse(messages.getAllValues().get(limit - 2)
                .contains("further ones from it are not logged"));
        assertTrue(messages.getAllValues().get(limit - 1)
                .contains("further ones from it are not logged"));
    }

    @ParameterizedTest
    @CsvSource({ "WARN, false, true", "WARN, true, true", "STRICT, false, true",
            "STRICT, true, true", "OFF, false, false" })
    void browserReports_loggedOncePerViolationUnlessModeIsOff(
            ContentSecurityPolicyMode mode, boolean productionMode,
            boolean logged) {
        setup.getDeploymentConfiguration().setContentSecurityPolicyMode(mode);
        setup.getDeploymentConfiguration().setProductionMode(productionMode);
        MockUI initializedUi = new MockUI(setup.getSession());
        initializedUi.doInit(null, 1, "app");
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            ArrayNode reports = JacksonUtils.createArrayNode();
            reports.add(createBrowserReport("script-src", "eval",
                    "https://example.com/app.js",
                    "eval('1')\nFAKE\u2028ENTRY"));
            // The client sends the reports, so an item can be anything
            reports.addNull();
            reports.add(createBrowserReport("img-src",
                    "https://images.example.org/a.png",
                    "https://example.com/view.js", ""));
            // Reported again, e.g. by the next page load
            reports.add(createBrowserReport("script-src", "eval",
                    "https://example.com/app.js", "eval('2')"));
            // The same origin, from the same file with another query
            reports.add(createBrowserReport("img-src",
                    "https://images.example.org/b.png",
                    "https://example.com/view.js?v=2", ""));
            fireBrowserReports(initializedUi, reports);
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        verify(logger, times(logged ? 2 : 0)).warn(messages.capture());
        if (logged) {
            String eval = messages.getAllValues().get(0);
            assertTrue(eval.contains("\"script-src\""), eval);
            assertTrue(eval.contains("eval or new Function"), eval);
            assertTrue(eval.contains("https://example.com/app.js:12:7"), eval);
            assertTrue(eval.contains("eval('1') FAKE ENTRY"), eval);
            String image = messages.getAllValues().get(1);
            assertTrue(image.contains("\"img-src\""), image);
            assertTrue(image.contains("\"https://images.example.org/a.png\""),
                    image);
        }
    }

    @Test
    void warn_browserReportsFromOneUi_stopLoggingAtTheLimitOfTheUi() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        MockUI flooding = new MockUI(setup.getSession());
        flooding.doInit(null, 1, "app");
        MockUI other = new MockUI(setup.getSession());
        other.doInit(null, 2, "app");
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        // The number of reports that are taken from a UI at most
        int limit = 100;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            ArrayNode reports = JacksonUtils.createArrayNode();
            for (int i = 0; i < limit + 5; i++) {
                reports.add(createBrowserReport("img-src",
                        "https://images" + i + ".example.org/a.png",
                        "https://example.com/view.js", ""));
            }
            fireBrowserReports(flooding, reports);
            // A client that sends more does not keep other pages from being
            // logged
            fireBrowserReports(other,
                    JacksonUtils.createArrayNode()
                            .add(createBrowserReport("script-src", "eval",
                                    "https://example.com/app.js", "")));
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        verify(logger, times(limit + 1)).warn(messages.capture());
        String last = messages.getAllValues().get(limit - 1);
        assertTrue(last.contains("images" + (limit - 1) + "."), last);
        assertTrue(last.contains("further ones from it are not logged"), last);
        String beforeLast = messages.getAllValues().get(limit - 2);
        assertFalse(beforeLast.contains("further ones from it are not logged"),
                beforeLast);
        assertTrue(messages.getAllValues().get(limit).contains("eval"));
    }

    @Test
    void warn_browserReportAtTheLimitOfTheUiAlreadyLogged_onlyLimitLogged() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        MockUI initializedUi = new MockUI(setup.getSession());
        initializedUi.doInit(null, 1, "app");
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        int limit = 100;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            ArrayNode reports = JacksonUtils.createArrayNode();
            for (int i = 0; i < limit; i++) {
                // The last one repeats the first one
                reports.add(createBrowserReport("img-src",
                        "https://images" + (i % (limit - 1))
                                + ".example.org/a.png",
                        "https://example.com/view.js", ""));
            }
            fireBrowserReports(initializedUi, reports);
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        verify(logger, times(limit)).warn(messages.capture());
        String last = messages.getAllValues().get(limit - 1);
        assertTrue(last.startsWith("The page has now sent " + limit), last);
        assertFalse(last.contains("img-src"), last);
    }

    @Test
    void warn_browserReportsBeyondTheRememberedLimit_startOver() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        // The number of logged violations that a service remembers, and of
        // reports that a UI may send
        int remembered = 1000;
        int perUi = 100;
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            int uiId = 1;
            for (int first = 0; first <= remembered; first += perUi - 1) {
                MockUI reportingUi = new MockUI(setup.getSession());
                reportingUi.doInit(null, uiId++, "app");
                ArrayNode reports = JacksonUtils.createArrayNode();
                // One less than the limit, so that no limit note is logged
                for (int i = first; i < Math.min(first + perUi - 1,
                        remembered + 1); i++) {
                    reports.add(createImageReport(i));
                }
                fireBrowserReports(reportingUi, reports);
            }
            // The set started over with the last one, so the first one is
            // new again and the last one is not
            MockUI again = new MockUI(setup.getSession());
            again.doInit(null, uiId, "app");
            fireBrowserReports(again,
                    JacksonUtils.createArrayNode().add(createImageReport(0))
                            .add(createImageReport(remembered)));
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        verify(logger, times(remembered + 2)).warn(messages.capture());
        List<String> all = messages.getAllValues();
        assertTrue(all.get(remembered).contains("images" + remembered + "."),
                all.get(remembered));
        assertTrue(all.get(remembered + 1).contains("images0."),
                all.get(remembered + 1));
    }

    private static ObjectNode createImageReport(int origin) {
        return createBrowserReport("img-src",
                "https://images" + origin + ".example.org/a.png",
                "https://example.com/view.js", "");
    }

    @Test
    void warn_browserReportsOfInlineCode_identifiedByTheirCode() {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        MockUI initializedUi = new MockUI(setup.getSession());
        initializedUi.doInit(null, 1, "app");
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            fireBrowserReports(initializedUi,
                    JacksonUtils.createArrayNode()
                            .add(createBrowserReport("script-src-attr",
                                    "inline", "https://example.com/", "a()"))
                            .add(createBrowserReport("script-src-attr",
                                    "inline", "https://example.com/", "b()"))
                            .add(createBrowserReport("script-src-attr",
                                    "inline", "https://example.com/", "a()")));
        }

        ArgumentCaptor<String> messages = ArgumentCaptor.forClass(String.class);
        verify(logger, times(2)).warn(messages.capture());
        assertTrue(messages.getAllValues().get(0).contains("\"a()\""));
        assertTrue(messages.getAllValues().get(1).contains("\"b()\""));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void warn_browserReportsOfDisabledOrInertUi_logged(boolean inert) {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        MockUI initializedUi = new MockUI(setup.getSession());
        initializedUi.doInit(null, 1, "app");
        if (inert) {
            // A modal component makes the rest of the UI inert
            initializedUi.addModal(new RouteView());
            // Inertness applies once the changes are collected for the client
            initializedUi.getInternals().getStateTree()
                    .collectChanges(change -> {
                    });
            assertTrue(initializedUi.getElement().getNode().isInert());
        } else {
            initializedUi.setEnabled(false);
        }
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            fireBrowserReports(initializedUi,
                    JacksonUtils.createArrayNode()
                            .add(createBrowserReport("script-src", "eval",
                                    "https://example.com/app.js", "")));
        }

        verify(logger).warn(org.mockito.ArgumentMatchers.anyString());
    }

    @ParameterizedTest
    @MethodSource("browserReportMessages")
    void warn_browserReport_messageDescribesIt(ObjectNode report,
            List<String> expected, List<String> unexpected) {
        setup.getDeploymentConfiguration()
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);
        MockUI initializedUi = new MockUI(setup.getSession());
        initializedUi.doInit(null, 1, "app");
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(
                            ContentSecurityPolicyViolationReporter.class))
                    .thenReturn(logger);

            fireBrowserReports(initializedUi,
                    JacksonUtils.createArrayNode().add(report));
        }

        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(logger).warn(message.capture());
        for (String part : expected) {
            assertTrue(message.getValue().contains(part), message.getValue());
        }
        for (String part : unexpected) {
            assertFalse(message.getValue().contains(part), message.getValue());
        }
    }

    static Stream<Arguments> browserReportMessages() {
        ObjectNode withoutSource = JacksonUtils.createObjectNode();
        withoutSource.put("effectiveDirective", "font-src");
        withoutSource.put("blockedURI", "https://fonts.example.org/a.woff2");
        return Stream.of(
                Arguments.of(
                        createBrowserReport("script-src-elem", "inline",
                                "https://example.com/", ""),
                        List.of("inline JavaScript"),
                        List.of("inline style", "To allow it")),
                Arguments.of(
                        createBrowserReport("style-src-attr", "inline",
                                "https://example.com/", ""),
                        List.of("an inline style"),
                        List.of("inline JavaScript")),
                Arguments.of(
                        createBrowserReport("script-src", "eval",
                                "https://example.com/app.js", "x".repeat(300)),
                        List.of("\"" + "x".repeat(200) + "...\""),
                        List.of("x".repeat(201), "To allow it")),
                Arguments.of(
                        createBrowserReport("script-src-elem",
                                "https://cdn.example.org/lib.js",
                                "https://example.com/", ""),
                        List.of("with a <script> element"),
                        List.of("to the directive")),
                Arguments.of(withoutSource, List.of("\"font-src\"",
                        "\"https://fonts.example.org/a.woff2\".",
                        "nothing is blocked yet",
                        "add \"https://fonts.example.org\" to the directive"),
                        List.of(", in ", "It begins with")),
                Arguments.of(createBrowserReport("img-src",
                        "https://images.example.org/a.png?token=secret#part",
                        "https://example.com/view.js?v=secret", ""),
                        List.of("\"https://images.example.org/a.png\", in "
                                + "https://example.com/view.js:12:7."),
                        List.of("secret", "part")));
    }

    private static ObjectNode createBrowserReport(String directive,
            String blockedUri, String sourceFile, String sample) {
        ObjectNode report = JacksonUtils.createObjectNode();
        report.put("effectiveDirective", directive);
        report.put("blockedURI", blockedUri);
        report.put("sourceFile", sourceFile);
        report.put("lineNumber", 12);
        report.put("columnNumber", 7);
        report.put("sample", sample);
        return report;
    }

    private static void fireBrowserReports(UI ui, ArrayNode reports) {
        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.set("event.detail", reports);
        ui.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new com.vaadin.flow.dom.DomEvent(ui.getElement(),
                        "vaadin-content-security-policy-violations",
                        eventData));
    }

    private static void reportFromComponent(String detail) {
        ContentSecurityPolicyViolationReporter.reportStringJavaScript(detail);
    }

    private static void reportFromOtherComponent(String detail) {
        ContentSecurityPolicyViolationReporter.reportStringJavaScript(detail);
    }

    private void executeJsOnUi() {
        ui.getElement().executeJs("return 1");
    }

    private void executeJsOnUi(String expression, Object... parameters) {
        ui.getElement().executeJs(expression, parameters);
    }

    private static void assertTraceLeadsFromApiToTest(Throwable violation,
            Class<?> api, String method) {
        StackTraceElement[] stack = violation.getStackTrace();
        assertTrue(api.isAssignableFrom(loadClass(stack[0].getClassName())),
                stack[0].toString());
        assertEquals(method, stack[0].getMethodName());
        assertTrue(Stream.of(stack)
                .noneMatch(frame -> frame.getClassName()
                        .equals(ContentSecurityPolicyViolationReporter.class
                                .getName())),
                Arrays.toString(stack));
    }

    private static Class<?> loadClass(String className) {
        try {
            return Class.forName(className);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }
}
