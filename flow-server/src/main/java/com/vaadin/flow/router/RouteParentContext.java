/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.router;

import java.io.Serializable;

import com.vaadin.flow.component.Component;

/**
 * The context handed to a {@link RouteParentResolver} when resolving the
 * logical parent of a route without an instance.
 * <p>
 * It exposes the navigation target class whose parent is being resolved and the
 * {@link RouteParameters} it is resolved with, which is everything an
 * instance-free parent resolver needs to compute the parent reference (for
 * example to carry over a subset of the parameters to the parent route).
 *
 * @param navigationTarget
 *            the navigation target class whose parent is resolved
 * @param routeParameters
 *            the route parameters the navigation target is resolved with;
 *            {@link RouteParameters#empty()} when no parameters are available
 * @author Vaadin Ltd
 * @since 25.2
 */
public record RouteParentContext(Class<? extends Component> navigationTarget,
        RouteParameters routeParameters) implements Serializable {
}
