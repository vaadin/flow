/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import java.util.stream.Collectors;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.internal.menu.MenuRegistry;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteConfiguration;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.RouteParent;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

/**
 * Renders a breadcrumb trail built from the instance-free route hierarchy
 * ({@link RouteParent} + {@link RouteConfiguration#getRouteHierarchy}), with
 * the title of each entry resolved without instantiating the ancestor route.
 */
@Route(value = "com.vaadin.flow.uitest.ui.RouteHierarchyView", layout = ViewTestLayout.class)
@RouteParent(RouteHierarchyParentView.class)
@PageTitle("Order details")
public class RouteHierarchyView extends AbstractDivView {

    @Override
    protected void onShow() {
        removeAll();
        String breadcrumb = RouteConfiguration.forApplicationScope()
                .getRouteHierarchy(
                        RouteHierarchyView.class, RouteParameters.empty())
                .stream()
                .map(reference -> MenuRegistry.getTitle(
                        reference.navigationTarget(),
                        reference.routeParameters()))
                .collect(Collectors.joining(" / "));

        Div div = new Div();
        div.setId("breadcrumb");
        div.setText(breadcrumb);
        add(div);
    }
}
