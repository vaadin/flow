/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowsecuritywebsocket;

import org.junit.Test;

public class AppViewIT extends com.vaadin.flow.spring.flowsecurity.AppViewIT {

    @Test
    public void websocket_roles_checked_correctly_during_navigation() {
        open("admin");
        loginAdmin();
        navigateTo("");
        assertRootPageShown();
        navigateTo("admin");
        assertAdminPageShown(ADMIN_FULLNAME);
    }
}
