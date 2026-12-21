/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.fullscreen.Fullscreen;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;

/**
 * Wires {@code Fullscreen.onClick(button).enter(this, ...)} so the component
 * being fullscreened is the route root itself. With no parent layout the view
 * is the wrapper's direct child, which is the case where
 * {@code requestComponentFullscreen} used to crash because the placeholder
 * comment became the wrapper's first node. The button and status div live
 * inside this root so the IT can drive and assert the outcome.
 */
@Route("com.vaadin.flow.uitest.ui.TriggerRequestFullscreenRootView")
public class TriggerRequestFullscreenRootView extends AbstractDivView {

    @Override
    protected void onShow() {
        setId("root");
        NativeButton goButton = new NativeButton("Fullscreen");
        goButton.setId("go");
        Div status = new Div();
        status.setId("status");

        add(goButton, status);

        Fullscreen.onClick(goButton).enter(this, () -> status.setText("ok"),
                err -> status
                        .setText("err:" + err.name() + ":" + err.message()));
    }
}
