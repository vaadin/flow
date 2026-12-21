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
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.ClearAndReplaceChildrenView", layout = ViewTestLayout.class)
public class ClearAndReplaceChildrenView extends AbstractDivView {

    private final Div content = new Div();

    public ClearAndReplaceChildrenView() {
        Div scroller = new Div(content);
        scroller.setId("scroller");
        scroller.getStyle().set("height", "200px").set("overflow", "auto");

        fillContent();

        add(createButton("Replace content", "replace", event -> fillContent()),
                scroller);
    }

    private void fillContent() {
        content.removeAll();

        Div rows = new Div();
        for (int i = 1; i <= 100; i++) {
            Div row = new Div("Row " + i);
            row.getStyle().set("height", "30px");
            rows.add(row);
        }
        content.add(rows);
    }
}
