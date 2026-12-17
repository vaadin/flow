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
package com.vaadin.flow.test.browsertab;

import org.junit.jupiter.api.Assertions;
import org.openqa.selenium.By;

import com.vaadin.flow.test.AbstractDefaultIT;
import com.vaadin.flow.test.TestFor;
import com.vaadin.testbench.BrowserTest;

import static com.vaadin.flow.test.browsertab.BrowserTabOtherView.OTHER_VIEW_ID;
import static com.vaadin.flow.test.browsertab.BrowserTabView.TOKEN_ID;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@TestFor(BrowserTabView.class)
public class BrowserTabIT extends AbstractDefaultIT {

    @BrowserTest
    public void reloadAndFullPageNavigation_sameTab_attributeIsKept() {
        open();
        String token = getToken();

        open();
        Assertions.assertEquals(token, getToken(),
                "Reload should keep the tab attribute");

        getDriver().get(getRootURL() + "/browser-tab-other");
        waitForElementPresent(By.id(OTHER_VIEW_ID));
        open();
        Assertions.assertEquals(token, getToken(),
                "Navigating away and back should keep the tab attribute");
    }

    @BrowserTest
    public void otherTab_attributeIsNotShared() {
        open();
        String firstWindow = getDriver().getWindowHandle();
        String token = getToken();

        executeScript("window.open(arguments[0], '_blank');", getTestURL());
        waitUntil(driver -> driver.getWindowHandles().size() == 2);
        String secondWindow = getDriver().getWindowHandles().stream()
                .filter(handle -> !handle.equals(firstWindow)).findFirst()
                .orElseThrow();
        getDriver().switchTo().window(secondWindow);

        assertNotEquals(token, getToken(),
                "Another tab should get its own attributes");
    }

    private String getToken() {
        waitForElementPresent(By.id(TOKEN_ID));
        return findElement(By.id(TOKEN_ID)).getText();
    }
}
