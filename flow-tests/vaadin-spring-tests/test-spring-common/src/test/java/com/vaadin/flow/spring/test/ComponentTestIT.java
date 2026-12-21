/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.test;

import org.junit.Assert;
import org.junit.Test;

import com.vaadin.flow.component.html.testbench.DivElement;
import com.vaadin.flow.component.html.testbench.NativeButtonElement;

public class ComponentTestIT extends AbstractSpringTest {

    @Test
    public void componentsAreFoundAndLoaded() throws Exception {
        open();

        $(NativeButtonElement.class).waitForFirst();

        $(NativeButtonElement.class).first().click();

        Assert.assertTrue("Clicking button should have shown the notification.",
                $(DivElement.class).id("notification").isDisplayed());
    }

    @Override
    protected String getTestPath() {
        return "/component-test";
    }

}
