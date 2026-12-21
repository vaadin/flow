/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.signal;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.By;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

/**
 * Integration test for SharedValueSignal behavior with repeatable reads.
 */
public class SharedValueSignalIT extends ChromeBrowserTest {

    // verifies that a shared value signal with repeatable reads behaves as
    // expected when the value is updated between reads
    @Test
    public void repeatableReads_updateSignalBetweenReads_valueStaysSame() {
        open();

        NativeButtonElement button = $(NativeButtonElement.class)
                .id("repeatable-read-button");
        NativeButtonElement printSignalButton = $(NativeButtonElement.class)
                .id("print-signal-button");

        button.click();
        printSignalButton.click();

        Assert.assertEquals("initial", getFirstReadValue());
        Assert.assertEquals("initial", getSecondReadValue());
        Assert.assertEquals("updated #1", getSecondPeekConfirmedValue());
        Assert.assertEquals("updated #1", getSignalValue());

        button.click();
        printSignalButton.click();

        Assert.assertEquals("updated #1", getFirstReadValue());
        Assert.assertEquals("updated #1", getSecondReadValue());
        Assert.assertEquals("updated #2", getSecondPeekConfirmedValue());
        Assert.assertEquals("updated #2", getSignalValue());

        button.click();
        printSignalButton.click();

        Assert.assertEquals("updated #2", getFirstReadValue());
        Assert.assertEquals("updated #2", getSecondReadValue());
        Assert.assertEquals("updated #3", getSecondPeekConfirmedValue());
        Assert.assertEquals("updated #3", getSignalValue());
    }

    private String getFirstReadValue() {
        return findElement(By.id("first-read-value")).getText();
    }

    private String getSecondReadValue() {
        return findElement(By.id("second-read-value")).getText();
    }

    private String getSecondPeekConfirmedValue() {
        return findElement(By.id("second-peek-confirmed-value")).getText();
    }

    private String getSignalValue() {
        return findElement(By.id("signal-value")).getText()
                .replace("Current signal value: ", "");
    }
}
