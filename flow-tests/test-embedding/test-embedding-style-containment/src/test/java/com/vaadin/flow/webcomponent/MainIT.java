/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.webcomponent;

import org.junit.Assert;
import org.junit.Test;

import com.vaadin.flow.component.html.testbench.InputTextElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

public class MainIT extends ChromeBrowserTest {

    @Override
    protected String getTestPath() {
        return "/com.vaadin.flow.webcomponent.MainView";
    }

    @Test
    public void cssImportOnExporter_doesNotLeakToMainView() {
        open();
        checkLogsForErrors();

        InputTextElement userNameInput = $(InputTextElement.class)
                .id("userName");
        InputTextElement passwordInput = $(InputTextElement.class)
                .id("password");

        // The @CssImport on LoginFormExporter should NOT affect the regular
        // Vaadin view
        // Verify that the inputs do NOT have the colored backgrounds from
        // styles-in-frontend.css
        String userNameBg = userNameInput.getCssValue("background-color");
        String passwordBg = passwordInput.getCssValue("background-color");

        Assert.assertNotEquals(
                "LoginForm in MainView should not have blue background from @CssImport on exporter",
                "rgba(0, 0, 255, 1)", userNameBg);

        Assert.assertNotEquals(
                "LoginForm in MainView should not have red background from @CssImport on exporter",
                "rgba(255, 0, 0, 1)", passwordBg);
    }
}
