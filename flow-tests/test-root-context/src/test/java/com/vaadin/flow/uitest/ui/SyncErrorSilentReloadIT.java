/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.By;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

/**
 * Integration test for sync error handling with silent reload (no
 * notification).
 */
public class SyncErrorSilentReloadIT extends ChromeBrowserTest {

    @Override
    protected String getTestPath() {
        return "/sync-error-silent/com.vaadin.flow.uitest.ui.SyncErrorView";
    }

    @Test
    public void syncError_notificationDisabled_silentReload() {
        open();

        // Enable desync simulation
        $(NativeButtonElement.class).id("enable-desync").click();
        waitForElementPresent(
                By.xpath("//*[contains(text(),'Desync simulation enabled')]"));

        // Trigger sync error
        $(NativeButtonElement.class).id("trigger-action").click();

        // Page should reload silently without showing notification
        // Wait for the page to reload - the desync simulation enabled messages
        // should not be visible
        waitForElementNotPresent(
                By.xpath("//*[contains(text(),'Desync simulation enabled')]"));

        // Verify NO error notification was shown (it would still be visible if
        // shown)
        Assert.assertFalse(
                "Error notification should not appear for silent reload",
                isElementPresent(By.className("v-system-error")));
    }
}
