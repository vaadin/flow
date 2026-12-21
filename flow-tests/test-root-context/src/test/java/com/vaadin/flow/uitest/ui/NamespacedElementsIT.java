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

public class NamespacedElementsIT extends ChromeBrowserTest {

    @Test
    public void checkNamespace() {
        open();

        String svgNamespace = getNameSpace(findElement(By.tagName("rect")));
        Assert.assertTrue("Namespace should contain svg",
                svgNamespace.toLowerCase().contains("svg"));

        String mathNamespace = getNameSpace(findElement(By.tagName("math")));
        Assert.assertTrue("Namespace should contain mathml",
                mathNamespace.toLowerCase().contains("mathml"));

        String paragraphNamespace = getNameSpace(findElement(By.tagName("p")));
        Assert.assertFalse("Default NS should not contain svg",
                paragraphNamespace.toLowerCase().contains("svg"));

    }

    private static String getNameSpace(WebElement element) {
        return element.getDomProperty("namespaceURI");
    }
}
