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
import org.openqa.selenium.support.ui.ExpectedConditions;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

public class InvisibleSlotAttributeIT extends ChromeBrowserTest {

    @Test
    public void initiallyInvisibleElement_slotAttributeImmediatelyPropagated() {
        open();

        // Find the element by the "slot" attribute, since "id" property
        // is not bound for invisible elements
        WebElement target = findElement(By.cssSelector("[slot='drawer']"));

        // Element is hidden but "slot" attribute should be present
        Assert.assertEquals(Boolean.TRUE.toString(),
                target.getAttribute("hidden"));
        Assert.assertEquals("drawer", target.getAttribute("slot"));
        // Non-structural attributes must NOT be sent for invisible elements
        Assert.assertNull(target.getAttribute("data-info"));

        $(NativeButtonElement.class).id("show-button").click();

        // After becoming visible, the element is re-bound and gets its id
        waitUntil(ExpectedConditions.presenceOfElementLocated(By.id("target")));
        WebElement visibleTarget = findElement(By.id("target"));

        // "hidden" should be gone and "slot" should still be present
        Assert.assertNull(visibleTarget.getAttribute("hidden"));
        Assert.assertEquals("drawer", visibleTarget.getAttribute("slot"));

        // All attributes are sent after the element becomes visible
        Assert.assertEquals("sensitive",
                visibleTarget.getAttribute("data-info"));
    }
}
