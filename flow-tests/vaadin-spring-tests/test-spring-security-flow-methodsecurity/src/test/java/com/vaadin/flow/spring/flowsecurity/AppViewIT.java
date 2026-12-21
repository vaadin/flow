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

import com.vaadin.flow.component.html.testbench.DivElement;
import com.vaadin.flow.component.html.testbench.NativeButtonElement;

public class AppViewIT extends AbstractIT {

    private static final String LOGIN_PATH = "my/login/page";
    private static final String USER_FULLNAME = "John the User";
    private static final String ADMIN_FULLNAME = "Emma the Admin";

    @Test
    public void userAppliesForLoan_accessGranted() {
        open("private");
        assertPathShown(LOGIN_PATH);
        loginUser();
        assertPrivatePageShown(USER_FULLNAME);

        $(NativeButtonElement.class).id("applyForLoan").click();
        String balance = $("span").id("balanceText").getText();
        Assert.assertEquals(
                "Hello John the User, your bank account balance is $20000.00.",
                balance);
    }

    @Test
    public void userAppliesForHugeLoan_accessDenied() {
        open("private");
        assertPathShown(LOGIN_PATH);
        loginUser();
        assertPrivatePageShown(USER_FULLNAME);

        $(NativeButtonElement.class).id("applyForHugeLoan").click();
        Assert.assertEquals("Application failed: Access Denied",
                awaitNotificationText());
    }

    @Test
    public void adminAppliesForHugeLoan_accessGranted() {
        open("private");
        assertPathShown(LOGIN_PATH);
        loginAdmin();
        assertPrivatePageShown(ADMIN_FULLNAME);

        $(NativeButtonElement.class).id("applyForHugeLoan").click();
        String balance = $("span").id("balanceText").getText();
        Assert.assertEquals(
                "Hello Emma the Admin, your bank account balance is $1200000.00.",
                balance);
    }

    @Test
    public void adminAppliesForLoan_accessDenied() {
        open("private");
        assertPathShown(LOGIN_PATH);
        loginAdmin();
        assertPrivatePageShown(ADMIN_FULLNAME);

        $(NativeButtonElement.class).id("applyForLoan").click();
        Assert.assertEquals("Application failed: Access Denied",
                awaitNotificationText());
    }

    private String awaitNotificationText() {
        return waitUntil(d -> $(DivElement.class)
                .withAttribute("class", "notification").first()).getText();
    }

}
