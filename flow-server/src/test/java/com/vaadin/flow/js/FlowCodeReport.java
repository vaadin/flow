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
package com.vaadin.flow.js;

import com.vaadin.flow.internal.ContentSecurityPolicyViolationReporter;

/**
 * Reports string JavaScript from a Flow package that
 * {@link com.vaadin.flow.internal.StackTraceUtil#isApplicationClass(String)}
 * accepts, as a Flow component such as a renderer does while the response is
 * written.
 */
public final class FlowCodeReport {

    private FlowCodeReport() {
        // Only static helpers
    }

    public static void reportStringJavaScript(String detail) {
        ContentSecurityPolicyViolationReporter.reportStringJavaScript(detail);
    }
}
