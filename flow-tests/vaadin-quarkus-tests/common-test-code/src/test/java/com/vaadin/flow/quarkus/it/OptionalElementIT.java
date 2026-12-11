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
package com.vaadin.flow.quarkus.it;

import java.util.function.Predicate;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.TimeoutException;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.component.html.testbench.SpanElement;
import com.vaadin.flow.quarkus.it.javascript.OptionalElementView;
import com.vaadin.flow.test.AbstractChromeIT;

@QuarkusIntegrationTest
class OptionalElementIT extends AbstractChromeIT {

    @Override
    protected String getTestPath() {
        return "/optional-element";
    }

    @Test
    void optionalParameter_callSentWhileElementHidden() {
        open();

        $(NativeButtonElement.class)
                .id(OptionalElementView.OPTIONAL_PARAMETER_ID).click();

        waitForResult("parameter: element"::equals, "'parameter: element'");
    }

    @Test
    void optionalMethod_callSentWhileElementHidden() {
        open();

        $(NativeButtonElement.class).id(OptionalElementView.OPTIONAL_METHOD_ID)
                .click();

        waitForResult("method: element"::equals, "'method: element'");
    }

    @Test
    void optionalMethod_refusedOnElement() {
        open();

        $(NativeButtonElement.class).id(OptionalElementView.ELEMENT_CALL_ID)
                .click();

        waitForResult(
                text -> text.contains(
                        "reportMethod annotated with @OptionalElement"),
                "a text with 'reportMethod annotated with @OptionalElement'");
    }

    /**
     * Waits until the result text matches. On a timeout, fails with the text
     * shown, which is the error message when a call was refused.
     */
    private void waitForResult(Predicate<String> check, String expected) {
        SpanElement result = $(SpanElement.class)
                .id(OptionalElementView.RESULT_ID);
        try {
            waitUntil(driver -> check.test(result.getText()));
        } catch (TimeoutException e) {
            Assertions.fail("Expected " + expected + " but the result was '"
                    + result.getText() + "'");
        }
    }
}
