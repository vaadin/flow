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
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.signals.local.ValueSignal;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

/**
 * Test view for end-to-end verification of ClassList.bind. Binds a highlight
 * class to a boolean signal and provides a toggle button to flip the signal.
 */
@Route(value = "com.vaadin.flow.uitest.ui.ClassListBindView", layout = ViewTestLayout.class)
public class ClassListBindView extends Div {

    private final ValueSignal<Boolean> highlight = new ValueSignal<>(false);

    public ClassListBindView() {
        setId("classlist-bind-view");

        // Add a <style> so we can verify visual styling via computed CSS
        Element style = new Element("style");
        style.setText(".highlight{color: rgb(255, 0, 0);}");
        getElement().appendChild(style);

        Div target = new Div();
        target.setId("target");
        target.setText("Highlight me");
        // Bind the class presence to the signal
        target.getElement().getClassList().bind("highlight", highlight);

        NativeButton toggle = new NativeButton("Toggle highlight", event -> {
            Boolean current = highlight.peek();
            highlight.set(current == null ? Boolean.TRUE : !current);
        });
        toggle.setId("toggle");

        add(target, toggle);
    }
}
