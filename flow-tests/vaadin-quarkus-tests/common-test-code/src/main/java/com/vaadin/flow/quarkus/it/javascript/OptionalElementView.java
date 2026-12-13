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
package com.vaadin.flow.quarkus.it.javascript;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.OptionalElement;
import com.vaadin.flow.router.Route;

/**
 * Makes calls whose owner depends on {@code @OptionalElement}. Flow reads the
 * annotation from the methods and parameters of the definition through
 * reflection, which a native image supports only for the methods registered at
 * build time. If the annotation were not read, the two calls through the page
 * would be refused for having two owners, and the definition would be accepted
 * on an element.
 */
@Route("optional-element")
public class OptionalElementView extends Div {

    public static final String OPTIONAL_PARAMETER_ID = "optional-parameter";
    public static final String OPTIONAL_METHOD_ID = "optional-method";
    public static final String ELEMENT_CALL_ID = "element-call";
    public static final String RESULT_ID = "result";

    @JsDefinition
    public interface ReportJs extends JsInvokers {

        /**
         * Owned by the result, which is visible, so sent.
         */
        @JsExpression("$1.textContent = 'parameter: ' + ($0 ? 'element' : 'null')")
        void reportParameter(@OptionalElement Element hidden, Element result);

        /**
         * Owned by no element, so sent.
         */
        @OptionalElement
        @JsExpression("$1.textContent = 'method: ' + ($0 ? 'element' : 'null')")
        void reportMethod(Element hidden, Element result);
    }

    public OptionalElementView() {
        Span result = new Span();
        result.setId(RESULT_ID);
        // Visible when the view is first sent, so that the browser has the
        // element when it is passed to a call later
        Div hidden = new Div("hidden");

        NativeButton optionalParameter = new NativeButton(
                "Call with an optional parameter", event -> {
                    hidden.setVisible(false);
                    run(result,
                            () -> getUI().get().getPage()
                                    .executeJs(ReportJs.class)
                                    .reportParameter(hidden.getElement(),
                                            result.getElement()));
                });
        optionalParameter.setId(OPTIONAL_PARAMETER_ID);

        NativeButton optionalMethod = new NativeButton(
                "Call an optional method", event -> {
                    hidden.setVisible(false);
                    run(result,
                            () -> getUI().get().getPage()
                                    .executeJs(ReportJs.class)
                                    .reportMethod(hidden.getElement(),
                                            result.getElement()));
                });
        optionalMethod.setId(OPTIONAL_METHOD_ID);

        NativeButton elementCall = new NativeButton(
                "Use the definition on an element", event -> run(result, () -> {
                    result.getElement().executeJs(ReportJs.class);
                    result.setText("accepted");
                }));
        elementCall.setId(ELEMENT_CALL_ID);

        add(optionalParameter, optionalMethod, elementCall, result, hidden);
    }

    private static void run(Span result, Runnable call) {
        try {
            call.run();
        } catch (IllegalArgumentException e) {
            result.setText(e.getMessage());
        }
    }
}
