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

public class JsFunctionIT extends ChromeBrowserTest {

    @Test
    public void capturedValuesArePreBound() {
        open();
        findElement(By.id("captureButton")).click();
        WebElement result = waitUntil(d -> findElement(By.id("captureResult")));
        Assert.assertEquals("Hello World", result.getText());
    }

    @Test
    public void runtimeArgumentsAreForwarded() {
        open();
        findElement(By.id("argsButton")).click();
        WebElement result = waitUntil(d -> findElement(By.id("argsResult")));
        Assert.assertEquals("alpha:beta", result.getText());
    }

    @Test
    public void elementCaptureResolvesToDomNode() {
        open();
        findElement(By.id("elementCaptureButton")).click();
        WebElement result = waitUntil(
                d -> findElement(By.id("elementCaptureResult")));
        Assert.assertEquals("mutated via capture", result.getText());
    }

    @Test
    public void callerControlsThisBinding() {
        open();
        findElement(By.id("thisRespectButton")).click();
        WebElement result = waitUntil(
                d -> findElement(By.id("thisRespectResult")));
        Assert.assertEquals("this is the host element", result.getText());
    }
}
