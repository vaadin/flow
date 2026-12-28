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

        waitUntil(driver -> driver.getPageSource()
                .contains("Could not navigate to 'admin'"));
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
        waitUntil(driver -> driver.getCurrentUrl().endsWith("/login"));
        checkLogsForErrors();

        $("*").id("username").sendKeys(username);
        $("*").id("password").sendKeys(username);
        $("*").id("submit").click();
    }

    private void open(String path) {
        getDriver().get(getRootURL() + "/" + path);
    }
}
