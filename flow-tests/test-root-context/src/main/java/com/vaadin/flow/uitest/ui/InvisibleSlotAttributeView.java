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
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.InvisibleSlotAttributeView", layout = ViewTestLayout.class)
public class InvisibleSlotAttributeView extends AbstractDivView {

    public InvisibleSlotAttributeView() {
        Div target = new Div("Initially invisible");
        target.setId("target");
        target.getElement().setAttribute("slot", "drawer");
        target.getElement().setAttribute("data-info", "sensitive");
        target.setVisible(false);

        NativeButton showButton = new NativeButton("Make visible",
                e -> target.setVisible(true));
        showButton.setId("show-button");

        add(showButton, target);
    }
}
