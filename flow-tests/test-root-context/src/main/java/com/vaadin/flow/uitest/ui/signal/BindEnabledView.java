/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.signal;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.signals.local.ValueSignal;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

/**
 * View for testing binding enabled state to a Signal.
 */
@Route(value = "com.vaadin.flow.uitest.ui.signal.BindEnabledView", layout = ViewTestLayout.class)
public class BindEnabledView extends Div {

    private final ValueSignal<Boolean> signal1 = new ValueSignal<>(true);
    private final ValueSignal<Boolean> signal2 = new ValueSignal<>(true);

    private int counter;

    public BindEnabledView() {
        Div info = new Div();
        info.setId("click-info");

        Div targetEnabledInitially = new Div("Enabled initially");
        targetEnabledInitially.setId("target-enabled-initially");
        targetEnabledInitially.bindEnabled(signal1);
        targetEnabledInitially.addClickListener(event -> {
            info.setText("Clicked: " + (++counter));
        });

        Div parent = new Div();
        parent.setId("parent-enabled-initially");
        parent.bindEnabled(signal2);

        NativeButton toggleChildButton = new NativeButton(
                "Toggle enabled Signal value",
                e -> signal1.set(!signal1.peek()));
        toggleChildButton.setId("toggle-button-child");

        NativeButton toggleParentButton = new NativeButton(
                "Toggle parent enabled Signal value",
                e -> signal2.set(!signal2.peek()));
        toggleParentButton.setId("toggle-button-parent");

        parent.add(targetEnabledInitially);
        add(parent, toggleChildButton, toggleParentButton, info);
    }

}
