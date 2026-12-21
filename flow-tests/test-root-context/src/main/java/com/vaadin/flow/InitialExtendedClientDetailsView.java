/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.page.ExtendedClientDetails;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.router.Route;

@Route("com.vaadin.flow.InitialExtendedClientDetailsView")
public class InitialExtendedClientDetailsView extends Div {

    public InitialExtendedClientDetailsView() {
        Page page = UI.getCurrent().getPage();

        // Use the deprecated API to ensure details are available when callback
        // is invoked
        page.retrieveExtendedClientDetails(details -> {
            if (details == null) {
                throw new IllegalStateException(
                        "Extended client details must not be null in callback");
            }
            displayDetails(details);
        });
    }

    private void displayDetails(ExtendedClientDetails details) {
        addSpan("screenWidth", details.getScreenWidth());
        addSpan("screenHeight", details.getScreenHeight());
        addSpan("windowInnerWidth", details.getWindowInnerWidth());
        addSpan("windowInnerHeight", details.getWindowInnerHeight());
        addSpan("bodyClientWidth", details.getBodyClientWidth());
        addSpan("bodyClientHeight", details.getBodyClientHeight());
        addSpan("timezoneOffset", details.getTimezoneOffset());
        addSpan("timeZoneId", details.getTimeZoneId());
        addSpan("rawTimezoneOffset", details.getRawTimezoneOffset());
        addSpan("DSTSavings", details.getDSTSavings());
        addSpan("DSTInEffect", details.isDSTInEffect());
        addSpan("currentDate", details.getCurrentDate());
        addSpan("touchDevice", details.isTouchDevice());
        addSpan("devicePixelRatio", details.getDevicePixelRatio());
        addSpan("windowName", details.getWindowName());
    }

    private void addSpan(String name, Object value) {
        Span span = new Span(value.toString());
        span.setId(name);
        add(span);
    }
}
