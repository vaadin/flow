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
package com.vaadin.flow;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.By;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

public class PostponeUpdateIT extends ChromeBrowserTest {

    @Test
    public void postpone_continueKeepsCurrentUrl() {
        open();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();

        String updatedUrl = getDriver().getCurrentUrl();

        // navigate again to see that we do not revert to url we came in with.
        findElement(By.id("link")).click();

        waitUntil(driver -> isElementPresent(By.id("proceedButton")));

        Assert.assertEquals(String.format(
                "Before proceed, the URL in the address bar should stay as %s. But, it was %s",
                updatedUrl, getDriver().getCurrentUrl()),
                getDriver().getCurrentUrl(), updatedUrl);
        String currentTarget = findElement(By.id("link")).getText();

        $(NativeButtonElement.class).id("proceedButton").click();

        Assert.assertFalse(
                "Proceeding should have updated parameter from "
                        + currentTarget,
                getDriver().getCurrentUrl().endsWith(currentTarget));
    }

    @Test
    public void postpone_cancelResetsUrlOnBack() {
        open();
        String initialUrl = getDriver().getCurrentUrl();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();

        String updatedUrl = getDriver().getCurrentUrl();

        // Go back to previous
        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("cancelButton")));

        $(NativeButtonElement.class).id("cancelButton").click();

        Assert.assertEquals("Canceling should revert to " + updatedUrl,
                getDriver().getCurrentUrl(), updatedUrl);

        // The history entry of the cancelled navigation is still there
        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")));
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(initialUrl), 5);
    }

    @Test
    public void postpone_backKeepsUrlUntilProceedAndKeepsForwardHistory() {
        open();
        String initialUrl = getDriver().getCurrentUrl();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/1"));

        String postponingUrl = getDriver().getCurrentUrl();

        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")));
        Assert.assertEquals(
                "While the navigation is postponed, the URL should stay",
                postponingUrl, getDriver().getCurrentUrl());

        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(initialUrl), 5);

        getDriver().navigate().forward();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")));
        Assert.assertEquals(
                "While the forward navigation is postponed, the URL should stay",
                initialUrl, getDriver().getCurrentUrl());

        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(postponingUrl), 5);
    }

    @Test
    public void postpone_linkWhileBackPostponed_backStillReachesTarget() {
        open();
        String initialUrl = getDriver().getCurrentUrl();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/1"));

        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("cancelButton")));

        // A new navigation replaces the postponed back navigation
        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("cancelButton").click();
        waitUntil(driver -> !isElementPresent(By.id("cancelButton")));

        // The entry of the replaced back navigation leads to its target
        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")));
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(initialUrl), 5);
    }

    @Test
    public void postpone_cancelForward_keepsUrlAndForwardHistory() {
        open();
        String initialUrl = getDriver().getCurrentUrl();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/1"));
        String postponingUrl = getDriver().getCurrentUrl();

        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")));
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(initialUrl), 5);

        // Forward is postponed and then cancelled
        getDriver().navigate().forward();
        waitUntil(driver -> isElementPresent(By.id("cancelButton")));
        Assert.assertEquals(
                "While the forward navigation is postponed, the URL should stay",
                initialUrl, getDriver().getCurrentUrl());
        $(NativeButtonElement.class).id("cancelButton").click();
        waitUntil(driver -> !isElementPresent(By.id("cancelButton")));
        Assert.assertEquals("Cancelling should keep the URL of the view",
                initialUrl, getDriver().getCurrentUrl());

        // The cancelled target is still ahead in the history: forward
        // reaches it again
        getDriver().navigate().forward();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")), 5);
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(postponingUrl), 5);

        // And no entry was added behind the view: back reaches the initial
        // view, not a copy of the cancelled target
        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")), 5);
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(initialUrl), 5);
    }

    @Test
    public void postpone_cancelMultiStepBack_keepsUrlAndHistory() {
        open();
        String initialUrl = getDriver().getCurrentUrl();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/1"));
        String firstUrl = getDriver().getCurrentUrl();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/2"));
        String secondUrl = getDriver().getCurrentUrl();

        executeScript("history.go(-2)");
        waitUntil(driver -> isElementPresent(By.id("cancelButton")));
        Assert.assertEquals(
                "While the navigation is postponed, the URL should stay",
                secondUrl, getDriver().getCurrentUrl());
        $(NativeButtonElement.class).id("cancelButton").click();
        waitUntil(driver -> !isElementPresent(By.id("cancelButton")));
        Assert.assertEquals("Cancelling should keep the URL of the view",
                secondUrl, getDriver().getCurrentUrl());

        // The entries in between are still there
        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")), 5);
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(firstUrl), 5);

        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")), 5);
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(initialUrl), 5);
    }

    @Test
    public void postpone_reloadWhileBackPostponed_keepsHistory() {
        open();
        String initialUrl = getDriver().getCurrentUrl();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/1"));
        String postponingUrl = getDriver().getCurrentUrl();

        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("cancelButton")));

        getDriver().navigate().refresh();
        waitUntil(driver -> isElementPresent(By.id("link")), 5);
        Assert.assertEquals("The reload should show the view that was active",
                postponingUrl, getDriver().getCurrentUrl());

        // Back is postponed again and the history is as before the reload
        getDriver().navigate().back();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")), 5);
        Assert.assertEquals(
                "While the navigation is postponed, the URL should stay",
                postponingUrl, getDriver().getCurrentUrl());
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(initialUrl), 5);

        getDriver().navigate().forward();
        waitUntil(driver -> isElementPresent(By.id("proceedButton")), 5);
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().equals(postponingUrl), 5);
    }

    @Test
    public void postpone_twoQuickBacks_keepsActiveUrl() {
        open();

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/1"));

        findElement(By.id("link")).click();
        $(NativeButtonElement.class).id("proceedButton").click();
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/2"));
        String activeUrl = getDriver().getCurrentUrl();

        // The second back happens before the server answers the first one
        executeScript("history.back(); setTimeout(() => history.back(), 20)");
        waitUntil(driver -> isElementPresent(By.id("cancelButton")));
        waitUntil(driver -> driver.getCurrentUrl().equals(activeUrl), 5);

        $(NativeButtonElement.class).id("cancelButton").click();
        waitUntil(driver -> !isElementPresent(By.id("cancelButton")));
        Assert.assertEquals("Cancelling should keep the URL of the view",
                activeUrl, getDriver().getCurrentUrl());
    }

}
