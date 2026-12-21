/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow;

import org.junit.Assert;
import org.junit.Test;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.component.html.testbench.SpanElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;
import com.vaadin.testbench.TestBenchElement;

public class ReactAdapterIT extends ChromeBrowserTest {

    @Test
    public void validateInitialState() {
        open();

        waitForDevServer();

        Assert.assertEquals("initialValue",
                getReactElement().getPropertyString("value"));

        $(NativeButtonElement.class).id("getValueButton").click();
        Assert.assertEquals("initialValue",
                $(SpanElement.class).id("getOutput").getText());
    }

    @Test
    public void validateSetState() {
        open();

        waitForDevServer();

        $(NativeButtonElement.class).id("setValueButton").click();

        Assert.assertEquals("set value",
                getReactElement().getPropertyString("value"));
    }

    @Test
    public void validateGetState() {
        open();

        waitForDevServer();

        getReactElement().clear();
        getReactElement().focus();
        getReactElement().sendKeys("get value");

        $(NativeButtonElement.class).id("getValueButton").click();

        Assert.assertEquals("get value",
                $(SpanElement.class).id("getOutput").getText());
    }

    @Test
    public void validateListener() {
        open();

        waitForDevServer();

        getReactElement().clear();
        getReactElement().focus();
        getReactElement().sendKeys("listener value");

        Assert.assertEquals("listener value",
                $(SpanElement.class).id("listenerOutput").getText());
    }

    @Test
    public void validateSetNullState() {
        open();

        waitForDevServer();

        $(NativeButtonElement.class).id("setNullValueButton").click();

        // getPropertyString returns null for null/undefined values
        String value = getAdapterElement().getPropertyString("value");
        Assert.assertNull("Expected null value, not string 'null'", value);
    }

    private TestBenchElement getAdapterElement() {
        return $("react-input").first();
    }

    private TestBenchElement getReactElement() {
        return getAdapterElement().$("input").first();
    }

}
