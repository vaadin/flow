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

import com.vaadin.flow.component.html.testbench.DivElement;
import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

public class ClassListBindIT extends ChromeBrowserTest {

    @Test
    public void toggleSignal_updatesClassAndStyling() {
        open("com.vaadin.flow.uitest.ui.ClassListBindView");

        DivElement target = $(DivElement.class).id("target");
        NativeButtonElement toggle = $(NativeButtonElement.class).id("toggle");

        // Initially: highlight is false -> default color
        String initialColor = target.getCssValue("color");
        Assert.assertNotEquals("rgba(255, 0, 0, 1)", initialColor);
        String classAttribute = target.getAttribute("class");
        Assert.assertNotNull(classAttribute);
        Assert.assertFalse(classAttribute.contains("highlight"));

        // Toggle on
        toggle.click();
        waitUntil(
                d -> "rgba(255, 0, 0, 1)".equals(target.getCssValue("color")));
        classAttribute = target.getAttribute("class");
        Assert.assertNotNull(classAttribute);
        Assert.assertTrue(classAttribute.contains("highlight"));

        // Toggle off
        toggle.click();
        waitUntil(
                d -> !"rgba(255, 0, 0, 1)".equals(target.getCssValue("color")));
        classAttribute = target.getAttribute("class");
        Assert.assertNotNull(classAttribute);
        Assert.assertFalse(classAttribute.contains("highlight"));
    }
}
