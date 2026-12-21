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
 * Internal narrowing of {@link GeolocationResult} to the two states that the
 * client port resolves to: {@link GeolocationPosition} or
 * {@link GeolocationError}. Excludes the "waiting for first reading"
 * {@link GeolocationPending} state, which is only meaningful for an active
 * {@link GeolocationWatcher} signal.
 * <p>
 * Package-private; the public API exposes successes and errors as separate
 * consumers instead.
 */
sealed interface GeolocationOutcome extends GeolocationResult
        permits GeolocationPosition, GeolocationError {
}
