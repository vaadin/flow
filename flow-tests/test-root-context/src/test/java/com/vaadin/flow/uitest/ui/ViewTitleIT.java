/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import org.junit.Assert;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import com.vaadin.flow.component.html.testbench.SelectElement;
import com.vaadin.flow.testcategory.IgnoreOSGi;
import com.vaadin.flow.testutil.ChromeBrowserTest;

@Category(IgnoreOSGi.class)
public class ViewTitleIT extends ChromeBrowserTest {

    @Override
    protected void open() {
        getDriver().get(getRootURL() + "/view/");
        waitForDevServer();
    }

    @Test
    public void testNoViewTitle() {
        open();
        openView("BasicElementView");

        verifyTitle("");
    }

    @Test
    public void testSetTitleAfterNavigationEvent() {
        open();
        openView("SetTitleAfterNavigationEventView");

        verifyTitle("my-changed-title-after-AfterNavigationEvent");
    }

    @Test
    public void testViewTitleAnnotation() {
        open();
        openView("TitleView");

        verifyTitle("Title view");
    }

    @Test
    public void testViewDynamicTitle() {
        open();
        openView("DynamicTitleView");

        verifyTitle("dynamic title view");
    }

    @Test
    public void testViewDynamicPageTitleAnnotation() {
        open();
        openView("DynamicPageTitleView");

        verifyTitle("generated dynamic title");
    }

    private void openView(String viewName) {
        SelectElement input = $(SelectElement.class).first();
        input.selectByText(viewName);
    }

    private void verifyTitle(String title) {
        Assert.assertEquals("Page title does not match", title,
                getDriver().getTitle());
    }

}
