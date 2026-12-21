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
import org.openqa.selenium.WebElement;

import com.vaadin.flow.testutil.ChromeBrowserTest;

public class TriggerAfterIT extends ChromeBrowserTest {

    @Test
    public void task_runsOnServerAfterDelay() {
        open();

        WebElement status = findElement(By.id("status"));
        Assert.assertEquals("waiting", status.getText());

        findElement(By.id("triggerAfter")).click();

        // The task fires through a client-timer-triggered round trip, without
        // push being enabled.
        waitUntil(driver -> "fired".equals(status.getText()));
    }
}
