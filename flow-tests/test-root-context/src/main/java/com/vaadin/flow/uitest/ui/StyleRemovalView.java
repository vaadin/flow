/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.shared.Registration;

@Route("com.vaadin.flow.uitest.ui.StyleRemovalView")
public class StyleRemovalView extends Div {

    private Registration styleRegistration;
    private Registration styleRegistration2;

    public StyleRemovalView() {
        // Test div to apply styles to
        Div testDiv = new Div("Test Content");
        testDiv.setId("test-div");

        // Single style add/remove test
        NativeButton addStyle = new NativeButton("Add Style", e -> {
            if (styleRegistration == null) {
                styleRegistration = UI.getCurrent().getPage()
                        .addStyleSheet("/style-removal-red.css");
            }
        });
        addStyle.setId("add-style");

        NativeButton removeStyle = new NativeButton("Remove Style", e -> {
            if (styleRegistration != null) {
                styleRegistration.remove();
                styleRegistration = null;
            }
        });
        removeStyle.setId("remove-style");

        // Multiple styles test
        NativeButton addStyle2 = new NativeButton("Add Style 2", e -> {
            if (styleRegistration2 == null) {
                styleRegistration2 = UI.getCurrent().getPage()
                        .addStyleSheet("/style-removal-green.css");
            }
        });
        addStyle2.setId("add-style-2");

        NativeButton removeStyle2 = new NativeButton("Remove Style 2", e -> {
            if (styleRegistration2 != null) {
                styleRegistration2.remove();
                styleRegistration2 = null;
            }
        });
        removeStyle2.setId("remove-style-2");

        add(testDiv);
        add(new Div(addStyle, removeStyle));
        add(new Div(addStyle2, removeStyle2));
    }
}
