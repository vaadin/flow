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

import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Direction;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import com.vaadin.flow.component.internal.UIInternals.JavaScriptInvocation;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.Element.ElementJs;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.js.OptionalElement;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.js.internal.JsFunctions;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.ui.Dependency;
import com.vaadin.flow.shared.ui.LoadMode;
import com.vaadin.tests.util.MockDeploymentConfiguration;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PageTest {

    @JsDefinition
    interface TestPageJs extends JsInvokers {
        @JsExpression("window.alert($0)")
        void showGreeting(String greeting);

        @JsExpression("return navigator.clipboard.readText()")
        PendingJavaScriptResult readText();
    }

    @Test
    void executeJsWithDefinition_schedulesTheCallOnNothingInParticular() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().executeJs(TestPageJs.class).showGreeting("Hello");

        JavaScriptInvocation invocation = mockUI.onlyScheduledInvocation();
        assertEquals(
                new JsCall(TestPageJs.class, "showGreeting", List.of("Hello")),
                invocation.getJsCall());
        assertEquals(Arrays.asList("Hello", null), invocation.getParameters(),
                "the arguments should be followed by nothing to run the function on");
    }

    @JsDefinition
    @JsDefinitionImport(from = "./connector.js")
    interface ConnectorJs extends JsModuleInvokers {
        void initLazy(String id);
    }

    @Test
    void executeModuleJs_methodWithoutExpression_scheduledOnNothingInParticular() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().executeModuleJs(ConnectorJs.class).initLazy("grid");

        JavaScriptInvocation invocation = mockUI.onlyScheduledInvocation();
        assertEquals(new JsCall(ConnectorJs.class, "initLazy", List.of("grid")),
                invocation.getJsCall());
        assertEquals(Arrays.asList("grid", null), invocation.getParameters(),
                "the arguments should be followed by nothing to run the function on");
    }

    @JsDefinition
    @JsDefinitionImport(from = "./chart-connector.js")
    interface ChartConnectorJs extends JsModuleInvokers {
        void setData(Component chart, String data);

        void linkLegend(Element chart, @OptionalElement Element legend);

        void linkChart(@OptionalElement Element legend, Element chart);

        void showAny(Object target);

        void showHasElement(HasElement target);

        @OptionalElement
        void reset(Element chart, Element legend);

        void init(@OptionalElement Component chart);
    }

    @Test
    void executeModuleJs_ownerArgumentHiddenOrNotAttached_heldUntilShown() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        chart.setVisible(false);
        ChartConnectorJs connector = mockUI.getPage()
                .executeModuleJs(ChartConnectorJs.class);

        connector.setData(chart, "secret");
        assertEquals(List.of(), dumpJsCalls(mockUI),
                "a call should wait for its owner to be attached");

        mockUI.add(chart);
        assertEquals(List.of(), dumpJsCalls(mockUI),
                "a call should not carry the data of a hidden owner");

        chart.setVisible(true);
        assertEquals(List.of(new JsCall(ChartConnectorJs.class, "setData",
                List.of(chart, "secret"))), dumpJsCalls(mockUI));
    }

    @Test
    void executeModuleJs_ownerDetachedWhileHeld_callDiscarded() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        chart.setVisible(false);
        mockUI.add(chart);

        mockUI.getPage().executeModuleJs(ChartConnectorJs.class).setData(chart,
                "secret");
        assertEquals(List.of(), dumpJsCalls(mockUI));

        mockUI.remove(chart);
        chart.setVisible(true);
        mockUI.add(chart);
        assertEquals(List.of(), dumpJsCalls(mockUI));
    }

    @JsDefinition
    interface FocusJs extends JsInvokers {
        @JsExpression("$0.focus()")
        void focus(Element target);
    }

    @Test
    void executeJsWithDefinition_ownerArgumentHiddenOrNull_heldOnlyForTheElement() {
        MockUI mockUI = new MockUI();
        Element hidden = new Element("input");
        mockUI.getElement().appendChild(hidden);
        hidden.setVisible(false);

        mockUI.getPage().executeJs(FocusJs.class).focus(hidden);
        mockUI.getPage().executeJs(FocusJs.class).focus(null);

        assertEquals(
                List.of(new JsCall(FocusJs.class, "focus",
                        Arrays.asList((Object) null))),
                dumpJsCalls(mockUI),
                "a call with no element to hold it for should be sent at once");
    }

    @Test
    void executeModuleJs_optionalElement_doesNotHoldTheCall() {
        MockUI mockUI = new MockUI();
        Element chart = new Element("div");
        Element legend = new Element("div");
        mockUI.getElement().appendChild(chart, legend);
        legend.setVisible(false);
        ChartConnectorJs connector = mockUI.getPage()
                .executeModuleJs(ChartConnectorJs.class);

        connector.linkLegend(chart, legend);
        assertEquals(
                List.of(new JsCall(ChartConnectorJs.class, "linkLegend",
                        List.of(chart, legend))),
                dumpJsCalls(mockUI),
                "a hidden optional element should not hold the call");

        connector.linkChart(legend, chart);
        assertEquals(
                List.of(new JsCall(ChartConnectorJs.class, "linkChart",
                        List.of(legend, chart))),
                dumpJsCalls(mockUI),
                "an optional element listed first should not own the call");

        chart.setVisible(false);
        connector.linkLegend(chart, legend);
        connector.reset(chart, legend);
        assertEquals(
                List.of(new JsCall(ChartConnectorJs.class, "reset",
                        List.of(chart, legend))),
                dumpJsCalls(mockUI),
                "the first required element should own the call, and a method annotated with @OptionalElement should wait for none");

        connector.linkChart(legend, chart);
        assertEquals(List.of(), dumpJsCalls(mockUI),
                "a required element after an optional one should own the call");
        chart.setVisible(true);
        assertEquals(List.of(
                new JsCall(ChartConnectorJs.class, "linkLegend",
                        List.of(chart, legend)),
                new JsCall(ChartConnectorJs.class, "linkChart",
                        List.of(legend, chart))),
                dumpJsCalls(mockUI));
    }

    @Test
    void executeModuleJs_elementThroughOtherParameterType_doesNotHoldTheCall() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        mockUI.add(chart);
        chart.setVisible(false);
        ChartConnectorJs connector = mockUI.getPage()
                .executeModuleJs(ChartConnectorJs.class);

        connector.showAny(chart.getElement());
        connector.showHasElement(chart);

        assertEquals(
                List.of(new JsCall(ChartConnectorJs.class, "showAny",
                        List.of(chart.getElement())),
                        new JsCall(ChartConnectorJs.class, "showHasElement",
                                List.of(chart))),
                dumpJsCalls(mockUI),
                "only a parameter declared as an element type should own the call");
    }

    @JsDefinition
    @JsDefinitionImport(from = "./chart-connector.js")
    interface TwoOwnersModuleJs extends JsModuleInvokers {
        void link(Element chart, Element legend);
    }

    @JsDefinition
    interface TwoOwnersJs extends JsInvokers {
        @JsExpression("$0.append($1)")
        void move(Element target, Component child);

        @JsExpression("$0.replaceChildren()")
        void clear(Element target);
    }

    @Test
    void executeJsWithDefinition_twoPossibleOwners_refused() {
        MockUI mockUI = new MockUI();
        Page uiPage = mockUI.getPage();

        Map<Class<?>, String> methods = Map.of(TwoOwnersModuleJs.class,
                " has link ", TwoOwnersJs.class, " has move ");
        methods.forEach((definition, method) -> {
            String message = assertThrows(IllegalArgumentException.class,
                    () -> obtain(uiPage, definition)).getMessage();
            assertTrue(message.contains(definition.getName() + method)
                    && message.contains("@OptionalElement")
                    && message.contains("owner of a call through the page is"
                            + " ambiguous"),
                    message);
        });

        Element chart = new Element("div");
        mockUI.getElement().appendChild(chart);
        chart.executeJs(TwoOwnersJs.class).clear(chart);
        assertEquals(
                List.of(new JsCall(TwoOwnersJs.class, "clear", List.of(chart))),
                dumpJsCalls(mockUI),
                "the interface should still work on an element, which owns the call");
    }

    @SuppressWarnings("unchecked")
    private static Object obtain(Page page, Class<?> definition) {
        return JsModuleInvokers.class.isAssignableFrom(definition)
                ? page.executeModuleJs(
                        (Class<? extends JsModuleInvokers>) definition)
                : page.executeJs((Class<? extends JsInvokers>) definition);
    }

    @Test
    void executeModuleJs_ownerArgument_queuedLikeTheElementCalls() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        mockUI.add(chart);
        Page uiPage = mockUI.getPage();

        chart.getElement().executeJs(TestPageJs.class).showGreeting("before");
        uiPage.executeModuleJs(ChartConnectorJs.class).setData(chart, "data");
        chart.getElement().executeJs(TestPageJs.class).showGreeting("after");
        uiPage.executeJs(FocusJs.class).focus(null);

        assertEquals(List.of(
                new JsCall(FocusJs.class, "focus",
                        Arrays.asList((Object) null)),
                new JsCall(TestPageJs.class, "showGreeting", List.of("before")),
                new JsCall(ChartConnectorJs.class, "setData",
                        List.of(chart, "data")),
                new JsCall(TestPageJs.class, "showGreeting", List.of("after"))),
                dumpJsCalls(mockUI),
                "a call for an element should keep its place among the calls of the element, after the page calls for no element");
    }

    @Test
    void executeModuleJs_optionalElementSetupInOnAttach_runsBeforeTheElementCalls() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        // Scheduled before attach, like a call made in a constructor
        chart.getElement().executeJs(TestPageJs.class).showGreeting("after");
        chart.addAttachListener(event -> mockUI.getPage()
                .executeModuleJs(ChartConnectorJs.class).init(chart));

        mockUI.add(chart);

        assertEquals(List.of(
                new JsCall(ChartConnectorJs.class, "init", List.of(chart)),
                new JsCall(TestPageJs.class, "showGreeting", List.of("after"))),
                dumpJsCalls(mockUI),
                "a setup call that waits for no element should run before the calls of the element");

        // Removed in the round trip of the call, so the call waits for the
        // chart to be attached again
        mockUI.getPage().executeModuleJs(ChartConnectorJs.class).setData(chart,
                "data");
        mockUI.remove(chart);
        assertEquals(List.of(), dumpJsCalls(mockUI));
        mockUI.add(chart);

        assertEquals(List.of(
                new JsCall(ChartConnectorJs.class, "init", List.of(chart)),
                new JsCall(ChartConnectorJs.class, "setData",
                        List.of(chart, "data"))),
                dumpJsCalls(mockUI),
                "a setup call that waits for no element should also run before a call that waited for the element to be attached again");
    }

    @Test
    void executeModuleJs_ownerReattached_waitingCallRunsBeforeOwnedSetupInOnAttach() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        mockUI.add(chart);
        dumpJsCalls(mockUI);
        chart.addAttachListener(event -> chart.getElement()
                .executeJs(TestPageJs.class).showGreeting("setup"));

        // Removed in the round trip of the call, so the call waits for the
        // chart to be attached again
        mockUI.getPage().executeModuleJs(ChartConnectorJs.class).setData(chart,
                "data");
        mockUI.remove(chart);
        assertEquals(List.of(), dumpJsCalls(mockUI));
        mockUI.add(chart);

        assertEquals(List.of(
                new JsCall(ChartConnectorJs.class, "setData",
                        List.of(chart, "data")),
                new JsCall(TestPageJs.class, "showGreeting", List.of("setup"))),
                dumpJsCalls(mockUI),
                "a call that waited for its owner should run before a setup call of the owner made on attach");
    }

    @Test
    void executeModuleJs_callMadeWhileOwnerDetached_queuedWhenTheElementFiresItsAttachListeners() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        chart.getElement().addAttachListener(event -> chart.getElement()
                .executeJs(TestPageJs.class).showGreeting("element"));
        chart.addAttachListener(event -> chart.getElement()
                .executeJs(TestPageJs.class).showGreeting("component"));
        mockUI.add(chart);
        dumpJsCalls(mockUI);
        mockUI.remove(chart);

        mockUI.getPage().executeModuleJs(ChartConnectorJs.class).setData(chart,
                "data");
        mockUI.add(chart);

        assertEquals(
                List.of(new JsCall(TestPageJs.class, "showGreeting",
                        List.of("element")),
                        new JsCall(ChartConnectorJs.class, "setData",
                                List.of(chart, "data")),
                        new JsCall(TestPageJs.class, "showGreeting",
                                List.of("component"))),
                dumpJsCalls(mockUI),
                "a call made while its owner is detached should be queued after the element attach listeners added before it, and before the component attach listeners");
    }

    @Test
    void executeModuleJs_ownerMovedBeforeResponse_callKept() {
        MockUI mockUI = new MockUI();
        ChartComponent chart = new ChartComponent();
        mockUI.add(chart);

        mockUI.getPage().executeModuleJs(ChartConnectorJs.class).setData(chart,
                "data");
        mockUI.remove(chart);
        mockUI.add(chart);

        assertEquals(List.of(new JsCall(ChartConnectorJs.class, "setData",
                List.of(chart, "data"))), dumpJsCalls(mockUI));
    }

    @Tag("div")
    private static class ChartComponent extends Component {
    }

    private static List<JsCall> dumpJsCalls(MockUI mockUI) {
        return mockUI.dumpPendingJsInvocations().stream()
                .map(pending -> pending.getInvocation().getJsCall()).toList();
    }

    // Only extended, so not annotated
    interface PopoverJs extends JsInvokers {
        void showPopover();
    }

    @JsDefinition
    interface MenuJs extends PopoverJs {
        @JsExpression("window.alert($0)")
        void showGreeting(String greeting);
    }

    @JsDefinition
    interface OwnPopoverJs extends JsInvokers {
        @JsExpression("window.alert($0)")
        void showGreeting(String greeting);

        void showPopover();
    }

    @Test
    void executeJsWithDefinition_ownMethodWithoutExpression_refusedForThePageButRunOnAnElement() {
        assertRefusedForThePageButRunOnAnElement(OwnPopoverJs.class,
                OwnPopoverJs::showPopover);
    }

    @Test
    void executeJsWithDefinition_inheritedMethodWithoutExpression_refusedForThePageButRunOnAnElement() {
        assertRefusedForThePageButRunOnAnElement(MenuJs.class,
                MenuJs::showPopover);
    }

    @JsDefinition
    interface ToggleJs extends JsInvokers {
        void toggleAttribute(String name);

        void toggleAttribute(String name, boolean force);
    }

    @Test
    void executeJsWithDefinition_overloadsWithoutExpression_namedOnce() {
        Page uiPage = new MockUI().getPage();

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> uiPage.executeJs(ToggleJs.class));

        assertTrue(
                exception.getMessage()
                        .contains(" has toggleAttribute without @JsExpression"),
                exception.getMessage());
    }

    @Test
    void executeJsWithContext_methodsWithoutExpression_runOnTheResolvedObjectAndOwnersStillHold() {
        MockUI mockUI = new MockUI();
        Element hidden = new Element("input");
        mockUI.getElement().appendChild(hidden);
        hidden.setVisible(false);
        JsFunction window = JsFunctions.window();

        mockUI.getPage().executeJs(FocusJs.class, window).focus(hidden);
        mockUI.getPage().executeJs(ToggleJs.class, window)
                .toggleAttribute("hidden");

        List<PendingJavaScriptInvocation> sent = mockUI
                .dumpPendingJsInvocations();
        assertEquals(1, sent.size(),
                "the call owned by the hidden element should be held: " + sent);
        JavaScriptInvocation invocation = sent.get(0).getInvocation();
        assertEquals(new JsCall(ToggleJs.class, "toggleAttribute",
                List.of("hidden")), invocation.getJsCall());
        assertEquals(Arrays.asList("hidden", null), invocation.getParameters(),
                "a call through the page should have no element to pass to the context");
        assertSame(window, invocation.getContext());

        hidden.setVisible(true);
        List<PendingJavaScriptInvocation> released = mockUI
                .dumpPendingJsInvocations();
        assertEquals(1, released.size());
        assertEquals(Arrays.asList(hidden, null),
                released.get(0).getInvocation().getParameters());
        assertSame(window, released.get(0).getInvocation().getContext(),
                "a held call should keep its context");
    }

    private static <T extends JsInvokers> void assertRefusedForThePageButRunOnAnElement(
            Class<T> definition, SerializableConsumer<T> showPopover) {
        MockUI mockUI = new MockUI();
        Page uiPage = mockUI.getPage();

        // Calls the method of the same name on this, which a call through the
        // page does not have
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> uiPage.executeJs(definition));
        assertTrue(exception.getMessage().contains("showPopover"),
                exception.getMessage());

        Element element = new Element("div");
        mockUI.getElement().appendChild(element);
        showPopover.accept(element.executeJs(definition));
        mockUI.getInternals().getStateTree()
                .runExecutionsBeforeClientResponse();

        JavaScriptInvocation invocation = mockUI.onlyScheduledInvocation();
        assertEquals(new JsCall(definition, "showPopover", List.of()),
                invocation.getJsCall());
        assertEquals("return this.showPopover();", invocation.getExpression());
        assertEquals(List.of(element), invocation.getParameters());
    }

    @Test
    void executeJs_nullParameterArray_treatedAsNoParameters() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().executeJs("foo", (Object[]) null);

        JavaScriptInvocation invocation = mockUI.onlyScheduledInvocation();
        assertEquals("foo", invocation.getExpression());
        assertEquals(List.of(), invocation.getParameters());
    }

    @Test
    void executeJsWithDefinition_methodDeclaringAResult_answersWithTheExecution() {
        MockUI mockUI = new MockUI();

        PendingJavaScriptResult result = mockUI.getPage()
                .executeJs(TestPageJs.class).readText();
        List<String> values = new ArrayList<>();
        result.then(String.class, values::add);

        List<PendingJavaScriptInvocation> invocations = mockUI.getInternals()
                .dumpPendingJavaScriptInvocations();
        assertEquals(1, invocations.size());
        assertSame(result, invocations.get(0),
                "the scheduled invocation is what the method answers with");
        assertTrue(invocations.get(0).isSubscribed(),
                "and the return value should be asked for from the client");

        invocations.get(0).complete(JacksonUtils.createNode("text"));
        assertEquals(List.of("text"), values);
    }

    private class TestUI extends UI {
        @Override
        public Page getPage() {
            return page;
        }
    }

    private class TestPage extends Page {

        private int count = 0;

        private String expression;

        private Object firstParam;

        public TestPage(UI ui) {
            super(ui);
        }

        @Override
        public PendingJavaScriptResult executeJs(String expression,
                Object... parameters) {
            this.expression = expression;
            firstParam = parameters[0];
            count++;
            return null;
        }
    }

    private UI ui = new TestUI();

    private TestPage page = new TestPage(ui);

    private BrowserWindowResizeListener listener = event -> {
    };

    @Test

    void addNullAsAListener_trows() {
        assertThrows(NullPointerException.class, () -> {
            page.addBrowserWindowResizeListener(null);
        });
    }

    @Test
    void retrieveExtendedClientDetails_twice_jsOnceAndCallbackTwice() {
        // given
        final MockUI mockUI = new MockUI();
        final Page page = new Page(mockUI) {
            @Override
            public <T extends JsInvokers> T executeJs(Class<T> definitionType) {
                // The details are asked for through declared JavaScript, so
                // the stub has to answer that call rather than an expression
                return JsDefinitionProxy.create(definitionType,
                        JsDefinitionProxy.Role.PAGE, call -> {
                            super.executeJs(call.getExpression());
                            return answerWithDetails();
                        });
            }

            @Override
            public PendingJavaScriptResult executeJs(String expression,
                    Object... params) {
                super.executeJs(expression, params);
                return answerWithDetails();
            }

            private PendingJavaScriptResult answerWithDetails() {
                return new PendingJavaScriptResult() {

                    @Override
                    public boolean cancelExecution() {
                        return false;
                    }

                    @Override
                    public boolean isSentToBrowser() {
                        return false;
                    }

                    @Override
                    public void then(
                            SerializableConsumer<JsonNode> resultHandler,
                            SerializableConsumer<String> errorHandler) {
                        final HashMap<String, String> params = new HashMap<>();
                        params.put("v-sw", "2560");
                        params.put("v-sh", "1450");
                        params.put("v-tzo", "-270");
                        params.put("v-rtzo", "-210");
                        params.put("v-dstd", "60");
                        params.put("v-dston", "true");
                        params.put("v-tzid", "Asia/Tehran");
                        params.put("v-curdate", "1555000000000");
                        params.put("v-td", "false");
                        params.put("v-wn", "ROOT-1234567-0.1234567");
                        resultHandler.accept(JacksonUtils.createObject(params,
                                JacksonUtils::createNode));
                    }
                };
            }
        };
        mockUI.setPage(page);
        final AtomicInteger callbackInvocations = new AtomicInteger();
        final Page.ExtendedClientDetailsReceiver receiver = details -> {
            callbackInvocations.incrementAndGet();
        };

        // when
        page.retrieveExtendedClientDetails(receiver);
        page.retrieveExtendedClientDetails(receiver);

        // then
        final int jsInvocations = mockUI.getInternals()
                .dumpPendingJavaScriptInvocations().size();
        assertEquals(1, jsInvocations);
        assertEquals(2, callbackInvocations.get());
    }

    @Test
    void reload_runsTheDeclaredJavaScript() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().reload();

        List<PendingJavaScriptInvocation> invocations = mockUI.getInternals()
                .dumpPendingJavaScriptInvocations();
        assertEquals(1, invocations.size());
        assertEquals(new JsCall(Page.PageJs.class, "reload", List.of()),
                invocations.get(0).getInvocation().getJsCall());
    }

    @Test
    void addBrowserWindowResizeListener_runsTheDeclaredJavaScriptOnTheUiElement() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().addBrowserWindowResizeListener(listener);

        JavaScriptInvocation invocation = mockUI.onlyScheduledInvocation();
        assertEquals(
                new JsCall(ElementJs.class, "forwardWindowResize", List.of()),
                invocation.getJsCall());
        assertEquals(List.of(mockUI.getElement()), invocation.getParameters(),
                "the resize event should be dispatched on the UI element");
    }

    @Test
    void fetchPageDirection_consumerReceivesTheDirection() {
        MockUI mockUI = new MockUI();
        AtomicReference<Direction> received = new AtomicReference<>();

        mockUI.getPage().fetchPageDirection(received::set);

        List<PendingJavaScriptInvocation> invocations = mockUI.getInternals()
                .dumpPendingJavaScriptInvocations();
        assertEquals(1, invocations.size());
        assertEquals(new JsCall(Page.PageJs.class, "readDirection", List.of()),
                invocations.get(0).getInvocation().getJsCall(),
                "the direction should be asked for through the declared JavaScript");

        invocations.get(0).complete(JacksonUtils.createNode("rtl"));
        assertEquals(Direction.RIGHT_TO_LEFT, received.get());
    }

    @Test
    void fetchCurrentUrl_consumerReceivesCorrectURL() {
        // given
        final UI mockUI = new MockUI();
        final AtomicReference<URL> callbackInvocations = new AtomicReference<>();
        final SerializableConsumer<URL> receiver = details -> {
            callbackInvocations.compareAndSet(null, details);
        };

        // when
        mockUI.getPage().fetchCurrentURL(receiver);

        // then
        List<PendingJavaScriptInvocation> invocations = mockUI.getInternals()
                .dumpPendingJavaScriptInvocations();
        assertEquals(1, invocations.size());
        assertEquals(new JsCall(Page.PageJs.class, "getHref", List.of()),
                invocations.get(0).getInvocation().getJsCall(),
                "the address should be asked for through the declared JavaScript");

        invocations.get(0).complete(
                JacksonUtils.createNode("http://localhost:8080/home"));
        assertEquals("http://localhost:8080/home",
                callbackInvocations.get().toString(), "Returned URL was wrong");
    }

    @Test
    void fetchCurrentUrl_passNullCallback_throwsNullPointerException() {
        final UI mockUI = new MockUI();
        Page page = new Page(mockUI);
        assertThrows(NullPointerException.class,
                () -> page.fetchCurrentURL(null));
    }

    @Test
    void addJsModule_accepts_onlyExternalAndStartingSlash() {
        List<String> urls = new LinkedList<>();
        urls.add("http://sample.com/mod.js");
        urls.add("https://sample.com/mod.js");
        urls.add("//sample.com/mod.js");
        urls.add("/mod.js");

        for (String url : urls) {
            page.addJsModule(url);
        }

        Collection<Dependency> pendingSendToClient = ui.getInternals()
                .getDependencyList().getPendingSendToClient();

        assertEquals(4, pendingSendToClient.size(),
                "There should be 4 dependencies added.");

        for (Dependency dependency : pendingSendToClient) {
            assertEquals(Dependency.Type.JS_MODULE, dependency.getType(),
                    "Dependency should be a JSModule");
            assertEquals(LoadMode.EAGER, dependency.getLoadMode(),
                    "JS module dependency should be EAGER");

            assertTrue(urls.contains(dependency.getUrl()),
                    "Dependency " + dependency.getUrl()
                            + " is not found in the source list.");

            urls.remove(dependency.getUrl());
        }

        assertEquals(0, urls.size(), "Not all urls were added as dependencies");
    }

    @Test
    void addJsModule_rejects_files() {
        try {
            page.addJsModule("mod.js");

            fail("Adding a file without starting \"/\" is not to be allowed.");
        } catch (IllegalArgumentException e) {
        }
    }

    @Test
    void executeJavaScript_delegatesToExecJs() {
        AtomicReference<String> invokedExpression = new AtomicReference<>();
        AtomicReference<Object[]> invokedParams = new AtomicReference<>();

        Page page = new Page(new MockUI()) {
            @Override
            public PendingJavaScriptResult executeJs(String expression,
                    Object... parameters) {
                String oldExpression = invokedExpression.getAndSet(expression);
                assertNull(oldExpression, "There should be no old expression");

                Object[] oldParams = invokedParams.getAndSet(parameters);
                assertNull(oldParams, "There should be no old params");

                return null;
            }
        };

        PendingJavaScriptResult executionCanceler = page.executeJs("foo", 1,
                true);

        assertNull(executionCanceler);

        assertEquals("foo", invokedExpression.get());
        assertEquals(Integer.valueOf(1), invokedParams.get()[0]);
        assertEquals(Boolean.TRUE, invokedParams.get()[1]);
    }

    @Test
    void setLocation_opensInThisWindow() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().setLocation("/logout-landing");

        assertEquals(List.of(openCall("/logout-landing", "_self")),
                collectCalls(mockUI));
    }

    @Test
    void open_dispatchesRedirectPendingAndStopsTheApplicationBeforeOpening() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().open("https://example.com", "_blank");

        List<JsCall> calls = collectCalls(mockUI);
        assertEquals(List.of(openCall("https://example.com", "_blank")), calls);
        // Other client side reloads, such as the one of Vite, wait for the
        // event, and a client that is still running would try to talk to the
        // server while the page unloads
        String expression = calls.get(0).getExpression();
        int eventDispatchIndex = expression.indexOf("vaadin-redirect-pending");
        int stopIndex = expression
                .indexOf("$executionContext.stopApplication()");
        int windowOpenIndex = expression.indexOf("window.open");
        assertTrue(
                eventDispatchIndex >= 0 && eventDispatchIndex < stopIndex
                        && stopIndex < windowOpenIndex,
                "the event should be dispatched and the application stopped before window.open: "
                        + expression);
    }

    @Test
    void open_unsafeScheme_throws() {
        MockUI mockUI = new MockUI();

        Page mockPage = mockUI.getPage();

        assertThrows(IllegalArgumentException.class,
                () -> mockPage.open("javascript:alert(1)"));
        assertThrows(IllegalArgumentException.class,
                () -> mockPage.open("javascript:alert(1)", "_blank"));
        assertEquals(List.of(), collectCalls(mockUI),
                "an unsafe URL should not reach the client");
    }

    @Test
    void setLocation_unsafeScheme_throws() {
        MockUI mockUI = new MockUI();

        Page mockPage = mockUI.getPage();

        assertThrows(IllegalArgumentException.class,
                () -> mockPage.setLocation("javascript:alert(1)"));
        assertEquals(List.of(), collectCalls(mockUI),
                "an unsafe URL should not reach the client");
    }

    @Test
    void open_nullUrl_throwsWithUsefulMessage() {
        MockUI mockUI = new MockUI();

        Page mockPage = mockUI.getPage();

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> mockPage.open(null, "_blank"));
        assertEquals("URL must not be null", ex.getMessage());
        assertEquals(List.of(), collectCalls(mockUI));
    }

    @Test
    void open_unsafeInApplicationConfiguration_usesConfigurationOfOwnUi() {
        // The UI is always known, so the configuration of the right application
        // is used even though the URL is safe according to the framework
        // default
        UI mockUI = createUI("https");

        Page mockPage = mockUI.getPage();

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> mockPage.open("http://example.com"));
        assertTrue(exception.getMessage().contains("http://example.com"));
        assertEquals(List.of(), collectCalls(mockUI),
                "an unsafe URL should not reach the client");
    }

    @Test
    void open_safeInApplicationConfiguration_opens() {
        UI mockUI = createUI("https");

        mockUI.getPage().open("https://example.com");

        assertEquals(List.of(openCall("https://example.com", "_blank")),
                collectCalls(mockUI));
    }

    private static JsCall openCall(String url, String windowName) {
        return new JsCall(Page.NavigationJs.class, "open",
                List.of(url, windowName));
    }

    private static List<JsCall> collectCalls(UI mockUI) {
        return mockUI.getInternals().dumpPendingJavaScriptInvocations().stream()
                .map(invocation -> invocation.getInvocation().getJsCall())
                .toList();
    }

    /**
     * Creates a UI that belongs to an application configured to only allow the
     * given URL schemes, without making the service available through
     * {@link VaadinService#getCurrent()}.
     */
    private UI createUI(String safeUrlSchemes) {
        MockDeploymentConfiguration configuration = new MockDeploymentConfiguration();
        configuration.setApplicationOrSystemProperty(
                InitParameters.URL_SAFE_SCHEMES, safeUrlSchemes);

        VaadinService service = mock(VaadinService.class);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        VaadinSession session = mock(VaadinSession.class);
        when(session.getService()).thenReturn(service);

        UI configuredUI = new UI();
        configuredUI.getInternals().setSession(session);
        return configuredUI;
    }

    @Test
    void openUnsafe_unsafeScheme_opensWithoutValidation() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().openUnsafe("javascript:alert(1)");
        mockUI.getPage().openUnsafe("javascript:alert(1)", "_self");

        assertEquals(
                List.of(openCall("javascript:alert(1)", "_blank"),
                        openCall("javascript:alert(1)", "_self")),
                collectCalls(mockUI));
    }

    @Test
    void setColorScheme_setsStyleProperty() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().setColorScheme(ColorScheme.Value.DARK);

        assertEquals(
                new JsCall(Page.PageJs.class, "setColorScheme",
                        List.of("dark", "dark")),
                mockUI.onlyScheduledJsCall(),
                "the theme and the color scheme should be set to 'dark'");
        assertEquals(ColorScheme.Value.DARK, mockUI.getPage().getColorScheme());
    }

    @Test
    void setColorScheme_lightDark_setsCorrectValues() {
        MockUI mockUI = new MockUI();

        mockUI.getPage().setColorScheme(ColorScheme.Value.LIGHT_DARK);

        // The theme attribute uses a hyphen where the color scheme property
        // uses a space
        assertEquals(
                new JsCall(Page.PageJs.class, "setColorScheme",
                        List.of("light-dark", "light dark")),
                mockUI.onlyScheduledJsCall());
    }

    @Test
    void setColorScheme_nullOrNormal_clearsProperty() {
        // Both mean the same thing: let the document follow the browser again
        for (ColorScheme.Value value : new ColorScheme.Value[] { null,
                ColorScheme.Value.NORMAL }) {
            MockUI mockUI = new MockUI();

            mockUI.getPage().setColorScheme(value);

            assertEquals(
                    new JsCall(Page.PageJs.class, "resetColorScheme",
                            List.of()),
                    mockUI.onlyScheduledJsCall(), "for " + value);
            assertEquals(ColorScheme.Value.NORMAL,
                    mockUI.getPage().getColorScheme());
        }
    }

    @Test
    void settingAndClearingTheColorScheme_declareTheirOwnJavaScript() {
        // The two are told apart by the method that was called, so what each
        // declares is what is left to get wrong
        MockUI mockUI = MockUI.createUI();

        mockUI.getPage().setColorScheme(ColorScheme.Value.DARK);
        assertTrue(mockUI.onlyScheduledJsCall().getExpression()
                .contains("setAttribute('theme', $0)"));

        mockUI.getPage().setColorScheme(null);
        assertTrue(mockUI.onlyScheduledJsCall().getExpression()
                .contains("removeAttribute('theme')"));
    }

    @Test
    void getColorScheme_returnsNormal_whenNotSet() {
        Page page = new Page(new MockUI());
        assertEquals(ColorScheme.Value.NORMAL, page.getColorScheme());
    }

    @Test
    void getColorScheme_returnsCachedValue() {
        MockUI mockUI = new MockUI();
        // Set up ExtendedClientDetails with color scheme
        ExtendedClientDetails details = new ExtendedClientDetails(mockUI, null,
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, "dark", null);
        mockUI.getInternals().setExtendedClientDetails(details);

        Page page = new Page(mockUI);
        assertEquals(ColorScheme.Value.DARK, page.getColorScheme());
    }

    @Test
    void setColorScheme_updatesGetColorScheme() {
        MockUI mockUI = new MockUI();
        // Set up ExtendedClientDetails
        ExtendedClientDetails details = new ExtendedClientDetails(mockUI, null,
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
        mockUI.getInternals().setExtendedClientDetails(details);

        Page page = mockUI.getPage();

        assertEquals(ColorScheme.Value.NORMAL, page.getColorScheme());

        page.setColorScheme(ColorScheme.Value.DARK);
        assertEquals(ColorScheme.Value.DARK, page.getColorScheme());

        page.setColorScheme(ColorScheme.Value.LIGHT);
        assertEquals(ColorScheme.Value.LIGHT, page.getColorScheme());

        page.setColorScheme(null);
        assertEquals(ColorScheme.Value.NORMAL, page.getColorScheme());

        page.setColorScheme(ColorScheme.Value.NORMAL);
        assertEquals(ColorScheme.Value.NORMAL, page.getColorScheme());
    }
}
