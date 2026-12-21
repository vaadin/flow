/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.geolocation;

import java.time.Instant;

/**
 * A successful location reading: the coordinates the browser reported and the
 * moment in time they were taken.
 * <p>
 * Delivered to the success consumer of
 * {@link Geolocation#getPosition(com.vaadin.flow.function.SerializableConsumer, com.vaadin.flow.function.SerializableConsumer)}
 * and held by the {@link GeolocationWatcher#positionSignal()} signal.
 *
 * @param coords
 *            the latitude/longitude and related fields; see
 *            {@link GeolocationCoordinates}
 * @param timestamp
 *            the moment the reading was taken, as milliseconds since the Unix
 *            epoch (1970-01-01T00:00:00Z). Use {@link #timestampAsInstant()}
 *            for an {@link Instant}
 * @since 25.2
 */
public record GeolocationPosition(GeolocationCoordinates coords,
        long timestamp) implements GeolocationOutcome {

    /**
     * Returns the reading's timestamp as an {@link Instant}.
     *
     * @return the timestamp as an Instant
     */
    public Instant timestampAsInstant() {
        return Instant.ofEpochMilli(timestamp);
    }
}
