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
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.trigger.internal.DomEventTrigger;
import com.vaadin.flow.component.trigger.internal.PropertyInput;
import com.vaadin.flow.component.trigger.internal.SetSignalAction;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

/**
 * Wires a {@code DomEventTrigger} on an {@link Input}'s {@code input} event to
 * a {@link SetSignalAction} that pushes the field's current {@code value}
 * property into a {@link ValueSignal}. A {@link Signal#effect} mirrors the
 * signal value into a status {@link Div}, so the IT can assert that typing into
 * the field propagates client → signal → effect → DOM.
 */
@Route(value = "com.vaadin.flow.uitest.ui.TriggerSetSignalView", layout = ViewTestLayout.class)
public class TriggerSetSignalView extends AbstractDivView {

    @Override
    protected void onShow() {
        Input field = new Input();
        field.setId("source");
        Div status = new Div();
        status.setId("status");
        add(field, status);

        ValueSignal<String> signal = new ValueSignal<>("");
        Signal.effect(this, () -> status.setText(signal.get()));

        new DomEventTrigger(field, "input")
                .triggers(new SetSignalAction<>(signal, String.class,
                        new PropertyInput<>(field, "value", String.class)));
    }
}
