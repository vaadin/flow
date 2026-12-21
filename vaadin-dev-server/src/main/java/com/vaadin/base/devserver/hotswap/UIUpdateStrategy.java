/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.base.devserver.hotswap;

/**
 * Strategy for updating the UI after a hotswap event.
 * <p>
 * This enum defines how the browser UI should respond when classes or resources
 * are hot-swapped during development. The strategy determines whether a partial
 * refresh or a full page reload is needed.
 * <p>
 * Note that {@link #RELOAD} has higher priority than {@link #REFRESH}. Once a
 * RELOAD strategy is set, it cannot be downgraded to REFRESH.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 25.0
 */
public enum UIUpdateStrategy {
    /**
     * Performs a partial UI refresh without reloading the entire page.
     * <p>
     * This strategy attempts to update only the affected UI components,
     * preserving the current application state and providing a faster update
     * experience during development.
     */
    REFRESH,

    /**
     * Performs a full browser page reload.
     * <p>
     * This strategy forces the browser to reload the entire page, which is
     * necessary when changes cannot be applied through a partial refresh (e.g.,
     * structural changes, route modifications, or critical component updates).
     * <p>
     * This strategy has higher priority than {@link #REFRESH} and cannot be
     * downgraded once set.
     */
    RELOAD
}
