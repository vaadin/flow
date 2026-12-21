/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.geolocation;

import java.io.Serializable;

/**
 * The value held by {@link GeolocationWatcher#positionSignal()} — a successful
 * reading, an error, or the initial "waiting for first reading" state. Always
 * exactly one of:
 * <ul>
 * <li>{@link GeolocationPending} — initial state, before the browser has
 * reported anything.</li>
 * <li>{@link GeolocationPosition} — a successful reading.</li>
 * <li>{@link GeolocationError} — the browser reported an error.</li>
 * </ul>
 * The sealed hierarchy supports exhaustive pattern matching:
 *
 * <pre>
 * switch (watcher.positionSignal().get()) {
 * case GeolocationPending p -&gt; showSpinner();
 * case GeolocationPosition pos -&gt; map.setCenter(pos.coords());
 * case GeolocationError err -&gt; showError(err.errorCode());
 * }
 * </pre>
 *
 * @since 25.2
 */
public sealed interface GeolocationResult extends Serializable
        permits GeolocationOutcome, GeolocationPending {
}
