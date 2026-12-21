/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.test;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;

@Route("component-test")
public class ComponentTestView extends Div {

    public ComponentTestView() {
        Div notification = new Div();
        notification.setId("notification");
        notification.setVisible(false);

        NativeButton button = new NativeButton("Click me", event -> {
            notification.setText("Clicked!");
            notification.setVisible(true);
        });

        add(button, notification);
    }
}
