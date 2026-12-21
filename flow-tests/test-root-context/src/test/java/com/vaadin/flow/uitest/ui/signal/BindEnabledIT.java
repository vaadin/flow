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
import org.openqa.selenium.WebElement;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

/**
 * Integration tests for binding element enabled state to signals.
 */
public class BindEnabledIT extends ChromeBrowserTest {

    @Test
    public void toggleSignal_updatesEnabledState() {
        open();

        NativeButtonElement toggleChild = $(NativeButtonElement.class)
                .id("toggle-button-child");
        NativeButtonElement toggleParent = $(NativeButtonElement.class)
                .id("toggle-button-parent");
        Assert.assertEquals("", getClickInfo());

        // Initially enabled
        Assert.assertNull(getDisabledAttribute());
        getChildTarget().click();
        Assert.assertEquals("Clicked: 1", getClickInfo());

        toggleChild.click();
        // explicitly disabled
        Assert.assertEquals("true", getDisabledAttribute());

        toggleParent.click();
        // still explicitly disabled
        Assert.assertEquals("true", getDisabledAttribute());

        toggleChild.click();
        // still disabled due to parent being disabled
        Assert.assertEquals("true", getDisabledAttribute());
        // events from client to server are disabled
        getChildTarget().click();
        Assert.assertEquals("Clicked: 1", getClickInfo());

        toggleParent.click();
        // enabled again
        Assert.assertNull(getDisabledAttribute());
        getChildTarget().click();
        Assert.assertEquals("Clicked: 2", getClickInfo());
    }

    private WebElement getChildTarget() {
        return findElement(By.id("target-enabled-initially"));
    }

    private String getDisabledAttribute() {
        return getChildTarget().getDomAttribute("disabled");
    }

    private String getClickInfo() {
        return findElement(By.id("click-info")).getText();
    }
}
