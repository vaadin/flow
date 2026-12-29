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
package com.vaadin.flow.spring.securitymvc;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;

import com.vaadin.flow.testutil.ChromeBrowserTest;
import com.vaadin.testbench.TestBenchElement;

public class SecurityMvcIT extends ChromeBrowserTest {

    @Override
    protected String getTestPath() {
        return "/";
    }

    @Test
    public void publicView_shownWithoutLogin() {
        open("");
        Assert.assertEquals("Public view",
                waitUntil(driver -> $("*").id("public-view")).getText());
        checkLogsForErrors();
    }

    @Test
    public void privateView_requiresLogin_shownAfterLogin() {
        open("private");
        loginAs("john");

        TestBenchElement privateView = waitUntil(
                driver -> $("*").id("private-view"));
        Assert.assertEquals("Private view for john", privateView.getText());
        Assert.assertTrue(getDriver().getCurrentUrl().contains("/private"));
        checkLogsForErrors();
    }

    @Test
    public void adminView_userWithoutAdminRole_denied() {
        open("admin");
        loginAs("john");

        String expected = "Could not navigate to 'admin'";
        try {
            waitUntil(driver -> getBodyText().contains(expected));
        } catch (TimeoutException e) {
            Assert.fail("Expected the page to contain \"" + expected
                    + "\". Actual URL: " + getDriver().getCurrentUrl()
                    + ", page text: " + getBodyText());
        }
        Assert.assertTrue($("*").withId("admin-view").all().isEmpty());
    }

    @Test
    public void adminView_userWithAdminRole_shown() {
        open("admin");
        loginAs("emma");

        Assert.assertEquals("Admin view",
                waitUntil(driver -> $("*").id("admin-view")).getText());
        checkLogsForErrors();
    }

    private void loginAs(String username) {
        try {
            waitUntil(driver -> driver.getCurrentUrl().endsWith("/login"));
        } catch (TimeoutException e) {
            Assert.fail("Expected a redirect to the login view. Actual URL: "
                    + getDriver().getCurrentUrl());
        }
        checkLogsForErrors();

        $("*").id("username").sendKeys(username);
        $("*").id("password").sendKeys(username);
        $("*").id("submit").click();
    }

    private String getBodyText() {
        return getDriver().findElement(By.tagName("body")).getText();
    }

    private void open(String path) {
        getDriver().get(getRootURL() + "/" + path);
    }
}
