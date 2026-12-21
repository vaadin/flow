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
 * A reference to a route, consisting of the navigation target class and the
 * {@link RouteParameters} it should be resolved with. It identifies a route
 * regardless of whether the route has a logical parent.
 * <p>
 * It is returned by a {@link RouteParentResolver} to describe a logical parent
 * and is the element type of a resolved breadcrumb trail. The parameters are
 * part of the reference because a parent route typically inherits only a subset
 * of the child parameters (for example {@code orgs/:orgId} as the parent of
 * {@code orgs/:orgId/projects/:projectId}), and that subset is needed both to
 * resolve the parent's own title and to resolve its parent in turn.
 *
 * @param navigationTarget
 *            the navigation target class
 * @param routeParameters
 *            the route parameters to resolve the navigation target with
 * @author Vaadin Ltd
 * @since 25.2
 */
public record RouteReference(Class<? extends Component> navigationTarget,
        RouteParameters routeParameters) implements Serializable {
}
