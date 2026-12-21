/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.DynamicPageTitle;
import com.vaadin.flow.router.PageTitleContext;
import com.vaadin.flow.router.PageTitleGenerator;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.DynamicPageTitleView", layout = ViewTestLayout.class)
@DynamicPageTitle(DynamicPageTitleView.Generator.class)
public class DynamicPageTitleView extends AbstractDivView {

    public static class Generator implements PageTitleGenerator {
        @Override
        public String generatePageTitle(PageTitleContext context) {
            return "generated dynamic title";
        }
    }

    @Override
    protected void onShow() {
        removeAll();
        Div div = new Div();
        div.setText("Dynamic page title view");
        div.setId("dynamic-page-title");
        add(div);
    }
}
