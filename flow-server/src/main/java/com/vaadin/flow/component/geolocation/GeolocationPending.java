/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.geolocation;

/**
 * The initial state of a newly started watch session, held by
 * {@link GeolocationWatcher#positionSignal()} until the browser reports its
 * first position or error. One-shot {@link Geolocation#getPosition} callers
 * never observe this value.
 *
 * @since 25.2
 */
public record GeolocationPending() implements GeolocationResult {
}
