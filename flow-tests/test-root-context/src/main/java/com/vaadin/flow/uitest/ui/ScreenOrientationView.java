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
import com.vaadin.flow.component.screenorientation.ScreenOrientation;
import com.vaadin.flow.component.screenorientation.ScreenOrientationData;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.ScreenOrientationView", layout = ViewTestLayout.class)
public class ScreenOrientationView extends AbstractDivView {

    @Override
    protected void onShow() {
        Div type = new Div();
        type.setId("type");
        Div angle = new Div();
        angle.setId("angle");
        add(type, angle);

        Signal<ScreenOrientationData> signal = ScreenOrientation
                .orientationSignal();
        type.bindText(signal.map(data -> data.type().name()));
        angle.bindText(signal.map(data -> String.valueOf(data.angle())));
    }
}
