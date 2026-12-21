/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.hilla;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Set;

import org.jspecify.annotations.NullMarked;

/**
 * A container for utility methods related with Hilla file-based router.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 24.4
 */
@NullMarked
public interface FileRouterRequestUtil {

    /**
     * Checks if the request corresponds to a Hilla route and, if so, applies
     * the corresponding access control.
     *
     * @param request
     *            the HTTP request to check
     * @return {@code true} if the request is allowed, {@code false} otherwise
     * @deprecated use {@link #isAnonymousRoute(HttpServletRequest)} to match
     *             requests to anonymous routes
     */
    @Deprecated(since = "25.0", forRemoval = true)
    boolean isRouteAllowed(HttpServletRequest request);

    /**
     * Checks if the given request goes to a route that allows anonymous access.
     *
     * @param request
     *            the HTTP request to check
     * @return {@code true} if the request is targeting a route that allows
     *         anonymous access, {@code false} otherwise
     * @since 25.0
     */
    boolean isAnonymousRoute(HttpServletRequest request);

    /**
     * Checks if the given request goes to a route that requires authentication.
     *
     * @param request
     *            the HTTP request to check
     * @return {@code true} if the request is targeting a route that requires
     *         authentication, {@code false} otherwise
     * @since 25.0
     */
    boolean isSecuredRoute(HttpServletRequest request);

    /**
     * Gets the set of authorities that are allowed to access the given request.
     *
     * @param request
     *            the HTTP request to check
     * @return the set of authorities that are allowed to access the given
     *         request, or an empty set if no authority is required
     * @since 25.0
     */
    Set<String> getAllowedAuthorities(HttpServletRequest request);
}
