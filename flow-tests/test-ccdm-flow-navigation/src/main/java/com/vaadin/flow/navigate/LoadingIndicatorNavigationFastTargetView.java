/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.navigate;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.NativeLabel;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

@Route(value = "loading-indicator-navigation-fast-target")
@PageTitle("Loading Indicator Navigation Fast Target")
public class LoadingIndicatorNavigationFastTargetView extends Div {

    public static final String TARGET_LABEL_ID = "target-label";
    public static final String DATA_LABEL_ID = "data-label";

    private final NativeLabel dataLabel;

    public LoadingIndicatorNavigationFastTargetView() {
        final NativeLabel label = new NativeLabel(
                "Navigation fast target reached");
        label.setId(TARGET_LABEL_ID);
        add(label);

        add(" ");

        dataLabel = new NativeLabel("data loaded");
        label.setId(DATA_LABEL_ID);
        // Skip adding now - to be added later in the `loadData()` method

        final NativeButton loadData = new NativeButton("Auto-load data");
        loadData.addClickListener(event -> loadData());
        add(loadData);
        add(" ");

        // Simulate a follow-up data request
        loadData.getElement().callJsFunction("click");
    }

    public void loadData() {
        add(dataLabel);
    }
}
