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
 * The context handed to a {@link PageTitleGenerator} when resolving a
 * navigation target title without an instance.
 * <p>
 * It exposes the navigation target class, the {@link RouteParameters} and
 * {@link QueryParameters} the target would be navigated to with, and the
 * {@link PageTitle#value()} declared on the route. That is everything an
 * instance-free title resolver needs to compute a meaningful title, either by
 * inspecting the parameters (for example to look up a domain object by an id)
 * or by treating {@link #value()} as a key to resolve (for example an i18n key
 * resolved by a single application-wide generator).
 *
 * @param navigationTarget
 *            the navigation target class the title is resolved for
 * @param routeParameters
 *            the route parameters the navigation target is resolved with;
 *            {@link RouteParameters#empty()} when no parameters are available
 *            (for example when resolving menu titles)
 * @param queryParameters
 *            the query parameters the navigation target is resolved with;
 *            {@link QueryParameters#empty()} when not available
 * @param value
 *            the {@link PageTitle#value()} declared on the route, or an empty
 *            string when none is declared
 * @author Vaadin Ltd
 * @since 25.2
 */
public record PageTitleContext(Class<? extends Component> navigationTarget,
        RouteParameters routeParameters, QueryParameters queryParameters,
        String value) implements Serializable {
}
