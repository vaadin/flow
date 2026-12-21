/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.signal;

import org.junit.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

/**
 * Integration tests for binding element visibility to signals.
 */
public class BindVisibleIT extends ChromeBrowserTest {

    @Test
    public void toggleSignal_updatesVisibility() {
        open();

        waitForElementVisible(By.id("target-visible-initially"));
        waitForElementNotPresent(By.id("target-hidden-initially"));

        NativeButtonElement toggle1 = $(NativeButtonElement.class)
                .id("toggle-button-1");
        NativeButtonElement toggle2 = $(NativeButtonElement.class)
                .id("toggle-button-2");

        toggle1.click();
        // present in DOM but invisible
        waitForElementPresent(By.id("target-visible-initially"));
        waitUntil(ExpectedConditions.invisibilityOfElementLocated(
                By.id("target-visible-initially")));

        toggle2.click();
        waitForElementVisible(By.id("target-hidden-initially"));
    }
}
