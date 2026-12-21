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
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.RouterLink;

@Route(value = "com.vaadin.flow.uitest.ui.routerstate.RouterStateAView", layout = RouterStateLayout.class)
public class RouterStateAView extends Div {

    public static final String LINK_TO_B = "router-state-link-b";
    public static final String LINK_TO_B_WITH_ID = "router-state-link-b-id";

    public RouterStateAView() {
        add(new H2("View A"));

        RouterLink linkB = new RouterLink("Go to B", RouterStateBView.class);
        linkB.setId(LINK_TO_B);

        RouterLink linkBId = new RouterLink("Go to B/42",
                RouterStateBView.class, new RouteParameters("id", "42"));
        linkBId.setId(LINK_TO_B_WITH_ID);

        add(linkB, new Div(), linkBId);
    }
}
