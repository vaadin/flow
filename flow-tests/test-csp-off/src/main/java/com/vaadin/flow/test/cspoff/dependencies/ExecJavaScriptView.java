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
package com.vaadin.flow.test.cspoff.dependencies;

import java.io.Serializable;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.test.cspoff.AbstractDivView;

@Route("exec-java-script")
public class ExecJavaScriptView extends AbstractDivView {

    static final String RESERVED_KEYS_JSON = """
            {"node":{"@v-node":1},"fn":{"@v-fn":{"x":1}},\
            "ret":{"@v-return":[1,0]},"nested":[{"@@v-node":1}],\
            "deep":{"a":[{"b":{"@v-node":2}}]}}""";

    @Override
    protected void onShow() {
        NativeButton alertButton = createJsButton("Alert", "alertButton",
                "window.alert($0)", "Hello world");
        NativeButton focusButton = createJsButton("Focus Alert button",
                "focusButton", "$0.focus()", alertButton);
        NativeButton swapText = createJsButton("Swap button texts",
                "swapButton",
                "(function() {var t = $0.textContent; $0.textContent = $1.textContent; $1.textContent = t;})()",
                alertButton, focusButton);
        NativeButton logButton = createJsButton("Log", "logButton",
                "console.log($0)",
                JacksonUtils.createArray(JacksonUtils.createNode("Hello world"),
                        JacksonUtils.createNode(true)));

        NativeButton elementAwaitButton = createButton("Element await button",
                "elementAwaitButton",
                e -> e.getSource().getElement().executeJs("""
                        const result = new Promise((resolve) => {
                          setTimeout(() => resolve(42), 10);
                        });
                        return await result;
                        """).then(Integer.class, success -> {
                    Span span = new Span();
                    span.setId("elementAwaitResult");
                    span.setText("Element execute JS await result: " + success);
                    add(span);
                }, error -> {
                    Span span = new Span();
                    span.setId("elementAwaitResult");
                    span.setText("Element execute JS await error: " + error);
                    add(span);
                }));

        NativeButton pageAwaitButton = createButton("Page await button",
                "pageAwaitButton", e -> UI.getCurrent().getPage().executeJs("""
                        const result = new Promise((resolve) => {
                          setTimeout(() => resolve(72), 10);
                        });
                        return await result;
                        """).then(Integer.class, success -> {
                    Span span = new Span();
                    span.setId("pageAwaitResult");
                    span.setText("Page execute JS await result: " + success);
                    add(span);
                }, error -> {
                    Span span = new Span();
                    span.setId("pageAwaitResult");
                    span.setText("Page execute JS await error: " + error);
                    add(span);
                }));

        NativeButton createElementButton = createButton(
                "Create and update element", "createButton", e -> {
                    Input input = new Input();
                    input.addClassName("newInput");
                    input.getElement().executeJs("this.value=$0",
                            "Value from js");
                    add(input);
                });

        NativeButton beanButton = createButton("Bean Serialization",
                "beanButton", e -> testBeanSerialization());

        NativeButton returnBeanButton = createButton("Return Bean",
                "returnBeanButton", e -> {
                    UI.getCurrent().getPage().executeJs(
                            "return {title: 'ReturnedNested', simple: {name: 'InnerReturned', value: 777, active: true}}")
                            .then(NestedBean.class, bean -> {
                                Div result = new Div();
                                result.setId("returnBeanResult");
                                result.setText("Returned: title=" + bean.title
                                        + ", simple.name=" + bean.simple.name
                                        + ", simple.value=" + bean.simple.value
                                        + ", simple.active="
                                        + bean.simple.active);
                                add(result);

                                Div status = new Div();
                                status.setId("returnBeanStatus");
                                status.setText("Bean returned");
                                add(status);
                            });
                });

        NativeButton listButton = createButton("List Serialization",
                "listButton", e -> testListSerialization());

        NativeButton returnListButton = createButton("Return List",
                "returnListButton", e -> {
                    UI.getCurrent().getPage().executeJs(
                            "return [{name: 'First', value: 1, active: true}, {name: 'Second', value: 2, active: false}]")
                            .then(List.class, list -> {
                                Div result = new Div();
                                result.setId("returnListResult");
                                result.setText("Returned list with "
                                        + list.size() + " items");
                                add(result);

                                Div status = new Div();
                                status.setId("returnListStatus");
                                status.setText("List returned");
                                add(status);
                            });
                });

        NativeButton mapButton = createButton("Map Serialization", "mapButton",
                e -> testMapSerialization());

        NativeButton returnMapButton = createButton("Return Map",
                "returnMapButton", e -> {
                    UI.getCurrent().getPage().executeJs(
                            "return {alpha: {name: 'AlphaBean', value: 111, active: true}, beta: {name: 'BetaBean', value: 222, active: false}}")
                            .then(Map.class, map -> {
                                Div result = new Div();
                                result.setId("returnMapResult");
                                result.setText("Returned map with " + map.size()
                                        + " entries");
                                add(result);

                                Div status = new Div();
                                status.setId("returnMapStatus");
                                status.setText("Map returned");
                                add(status);
                            });
                });

        NativeButton componentArrayButton = createButton("Component Array",
                "componentArrayButton", e -> testComponentArraySerialization());

        NativeButton beanWithComponentButton = createButton(
                "Bean With Component", "beanWithComponentButton",
                e -> testBeanWithComponentSerialization());

        // @ClientCallable integration tests
        NativeButton clientCallableBeanButton = createButton(
                "ClientCallable Bean", "clientCallableBeanButton", e -> {
                    // Test @ClientCallable with bean parameter
                    SimpleBean testBean = new SimpleBean("ClientCallableTest",
                            99, true);
                    getElement().executeJs(
                            "this.$server.handleClientCallableBean($0)",
                            testBean);
                });

        NativeButton clientCallableListButton = createButton(
                "ClientCallable List", "clientCallableListButton", e -> {
                    // Test @ClientCallable with list parameter
                    List<SimpleBean> testList = Arrays.asList(
                            new SimpleBean("Item1", 111, true),
                            new SimpleBean("Item2", 222, false));
                    getElement().executeJs(
                            "this.$server.handleClientCallableList($0)",
                            testList);
                });

        NativeButton clientCallableNestedButton = createButton(
                "ClientCallable Nested", "clientCallableNestedButton", e -> {
                    // Test @ClientCallable with nested bean parameter
                    NestedBean nested = new NestedBean("ClientCallableNested",
                            new SimpleBean("NestedInner", 333, false));
                    getElement().executeJs(
                            "this.$server.handleClientCallableNested($0)",
                            nested);
                });

        NativeButton returnBeanButton2 = createButton("Return Bean",
                "returnBeanButton2", e -> {
                    // Test @ClientCallable returning a bean
                    getElement().executeJs(
                            """
                                    this.$server.returnSimpleBean().then(bean => {
                                        const result = document.createElement('div');
                                        result.id = 'returnBeanResult';
                                        result.textContent = `Returned Bean: name=${bean.name}, value=${bean.value}, active=${bean.active}`;
                                        document.body.appendChild(result);
                                        const status = document.createElement('div');
                                        status.id = 'returnBeanStatus';
                                        status.textContent = 'Bean returned successfully';
                                        document.body.appendChild(status);
                                    });
                                    """);
                });

        NativeButton returnListButton2 = createButton("Return List",
                "returnListButton2", e -> {
                    // Test @ClientCallable returning a list
                    getElement().executeJs(
                            """
                                    this.$server.returnBeanList().then(beanList => {
                                        let text = 'Returned List: ';
                                        for (let i = 0; i < beanList.length; i++) {
                                            const bean = beanList[i];
                                            text += `[${i}]: name=${bean.name}, value=${bean.value}, active=${bean.active}`;
                                            if (i < beanList.length - 1) text += ' | ';
                                        }
                                        const result = document.createElement('div');
                                        result.id = 'returnListResult';
                                        result.textContent = text;
                                        document.body.appendChild(result);
                                        const status = document.createElement('div');
                                        status.id = 'returnListStatus';
                                        status.textContent = 'List returned successfully';
                                        document.body.appendChild(status);
                                    });
                                    """);
                });

        NativeButton returnNestedButton2 = createButton("Return Nested",
                "returnNestedButton2", e -> {
                    // Test @ClientCallable returning a nested bean
                    getElement().executeJs(
                            """
                                    this.$server.returnNestedBean().then(nested => {
                                        const result = document.createElement('div');
                                        result.id = 'returnNestedResult';
                                        result.textContent = `Returned Nested: title=${nested.title}, simple.name=${nested.simple.name}, simple.value=${nested.simple.value}, simple.active=${nested.simple.active}`;
                                        document.body.appendChild(result);
                                        const status = document.createElement('div');
                                        status.id = 'returnNestedStatus';
                                        status.textContent = 'Nested bean returned successfully';
                                        document.body.appendChild(status);
                                    });
                                    """);
                });

        NativeButton returnIntegerListButton = createButton(
                "Return Integer List", "returnIntegerListButton", e -> {
                    // Test @ClientCallable returning an integer list
                    getElement().executeJs(
                            """
                                    this.$server.returnIntegerList().then(intList => {
                                        const result = document.createElement('div');
                                        result.id = 'returnIntegerListResult';
                                        result.textContent = `Returned Integer List: ${intList.join(', ')}`;
                                        document.body.appendChild(result);
                                        const status = document.createElement('div');
                                        status.id = 'returnIntegerListStatus';
                                        status.textContent = 'Integer list returned successfully';
                                        document.body.appendChild(status);
                                    });
                                    """);
                });

        NativeButton variadicButton = createButton(
                "Variadic JavaScript definition", "variadicButton",
                e -> getElement().executeJs(JoinJs.class)
                        .join("a", 1, true, "b")
                        .then(String.class, this::addVariadicResult));

        NativeButton variadicNoArgumentsButton = createButton(
                "Variadic JavaScript definition without a tail",
                "variadicNoArgumentsButton",
                e -> getElement().executeJs(JoinJs.class).join("a")
                        .then(String.class, this::addVariadicResult));

        // A target carrying a function of its own and one on a property, so
        // that a call can be followed by what the browser ran
        Div callTarget = new Div();
        callTarget.setId("callTarget");
        callTarget.getElement().executeJs("""
                this.join = function () {
                    return [...arguments].join('-');
                };
                this.$connector = {
                    label: 'connector',
                    describe(suffix) {
                        return this.label + suffix;
                    }
                };
                """);

        NativeButton callFunctionButton = createButton(
                "Call a function with arguments", "callFunctionButton",
                e -> callTarget.getElement()
                        .callJsFunction("join", "a", 1, true)
                        .then(String.class, this::addCallResult));

        NativeButton callOnPropertyButton = createButton(
                "Call a function through a property", "callOnPropertyButton",
                e -> callTarget.getElement()
                        .callJsFunction("$connector.describe", "!")
                        .then(String.class, this::addCallResult));

        NativeButton callMissingButton = createButton(
                "Call a function that is not there", "callMissingButton",
                e -> callTarget.getElement().callJsFunction("missing").then(
                        value -> addCallResult("resolved: " + value),
                        error -> addCallResult("failed")));

        // User data with the keys the internal data types are encoded with,
        // which the browser should receive as plain data
        NativeButton reservedKeysButton = createButton(
                "JSON with reserved keys", "reservedKeysButton", e -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("@v-node", 1);
                    map.put("@@v-fn", "text");
                    getElement().executeJs(StringifyJs.class)
                            .stringify(
                                    JacksonUtils.readTree(RESERVED_KEYS_JSON),
                                    map)
                            .then(String.class, json -> {
                                Div result = new Div();
                                result.setId("reservedKeysResult");
                                result.setText(json);
                                add(result);
                            });
                });

        add(callTarget);

        add(alertButton, focusButton, swapText, logButton, createElementButton,
                elementAwaitButton, pageAwaitButton, beanButton,
                returnBeanButton, listButton, returnListButton, mapButton,
                returnMapButton, componentArrayButton, beanWithComponentButton,
                clientCallableBeanButton, clientCallableListButton,
                clientCallableNestedButton, returnBeanButton2,
                returnListButton2, returnNestedButton2, returnIntegerListButton,
                variadicButton, variadicNoArgumentsButton, callFunctionButton,
                callOnPropertyButton, callMissingButton, reservedKeysButton);
    }

    private void addCallResult(String value) {
        Div result = new Div();
        result.setId("callResult");
        result.setText("Function call: " + value);
        add(result);
    }

    private void addVariadicResult(String joined) {
        Div result = new Div();
        result.setId("variadicResult");
        result.setText("Variadic call: " + joined);
        add(result);
    }

    /**
     * Joins what it is called with, so that what the browser received of a call
     * is what the server reads back.
     */
    @JsDefinition
    public interface JoinJs extends JsInvokers {

        @JsExpression("return [$0, ...$1].join('-')")
        PendingJavaScriptResult join(String first, Object... rest);
    }

    /**
     * Turns what it is called with back into JSON, so that what the browser
     * received of a call is what the server reads back.
     */
    @JsDefinition
    public interface StringifyJs extends JsInvokers {

        @JsExpression("return JSON.stringify([$0, $1])")
        PendingJavaScriptResult stringify(JsonNode json,
                Map<String, Object> map);
    }

    private void testBeanSerialization() {
        SimpleBean simple = new SimpleBean("TestBean", 42, true);
        SimpleBean inner = new SimpleBean("Inner", 100, false);
        NestedBean nested = new NestedBean("Outer", inner);

        UI.getCurrent().getPage().executeJs(
                """
                        const simpleBean = $0;
                        const nestedBean = $1;

                        const simpleResult = `simple: name=${simpleBean.name}, value=${simpleBean.value}, active=${simpleBean.active}`;
                        const nestedResult = `nested: title=${nestedBean.title}, inner.name=${nestedBean.simple.name}, inner.value=${nestedBean.simple.value}`;

                        const resultDiv = document.createElement('div');
                        resultDiv.id = 'beanResult';
                        resultDiv.textContent = simpleResult + ' | ' + nestedResult;
                        document.body.appendChild(resultDiv);

                        const statusDiv = document.createElement('div');
                        statusDiv.id = 'beanStatus';
                        statusDiv.textContent = 'Bean serialization completed';
                        document.body.appendChild(statusDiv);
                        """,
                simple, nested);
    }

    private void testListSerialization() {
        List<SimpleBean> beanList = Arrays.asList(
                new SimpleBean("FirstItem", 10, true),
                new SimpleBean("SecondItem", 20, false),
                new SimpleBean("ThirdItem", 30, true));

        UI.getCurrent().getPage().executeJs(
                """
                        const beanArray = $0;
                        let result = 'List: ';
                        for (let i = 0; i < beanArray.length; i++) {
                            const bean = beanArray[i];
                            result += `[${i}]: name=${bean.name}, value=${bean.value}, active=${bean.active}`;
                            if (i < beanArray.length - 1) result += ' | ';
                        }

                        const resultDiv = document.createElement('div');
                        resultDiv.id = 'listResult';
                        resultDiv.textContent = result;
                        document.body.appendChild(resultDiv);

                        const statusDiv = document.createElement('div');
                        statusDiv.id = 'listStatus';
                        statusDiv.textContent = 'List serialization completed';
                        document.body.appendChild(statusDiv);
                        """,
                beanList);
    }

    private void testMapSerialization() {
        Map<String, SimpleBean> beanMap = new HashMap<>();
        beanMap.put("first", new SimpleBean("FirstKey", 100, true));
        beanMap.put("second", new SimpleBean("SecondKey", 200, false));
        beanMap.put("third", new SimpleBean("ThirdKey", 300, true));

        UI.getCurrent().getPage().executeJs(
                """
                        const beanMap = $0;
                        let result = 'Map: ';
                        const keys = Object.keys(beanMap);
                        for (let i = 0; i < keys.length; i++) {
                            const key = keys[i];
                            const bean = beanMap[key];
                            result += `${key}: name=${bean.name}, value=${bean.value}, active=${bean.active}`;
                            if (i < keys.length - 1) result += ' | ';
                        }

                        const resultDiv = document.createElement('div');
                        resultDiv.id = 'mapResult';
                        resultDiv.textContent = result;
                        document.body.appendChild(resultDiv);

                        const statusDiv = document.createElement('div');
                        statusDiv.id = 'mapStatus';
                        statusDiv.textContent = 'Map serialization completed';
                        document.body.appendChild(statusDiv);
                        """,
                beanMap);
    }

    private void testComponentArraySerialization() {
        TestComponent component1 = new TestComponent("Component 1");
        TestComponent component2 = new TestComponent("Component 2");

        // Add components to the page so they are attached
        add(component1, component2);

        TestComponent[] componentArray = new TestComponent[] { component1,
                component2 };

        Object[] parameter = new Object[] { componentArray };
        UI.getCurrent().getPage().executeJs(
                """
                        const componentArray = $0;
                        let result = 'Component Array: ';
                        for (let i = 0; i < componentArray.length; i++) {
                            const comp = componentArray[i];
                            if (comp && typeof comp === 'object') {
                                result += `[${i}]: component object`;
                            } else {
                                result += `[${i}]: ${comp}`;
                            }
                            if (i < componentArray.length - 1) result += ' | ';
                        }

                        const resultDiv = document.createElement('div');
                        resultDiv.id = 'componentArrayResult';
                        resultDiv.textContent = result;
                        document.body.appendChild(resultDiv);

                        const statusDiv = document.createElement('div');
                        statusDiv.id = 'componentArrayStatus';
                        statusDiv.textContent = 'Component array serialization completed';
                        document.body.appendChild(statusDiv);
                        """,
                parameter);
    }

    private void testBeanWithComponentSerialization() {
        TestComponent component = new TestComponent("Bean Component");

        // Add component to the page so it is attached
        add(component);

        BeanWithComponent bean = new BeanWithComponent("TestBeanComponent",
                component, 123);

        UI.getCurrent().getPage().executeJs(
                """
                        const bean = $0;
                        let result = `Bean: name=${bean.name}, value=${bean.value}`;
                        if (bean.component && typeof bean.component === 'object') {
                            result += ', component=object';
                        } else {
                            result += `, component=${bean.component}`;
                        }

                        const resultDiv = document.createElement('div');
                        resultDiv.id = 'beanWithComponentResult';
                        resultDiv.textContent = result;
                        document.body.appendChild(resultDiv);

                        const statusDiv = document.createElement('div');
                        statusDiv.id = 'beanWithComponentStatus';
                        statusDiv.textContent = 'Bean with component serialization completed';
                        document.body.appendChild(statusDiv);
                        """,
                bean);
    }

    public static class TestComponent extends Div {
        public TestComponent(String text) {
            setText(text);
        }
    }

    public static class BeanWithComponent {
        public String name;
        public TestComponent component;
        public int value;

        public BeanWithComponent() {
        }

        public BeanWithComponent(String name, TestComponent component,
                int value) {
            this.name = name;
            this.component = component;
            this.value = value;
        }
    }

    @ClientCallable
    public void handleClientCallableBean(SimpleBean bean) {
        Div result = new Div();
        result.setId("clientCallableBeanResult");
        result.setText("ClientCallable Bean: name=" + bean.name + ", value="
                + bean.value + ", active=" + bean.active);
        add(result);

        Div status = new Div();
        status.setId("clientCallableBeanStatus");
        status.setText("ClientCallable bean handled");
        add(status);
    }

    @ClientCallable
    public void handleClientCallableList(List<SimpleBean> beanList) {
        Div result = new Div();
        result.setId("clientCallableListResult");
        StringBuilder text = new StringBuilder("ClientCallable List: ");
        for (int i = 0; i < beanList.size(); i++) {
            SimpleBean bean = beanList.get(i);
            text.append("[").append(i).append("]: name=").append(bean.name)
                    .append(", value=").append(bean.value).append(", active=")
                    .append(bean.active);
            if (i < beanList.size() - 1)
                text.append(" | ");
        }
        result.setText(text.toString());
        add(result);

        Div status = new Div();
        status.setId("clientCallableListStatus");
        status.setText("ClientCallable list handled");
        add(status);
    }

    @ClientCallable
    public void handleClientCallableNested(NestedBean nested) {
        Div result = new Div();
        result.setId("clientCallableNestedResult");
        result.setText("ClientCallable Nested: title=" + nested.title
                + ", simple.name=" + nested.simple.name + ", simple.value="
                + nested.simple.value + ", simple.active="
                + nested.simple.active);
        add(result);

        Div status = new Div();
        status.setId("clientCallableNestedStatus");
        status.setText("ClientCallable nested bean handled");
        add(status);
    }

    @ClientCallable
    public SimpleBean returnSimpleBean() {
        return new SimpleBean("ReturnedBean", 777, true);
    }

    @ClientCallable
    public List<SimpleBean> returnBeanList() {
        return Arrays.asList(new SimpleBean("ListItem1", 111, true),
                new SimpleBean("ListItem2", 222, false),
                new SimpleBean("ListItem3", 333, true));
    }

    @ClientCallable
    public NestedBean returnNestedBean() {
        return new NestedBean("ReturnedNested",
                new SimpleBean("ReturnedInner", 999, false));
    }

    @ClientCallable
    public List<Integer> returnIntegerList() {
        return Arrays.asList(100, 200, 300);
    }

    public static class SimpleBean {
        public String name;
        public int value;
        public boolean active;

        public SimpleBean() {
        }

        public SimpleBean(String name, int value, boolean active) {
            this.name = name;
            this.value = value;
            this.active = active;
        }
    }

    public static class NestedBean {
        public String title;
        public SimpleBean simple;

        public NestedBean() {
        }

        public NestedBean(String title, SimpleBean simple) {
            this.title = title;
            this.simple = simple;
        }
    }

    private NativeButton createJsButton(String text, String id, String script,
            Serializable... arguments) {
        return createButton(text, id,
                e -> UI.getCurrent().getPage().executeJs(script, arguments));
    }
}
