/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.test.whitelist;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import com.vaadin.flow.component.html.testbench.InputTextElement;
import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;
import com.vaadin.testbench.TestBenchElement;

public class SimpleIT extends ChromeBrowserTest {
    @Before
    public void init() {
        open();
    }

    @Test
    public void simplePage_withWhiteList_works() {
        TestBenchElement viewElement = $("simple-view").first();
        NativeButtonElement button = viewElement.$(NativeButtonElement.class)
                .id("button");

        button.click();

        InputTextElement log = viewElement.$(InputTextElement.class).id("log");
        Assert.assertEquals(SimpleView.CLICKED_MESSAGE, log.getValue());
    }

    @Override
    protected String getTestPath() {
        return "/";
    }
}
