/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.StylesheetLiveReloadView", layout = ViewTestLayout.class)
@StyleSheet("context://css/view/view.css")
@StyleSheet("context://css/view/for-deletion.css")
@StyleSheet("context://frontend/addon.css")
public class StylesheetLiveReloadView extends AbstractLiveReloadView {

    public StylesheetLiveReloadView() {
        add(makeDiv("appshell-style", "css/styles.css"));
        add(makeDiv("appshell-imported", "css/imported.css"));
        add(makeDiv("appshell-nested-imported",
                "css/nested/nested-imported.css"));
        add(makeDiv("appshell-image", "css/images/gobo.png"));
        add(makeDiv("view-style", "css/view/view.css"));
        add(makeDiv("view-imported", "css/view/imported.css"));
        add(makeDiv("view-nested-imported",
                "css/view/nested/nested-imported.css"));
        add(makeDiv("view-image", "css/images/viking.png"));
        add(makeDivForDelete());
        add(makeDiv("addon-style", "frontend/addon.css"));
    }

    private Div makeDiv(String id, String resourceFilePath) {
        Div div = new Div();
        div.setId(id);
        div.setText("Style defined in " + resourceFilePath);
        div.addClassName(id);
        div.getElement().setAttribute("test-resource-file-path",
                resourceFilePath);
        return div;
    }

    private Div makeDivForDelete() {
        Div div = new Div();
        div.setId("view-style-deleted");
        div.setText("Style defined in css/view/for-deletion.css (delete test)");
        div.addClassName("view-style-deleted");
        div.getElement().setAttribute("test-resource-file-path",
                "css/view/for-deletion.css");
        return div;
    }
}
