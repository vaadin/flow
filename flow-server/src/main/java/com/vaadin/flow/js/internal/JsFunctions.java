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

import java.util.Objects;

import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsSnippets;

/**
 * Functions that resolve the object a call runs on, for
 * {@link Element#executeJs(Class, JsFunction)} and
 * {@link Page#executeJs(Class, JsFunction)}. They are declared in the bundle,
 * so they work under a content security policy without
 * <code>unsafe-eval</code>.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
public final class JsFunctions {

    private static final ContextJs CONTEXT_JS = JsSnippets.of(ContextJs.class);

    private JsFunctions() {
        // Only static members
    }

    /**
     * Gets a function that resolves the value of the given property of the
     * element a call is made on, such as a connector stored on the element.
     *
     * @param name
     *            the name of the property, not <code>null</code>
     * @return the function, not <code>null</code>
     */
    public static JsFunction elementProperty(String name) {
        return CONTEXT_JS.elementProperty(Objects.requireNonNull(name, "name"));
    }

    /**
     * Gets a function that resolves the <code>window</code> of the browser.
     *
     * @return the function, not <code>null</code>
     */
    public static JsFunction window() {
        return CONTEXT_JS.window();
    }

    /**
     * The functions of {@link JsFunctions}, as snippets for
     * {@link JsSnippets#of(Class)}.
     */
    @JsDefinition
    interface ContextJs extends JsSnippets {

        @JsExpression("return element[$0];")
        @JsFunctionParameterNames("element")
        JsFunction elementProperty(String name);

        @JsExpression("return window;")
        JsFunction window();
    }
}
