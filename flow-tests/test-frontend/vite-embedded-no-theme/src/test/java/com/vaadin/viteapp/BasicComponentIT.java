/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.viteapp;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import com.vaadin.flow.testutil.ChromeDeviceTest;
import com.vaadin.testbench.TestBenchElement;

public class BasicComponentIT extends ChromeDeviceTest {

    @Before
    public void init() {
        getDriver().get(getRootURL());
        waitForDevServer();
        getDriver().get(getRootURL() + "/basic-component.html");
    }

    @Test
    public void componentIsLoaded() {
        checkLogsForErrors();

        TestBenchElement component = $("basic-component").first();
        TestBenchElement h1 = component.$("h1").first();
        Assert.assertEquals("Basic Component", h1.getText());
    }

    @Test
    public void cssIsAppliedToComponent_butNotTotemplate() {
        checkLogsForErrors();

        TestBenchElement component = $("basic-component").first();
        TestBenchElement h1 = component.$("h1").first();
        Assert.assertEquals("rgba(211, 211, 211, 1)", h1.getCssValue("color"));

        Assert.assertEquals(
                "Exported webcomponent h1 font-family should come from cssimport.css",
                "Ostrich", h1.getCssValue("font-family"));

        TestBenchElement htmlH1 = $("h1").first();
        Assert.assertEquals("H1 outside component should not have color.",
                "rgba(0, 0, 0, 1)", htmlH1.getCssValue("color"));

        Assert.assertFalse(
                "body h1 font-family should not come from cssimport.css",
                "Ostrich".equals(htmlH1.getCssValue("font-family")));
    }
}
