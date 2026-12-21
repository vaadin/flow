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
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

/**
 * Wires {@code Fullscreen.onClick(button).enter(panel, ...)} so a click on the
 * button asks for fullscreen on the target {@link Div}. The success/error
 * consumers write the outcome into a status div so the IT can assert both
 * paths. The IT replaces {@code Element.prototype.requestFullscreen} with a
 * recording shim so the assertions don't depend on browser fullscreen
 * permissions (which CI Chrome routinely denies).
 */
@Route(value = "com.vaadin.flow.uitest.ui.TriggerRequestFullscreenView", layout = ViewTestLayout.class)
public class TriggerRequestFullscreenView extends AbstractDivView {

    @Override
    protected void onShow() {
        Div panel = new Div();
        panel.setId("panel");
        panel.setText("panel");
        NativeButton goButton = new NativeButton("Fullscreen");
        goButton.setId("go");
        Div status = new Div();
        status.setId("status");

        add(panel, goButton, status);

        Fullscreen.onClick(goButton).enter(panel, () -> status.setText("ok"),
                err -> status
                        .setText("err:" + err.name() + ":" + err.message()));
    }
}
