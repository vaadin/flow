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
package com.vaadin.flow.uitest.ui;

import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.Keys;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.interactions.Actions;

import com.vaadin.flow.component.html.testbench.InputTextElement;
import com.vaadin.flow.component.html.testbench.ParagraphElement;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.testutil.ChromeBrowserTest;

public class ShortcutsWithValueChangeModeIT extends ChromeBrowserTest {

    private static final Set<Keys> modifiers = Stream
            .of(Keys.SHIFT, Keys.ALT, Keys.CONTROL, Keys.META)
            .collect(Collectors.toSet());

    private String text = "Some text";

    @Test
    public void lazyValueChange_shortcutExecution_valueSentToServer() {
        assertValueCommittedOnShortcutExecution(ValueChangeMode.LAZY);
    }

    @Test
    public void timeoutValueChange_shortcutExecution_valueSentToServer() {
        assertValueCommittedOnShortcutExecution(ValueChangeMode.TIMEOUT);
    }

    @Test
    public void eagerValueChange_shortcutExecution_valueSentToServer() {
        assertValueCommittedOnShortcutExecution(ValueChangeMode.EAGER);
    }

    @Test
    public void onChangeValueChange_shortcutExecution_valueSentToServer() {
        assertValueCommittedOnShortcutExecution(ValueChangeMode.ON_CHANGE);
    }

    @Test
    public void onChangeValueChange_shortcutExecution_resetFocusOnActiveElement_valueSentToServer() {
        open(ValueChangeMode.ON_CHANGE.name());

        // An input that does not send its value on vaadin-sync
        InputTextElement input = $(InputTextElement.class).id("change-input");
        input.focus();
        input.sendKeys(text);

        doTriggerShortcut(Keys.CONTROL, Keys.ENTER);
    }

    @Test
    public void onBlurValueChange_shortcutExecution_valueSentToServer() {
        assertValueCommittedOnShortcutExecution(ValueChangeMode.ON_BLUR);
    }

    @Test
    public void onChangeValueChange_printableKeyShortcut_typedTextKeptAndSentToServer() {
        open(ValueChangeMode.ON_CHANGE.name());

        InputTextElement input = $(InputTextElement.class).id("input");
        input.focus();
        // q also clicks the button, and is typed into the input as well
        input.sendKeys("aqbqc");

        // the second q is pressed when the input holds "aqb"
        assertServerValue("aqb");
        // the response to the shortcut has not overwritten what was typed
        Assert.assertEquals("aqbqc", input.getValue());
    }

    @Test
    public void onChangeValueChange_valueRevertedAfterShortcut_revertedValueSentOnBlur() {
        assertValueCommittedOnShortcutExecution(ValueChangeMode.ON_CHANGE);

        InputTextElement input = $(InputTextElement.class).id("input");
        // Back to the value the input had when it got the focus, so the
        // browser fires no change event on blur
        input.sendKeys(Keys.BACK_SPACE.toString().repeat(text.length()));
        input.sendKeys(Keys.TAB);
        Assert.assertFalse("The input should have lost the focus",
                (Boolean) executeScript(
                        "return document.activeElement === arguments[0]",
                        input));

        sendKeys(driver, Keys.CONTROL, Keys.ALT, "s");
        assertServerValue("");
    }

    private void assertValueCommittedOnShortcutExecution(ValueChangeMode mode) {
        open(mode.name());

        InputTextElement input = $(InputTextElement.class).id("input");
        input.focus();
        input.sendKeys(text);

        triggerShortcut();
    }

    private void triggerShortcut() {
        doTriggerShortcut(Keys.CONTROL, Keys.ALT, "s");
    }

    private void doTriggerShortcut(CharSequence... keys) {
        sendKeys(driver, keys);

        assertServerValue(text);
    }

    private void assertServerValue(String expected) {
        Supplier<String> paragraphText = () -> $(ParagraphElement.class)
                .id("value").getText();
        try {
            waitUntil(driver -> expected.equals(paragraphText.get()));
        } catch (TimeoutException e) {
            Assert.assertEquals(
                    "Expecting input value to be in sync with server value",
                    expected, paragraphText.get());
        }
    }

    public static void sendKeys(WebDriver driver, CharSequence... keys) {
        Actions actions = new Actions(driver);
        for (CharSequence keySeq : keys) {
            if (modifiers.contains(keySeq)) {
                actions.keyDown(keySeq);
            } else {
                actions.sendKeys(keySeq);
            }
        }
        actions.build().perform();
        // Implementation that worked for driver < 75.beta:
        // new Actions(driver).sendKeys(keys).build().perform();
        // if keys are not reset, alt will remain down and start flip-flopping
        resetKeys(driver);
    }

    public static void resetKeys(WebDriver driver) {
        Actions actions = new Actions(driver);
        modifiers.forEach(actions::keyUp);
        actions.build().perform();
        // Implementation that worked for driver < 75.beta:
        // new Actions(driver).sendKeys(Keys.NULL).build().perform();
    }

}
