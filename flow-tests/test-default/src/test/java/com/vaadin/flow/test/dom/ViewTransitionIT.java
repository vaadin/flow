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
package com.vaadin.flow.test.dom;

import org.junit.jupiter.api.Assertions;
import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;

import com.vaadin.flow.test.AbstractDefaultIT;
import com.vaadin.flow.test.TestFor;
import com.vaadin.testbench.BrowserTest;

@TestFor(ViewTransitionView.class)
public class ViewTransitionIT extends AbstractDefaultIT {

    @BrowserTest
    public void enableViewTransition_changesAppliedInsideTransition() {
        open();
        recordViewTransitions();

        findElement(By.id("transition")).click();
        waitForLabelText("with transition");
        checkLogsForErrors();

        Assertions.assertEquals("initial -> with transition", getTransitions(),
                "The update should run in one view transition, which sees the old text before and the new text after it");
    }

    @BrowserTest
    public void enableViewTransition_visibilityChangeAppliedInsideTransition() {
        open();
        recordViewTransitions();

        findElement(By.id("hide")).click();
        try {
            waitUntil(driver -> !findElement(By.id("label")).isDisplayed());
        } catch (TimeoutException e) {
            Assertions
                    .fail("The label should be hidden, but it is still shown");
        }
        checkLogsForErrors();

        Assertions.assertEquals("initial -> hidden", getTransitions(),
                "The label should still be visible when the transition takes its snapshot");
    }

    @BrowserTest
    public void noViewTransitionRequested_changesAppliedDirectly() {
        open();
        recordViewTransitions();

        findElement(By.id("no-transition")).click();
        waitForLabelText("without transition");
        checkLogsForErrors();

        Assertions.assertEquals("", getTransitions(),
                "No view transition should be started");
    }

    private void recordViewTransitions() {
        waitForElementPresent(By.id("label"));
        executeScript(
                """
                        window.transitions = [];
                        const original = document.startViewTransition.bind(document);
                        document.startViewTransition = (update) => original(() => {
                          const label = document.getElementById('label');
                          const state = () => label.hidden ? 'hidden' : label.textContent;
                          const before = state();
                          update();
                          window.transitions.push(before + ' -> ' + state());
                        });
                        """);
    }

    private void waitForLabelText(String text) {
        try {
            waitUntil(driver -> text
                    .equals(findElement(By.id("label")).getText()));
        } catch (TimeoutException e) {
            Assertions.fail("The label text does not match. Expected: " + text
                    + ", Actual: " + findElement(By.id("label")).getText());
        }
    }

    private String getTransitions() {
        return (String) executeScript("return window.transitions.join(', ');");
    }
}
