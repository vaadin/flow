/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import java.util.concurrent.atomic.AtomicInteger;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.page.PageVisibility;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.PageVisibilityView", layout = ViewTestLayout.class)
public class PageVisibilityView extends AbstractDivView {

    @Override
    protected void onShow() {
        Div state = new Div();
        state.setId("state");
        Div updates = new Div();
        updates.setId("updates");
        updates.setText("0");
        add(state, updates);

        Signal<PageVisibility> signal = UI.getCurrent().getPage()
                .pageVisibilitySignal();
        AtomicInteger count = new AtomicInteger();
        Signal.effect(this, () -> {
            PageVisibility v = signal.get();
            state.setText(v.name());
            updates.setText(String.valueOf(count.incrementAndGet()));
        });
    }
}
