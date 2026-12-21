/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowsecurity.views;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;

@PageTitle("Timeout")
@Route(value = "timeout", layout = MainView.class)
@AnonymousAllowed
public class TimeoutView extends Div {

    public TimeoutView() {
        add(new Paragraph("You should only get here on proper Timeout"));

        getStyle().set("display", "flex").set("flex-direction", "column")
                .set("justify-content", "center").set("align-items", "center")
                .set("width", "100%").set("height", "100%")
                .set("text-align", "center");
    }

}
