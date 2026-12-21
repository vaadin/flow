/*
 * Copyright (C) 2000-2024 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.push;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.logging.LogEntry;

import com.vaadin.flow.testutil.ChromeBrowserTest;

public class PushUnloadPolicyIT extends ChromeBrowserTest {

    @Test
    public void unloadBlocked_pushClientLoaded_noPermissionsPolicyViolation() {
        open();

        waitUntil(driver -> (Boolean) executeScript(
                "return !!(window.vaadinPush && window.vaadinPush.atmosphere)"));

        Assert.assertEquals(
                "The push client should not register an unload listener",
                List.of(),
                getLogEntries(java.util.logging.Level.ALL).stream()
                        .map(LogEntry::getMessage)
                        .filter(message -> message
                                .contains("Permissions policy violation"))
                        .collect(Collectors.toList()));
    }
}
