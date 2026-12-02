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
package com.vaadin.tests.csp;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.ContentSecurityPolicyViolationReporter;
import com.vaadin.flow.js.FlowCodeReport;

/**
 * Calls APIs that send JavaScript as a string from outside the Flow packages,
 * as application code does, so that a Content Security Policy report suggests a
 * method name after it.
 */
public final class ApplicationView {

    private ApplicationView() {
        // Only static helpers
    }

    public static void executeJs(Element element, String expression,
            Object... parameters) {
        element.executeJs(expression, parameters);
    }

    public static JsFunction createFunction(String body, Object... captures) {
        return JsFunction.of(body, captures);
    }

    public static void reportStringJavaScript(String detail) {
        ContentSecurityPolicyViolationReporter.reportStringJavaScript(detail);
    }

    public static void reportThroughFlowClass(String detail) {
        FlowCodeReport.reportStringJavaScript(detail);
    }

    public static void reportStringJavaScript(String detail, String fix) {
        ContentSecurityPolicyViolationReporter.reportStringJavaScript(detail,
                fix);
    }

    @SuppressWarnings("removal")
    public static void listenOnFirstChild(Component listenOnComponent) {
        Shortcuts.setShortcutListenOnElement("this.firstElementChild",
                listenOnComponent);
    }
}
