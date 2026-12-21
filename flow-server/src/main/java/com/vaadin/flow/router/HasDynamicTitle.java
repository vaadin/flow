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

/**
 * Allows to resolve navigation target title dynamically at runtime, based on
 * the live state of the navigation target instance.
 * <p>
 * NOTE: It is not legal for a class to both implement {@link HasDynamicTitle}
 * and have a {@link PageTitle} annotation.
 * <p>
 * Since this is resolved from the navigation target instance, it can only
 * produce a title for a route that is actually shown. To resolve a title
 * <em>without</em> an instance &mdash; for example for routes that are not
 * shown, such as the entries of a breadcrumb trail or a menu &mdash; use the
 * instance-free counterpart {@link DynamicPageTitle} together with a
 * {@link PageTitleGenerator}.
 *
 * @author Vaadin Ltd
 * @since 1.0.
 */
@FunctionalInterface
public interface HasDynamicTitle extends Serializable {

    /**
     * Gets the title of this navigation target.
     *
     * @return the title of this navigation target
     */
    String getPageTitle();
}
