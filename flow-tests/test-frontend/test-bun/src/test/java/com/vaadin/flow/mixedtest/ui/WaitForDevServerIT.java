/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.mixedtest.ui;

import org.junit.Assert;
import org.junit.Test;

import com.vaadin.flow.testutil.ChromeBrowserTest;


public class WaitForDevServerIT extends ChromeBrowserTest {

    @Override
    protected String getTestPath() {
        return "/context-path/servlet-path/route-path";
    }

    @Test
    public void testIds() {
        open();
        Assert.assertTrue("Only waits for Dev Server initialization to prevent pending tasks blocking Jetty shutdown", true);
    }
}
