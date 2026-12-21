/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import org.junit.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import com.vaadin.flow.testutil.ChromeBrowserTest;

public class TriggerSetSignalIT extends ChromeBrowserTest {

    @Test
    public void typingIntoInput_pushesValueIntoSignal_andEffectUpdatesStatus() {
        open();

        WebElement field = findElement(By.id("source"));
        WebElement status = findElement(By.id("status"));

        field.sendKeys("hi");

        // Each "input" event fires the trigger, which decodes the field's
        // value property and assigns it to the ValueSignal. A Signal.effect
        // on the server mirrors the signal into the status div.
        waitUntil(d -> "hi".equals(status.getText()));

        field.sendKeys(" there");
        waitUntil(d -> "hi there".equals(status.getText()));
    }
}
