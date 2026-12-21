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

import com.vaadin.flow.testutil.ChromeBrowserTest;
import com.vaadin.testbench.TestBenchElement;

public class ExtendedClientDetailsIT extends ChromeBrowserTest {

    @Test
    public void testExtendedClientDetails_availableImmediately() {
        open();

        // Values should be available immediately without clicking any button
        verifyDimensionGreaterThan50("sh", "window.screen.height");
        verifyDimensionGreaterThan50("sw", "window.screen.width");
        verifyDimensionGreaterThan50("wh", "window.innerHeight");
        verifyDimensionGreaterThan50("ww", "window.innerWidth");
        verifyDimensionGreaterThan50("bh", "document.body.clientHeight");
        verifyDimensionGreaterThan50("bw", "document.body.clientWidth");
        try {
            Double.parseDouble($(TestBenchElement.class).id("pr").getText());
        } catch (NumberFormatException nfe) {
            Assert.fail("Could not parse reported device pixel ratio");
        }
        Assert.assertTrue("false".equalsIgnoreCase(
                $(TestBenchElement.class).id("td").getText()));
    }

    @Test
    public void testExtendedClientDetails_reportsSomething() {
        open();

        $(TestBenchElement.class).id("fetch-values").click();

        verifyDimensionGreaterThan50("sh", "window.screen.height");
        verifyDimensionGreaterThan50("sw", "window.screen.width");
        verifyDimensionGreaterThan50("wh", "window.innerHeight");
        verifyDimensionGreaterThan50("ww", "window.innerWidth");
        verifyDimensionGreaterThan50("bh", "document.body.clientHeight");
        verifyDimensionGreaterThan50("bw", "document.body.clientWidth");
        try {
            Double.parseDouble($(TestBenchElement.class).id("pr").getText());
        } catch (NumberFormatException nfe) {
            Assert.fail("Could not parse reported device pixel ratio");
        }
        Assert.assertTrue("false".equalsIgnoreCase(
                $(TestBenchElement.class).id("td").getText()));

    }

    @Test
    public void testExtendedClientDetails_predefinedDevicePixelRatioTouchSupport_reportedCorrectly() {
        open();

        $(TestBenchElement.class).id("set-values").click();
        $(TestBenchElement.class).id("fetch-values").click();

        try {
            double pixelRatio = Double
                    .parseDouble($(TestBenchElement.class).id("pr").getText());
            Assert.assertEquals("Invalid Pixel ratio reported", 2.0D,
                    pixelRatio, 0.1D);
        } catch (NumberFormatException nfe) {
            Assert.fail("Could not parse reported device pixel ratio");
        }
        Assert.assertTrue("true".equalsIgnoreCase(
                $(TestBenchElement.class).id("td").getText()));

    }

    private void verifyDimensionGreaterThan50(String elementId,
            String jsExecution) {
        String elementText = $(TestBenchElement.class).id(elementId).getText();
        Object executionResult = getCommandExecutor()
                .executeScript(("return " + jsExecution + ";"));

        try {
            int reportedValue = Integer.parseInt(elementText);
            int jsValue = ((Number) executionResult).intValue();

            Assert.assertTrue(
                    "reported value for " + elementId
                            + " should be > 50, but was: " + reportedValue,
                    reportedValue > 50);
            Assert.assertTrue(
                    "js execution value for " + elementId
                            + " should be > 50, but was: " + jsValue,
                    jsValue > 50);
        } catch (NumberFormatException nfe) {
            Assert.fail("Could not parse dimension value for " + elementId);
        }
    }
}
