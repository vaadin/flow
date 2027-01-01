/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.spring.test.routescope;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import com.vaadin.flow.spring.test.AbstractSpringTest;

public class RouteScopedComponentReloadIT extends AbstractSpringTest {

    @Override
    protected String getTestPath() {
        return "/route-scoped-component";
    }

    @Test
    public void reloadWhilePreviousUIIsOpen_newUIGetsNewComponent() {
        open();

        WebElement component = findElement(By.id("route-scoped-component"));
        String previousText = component.getText();

        // Keep the previous UI open on the server, as when the tab crashes
        // and the page ends without its unload beacon
        executeScript("navigator.sendBeacon = () => true;");
        getDriver().navigate().refresh();
        waitUntil(ExpectedConditions.stalenessOf(component));
        waitForElementPresent(By.id("route-scoped-component"));

        Assert.assertNotEquals("The new UI got the component of the open UI",
                previousText,
                findElement(By.id("route-scoped-component")).getText());
    }
}
