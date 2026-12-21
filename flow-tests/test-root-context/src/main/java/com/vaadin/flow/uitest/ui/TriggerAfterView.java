/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import java.time.Duration;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.TriggerAfterView", layout = ViewTestLayout.class)
public class TriggerAfterView extends AbstractDivView {

    static final String WAITING = "waiting";
    static final String FIRED = "fired";

    public TriggerAfterView() {
        Div status = new Div();
        status.setId("status");
        status.setText(WAITING);

        // Run a server-side task ~500 ms after the request that arms it,
        // triggered by a client timer round trip. No push enabled.
        add(createButton("Trigger after", "triggerAfter",
                e -> UI.getCurrent().triggerAfter(Duration.ofMillis(500),
                        () -> status.setText(FIRED))));

        add(status);
    }
}
