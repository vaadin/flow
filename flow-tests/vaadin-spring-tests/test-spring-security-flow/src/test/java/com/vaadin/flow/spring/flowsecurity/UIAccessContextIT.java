/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowsecurity;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.WebDriver;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.testbench.HasElementQuery;
import com.vaadin.testbench.TestBenchElement;

public class UIAccessContextIT extends AbstractIT {

    @Test
    public void securityContextSetForUIAccess() throws Exception {
        String expectedUserBalance = "Hello John the User, your bank account balance is $10000.00.";
        String expectedAdminBalance = "Hello Emma the Admin, your bank account balance is $200000.00.";

        WebDriver adminBrowser = getDriver();
        try {
            super.setup();
            open("private");
            loginUser();
            TestBenchElement balance = waitUntil(
                    d -> $("span").id("balanceText"));
            Assert.assertEquals(expectedUserBalance, balance.getText());

            open("private", adminBrowser);
            HasElementQuery adminContext = () -> adminBrowser;
            loginAdmin(adminContext);
            TestBenchElement adminBalance = waitUntil(
                    d -> adminContext.$("span").id("balanceText"));
            Assert.assertEquals(expectedAdminBalance, adminBalance.getText());

            NativeButtonElement sendRefresh = $(NativeButtonElement.class)
                    .id("sendRefresh");
            sendRefresh.click();
            Assert.assertEquals(expectedUserBalance, balance.getText());
            Assert.assertEquals(expectedAdminBalance, adminBalance.getText());

            NativeButtonElement adminSendRefresh = adminContext
                    .$(NativeButtonElement.class).id("sendRefresh");
            adminSendRefresh.click();
            Assert.assertEquals(expectedUserBalance, balance.getText());
            Assert.assertEquals(expectedAdminBalance, adminBalance.getText());
        } finally {
            adminBrowser.quit();
        }
    }

    private void loginAdmin(HasElementQuery adminContext) {
        waitForClientRouter();
        submitLogin(adminContext, "emma", "emma");
        waitUntilNot(driver -> ((WebDriver) adminContext.getContext())
                .getCurrentUrl().contains("my/login/page"));
        waitUntilNot(driver -> loginOverlayPresent(adminContext));
    }

}
