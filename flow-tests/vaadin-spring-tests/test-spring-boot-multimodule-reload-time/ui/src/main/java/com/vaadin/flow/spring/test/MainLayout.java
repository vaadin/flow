/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.test;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Footer;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Header;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.router.RouterLink;

public class MainLayout extends Div
        implements RouterLayout, AfterNavigationObserver {

    private final H2 viewTitle = new H2();
    private final Div drawer = new Div();
    private final Div content = new Div();

    public MainLayout() {
        getStyle().set("display", "flex").set("flex-direction", "column");

        NativeButton toggle = new NativeButton("☰",
                e -> drawer.setVisible(!drawer.isVisible()));

        Header navbar = new Header(toggle, viewTitle);
        navbar.getStyle().set("display", "flex").set("gap", "0.5rem");

        H1 appName = new H1("My Spring App");
        Div nav = new Div();
        nav.getStyle().set("display", "flex").set("flex-direction", "column");
        UI.getCurrent().getInternals().getRouter().getRegistry()
                .getRegisteredRoutes()
                .forEach(route -> nav.add(new RouterLink(route.getTemplate(),
                        route.getNavigationTarget())));

        drawer.add(new Header(appName), nav, new Footer());
        drawer.getStyle().set("display", "flex").set("flex-direction",
                "column");

        Div body = new Div(drawer, content);
        body.getStyle().set("display", "flex").set("flex", "1");

        add(navbar, body);
    }

    @Override
    public void showRouterLayoutContent(HasElement contentElement) {
        content.removeAll();
        if (contentElement != null) {
            content.getElement().appendChild(contentElement.getElement());
        }
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        viewTitle.setText(getCurrentPageTitle());
    }

    private String getCurrentPageTitle() {
        Component current = currentContent();
        if (current == null) {
            return "";
        }
        PageTitle title = current.getClass().getAnnotation(PageTitle.class);
        return title == null ? "" : title.value();
    }

    private Component currentContent() {
        return content.getChildren().findFirst().orElse(null);
    }
}
