/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.routerstate;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.RouterLink;

@Route(value = "com.vaadin.flow.uitest.ui.routerstate.RouterStateBView/:id?", layout = RouterStateLayout.class)
public class RouterStateBView extends Div {

    public static final String LINK_TO_A = "router-state-link-a";
    public static final String SET_LOCALE_BUTTON = "router-state-set-locale";

    public RouterStateBView() {
        add(new H2("View B"));

        RouterLink linkA = new RouterLink("Go to A", RouterStateAView.class);
        linkA.setId(LINK_TO_A);

        // Self-navigation to a different :id parameter — verifies that the
        // signal updates also for navigations within the same view class.
        RouterLink linkSelf99 = new RouterLink("Go to B/99",
                RouterStateBView.class, new RouteParameters("id", "99"));
        linkSelf99.setId("router-state-link-b-id-99");

        // Programmatic locale change as an unrelated UI mutation — verifies
        // that the router signal does NOT fire on non-navigation changes.
        NativeButton setLocale = new NativeButton("Change UI locale",
                e -> e.getSource().getUI().ifPresent(
                        ui -> ui.setLocale(java.util.Locale.GERMAN)));
        setLocale.setId(SET_LOCALE_BUTTON);

        add(linkA, new Div(), linkSelf99, new Div(), setLocale);
    }
}
