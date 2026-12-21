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

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;

/**
 * Integration test for sync error handling with custom messages.
 */
public class SyncErrorCustomMessagesIT extends ChromeBrowserTest {

    @Override
    protected String getTestPath() {
        return "/sync-error-custom/com.vaadin.flow.uitest.ui.SyncErrorView";
    }

    @Test
    public void syncError_customMessages_showsCustomCaption() {
        open();

        // Enable desync simulation
        $(NativeButtonElement.class).id("enable-desync").click();
        waitForElementPresent(
                By.xpath("//*[contains(text(),'Desync simulation enabled')]"));

        // Trigger sync error
        $(NativeButtonElement.class).id("trigger-action").click();

        // Verify custom sync error notification appears
        waitUntil(driver -> isElementPresent(By.className("v-system-error")));

        WebElement errorNotification = findElement(
                By.className("v-system-error"));
        assertThat(errorNotification.getText(),
                containsString("Custom Sync Caption"));
        assertThat(errorNotification.getText(),
                containsString("Custom sync error message for testing"));
    }
}
