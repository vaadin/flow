/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.navigate;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

@Route(value = "loading-indicator-navigation")
@PageTitle("Loading Indicator Navigation Tests")
public class LoadingIndicatorNavigationView extends Div {

    public static final String SLOW_NAVIGATE_BUTTON_ID = "slow-navigate-button";
    public static final String FAST_NAVIGATE_BUTTON_ID = "fast-navigate-button";
    public static final String SOURCE_LABEL_ID = "source-label";

    public LoadingIndicatorNavigationView() {
        Paragraph sourceLabel = new Paragraph("Source view");
        sourceLabel.setId(SOURCE_LABEL_ID);
        add(sourceLabel);

        // Button that does server-side slow work before navigating
        NativeButton slowNavigateButton = new NativeButton(
                "Navigate to slow view", event -> {
                    UI.getCurrent().navigate(
                            LoadingIndicatorNavigationSlowTargetView.class);
                });
        slowNavigateButton.setId(SLOW_NAVIGATE_BUTTON_ID);
        add(slowNavigateButton);

        // Fast navigation button (no delay) for baseline testing
        NativeButton fastNavigateButton = new NativeButton(
                "Navigate to fast view", event -> UI.getCurrent().navigate(
                        LoadingIndicatorNavigationFastTargetView.class));
        fastNavigateButton.setId(FAST_NAVIGATE_BUTTON_ID);
        add(fastNavigateButton);
    }
}
