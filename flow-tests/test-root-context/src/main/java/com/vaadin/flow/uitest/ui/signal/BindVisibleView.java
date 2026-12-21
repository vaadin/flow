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
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

/**
 * Test view for testing Signal binding with
 * {@link com.vaadin.flow.component.Component#bindVisible(Signal)}.
 */
@Route(value = "com.vaadin.flow.uitest.ui.signal.BindVisibleView", layout = ViewTestLayout.class)
public class BindVisibleView extends Div {

    private final ValueSignal<Boolean> signal1 = new ValueSignal<>(true);
    private final ValueSignal<Boolean> signal2 = new ValueSignal<>(false);

    public BindVisibleView() {
        Div targetVisibleInitially = new Div("Visible initially");
        targetVisibleInitially.setId("target-visible-initially");
        targetVisibleInitially.bindVisible(signal1);

        Div targetHiddenInitially = new Div("Hidden initially");
        targetHiddenInitially.setId("target-hidden-initially");
        targetHiddenInitially.bindVisible(signal2);

        NativeButton toggleButton1 = new NativeButton(
                "Toggle visible Signal value",
                e -> signal1.set(!signal1.peek()));
        toggleButton1.setId("toggle-button-1");

        NativeButton toggleButton2 = new NativeButton(
                "Toggle visible Signal value",
                e -> signal2.set(!signal2.peek()));
        toggleButton2.setId("toggle-button-2");

        add(targetVisibleInitially, targetHiddenInitially, toggleButton1,
                toggleButton2);
    }
}
