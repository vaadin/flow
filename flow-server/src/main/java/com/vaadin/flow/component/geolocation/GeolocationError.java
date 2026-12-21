/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.geolocation;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A failed location reading: the request did not produce a
 * {@link GeolocationPosition}.
 * <p>
 * Delivered to the error consumer of
 * {@link Geolocation#getPosition(com.vaadin.flow.function.SerializableConsumer, com.vaadin.flow.function.SerializableConsumer)}
 * and held by the {@link GeolocationWatcher#positionSignal()} signal. Typical
 * application code switches on {@link #errorCode()} to react to the specific
 * reason:
 *
 * <pre>
 * Geolocation.getPosition(pos -&gt; showOnMap(pos), err -&gt; {
 *     switch (err.errorCode()) {
 *     case PERMISSION_DENIED -&gt;
 *         showExplanation("Location is blocked for this site.");
 *     case POSITION_UNAVAILABLE -&gt;
 *         showRetry("Could not determine your location.");
 *     case TIMEOUT -&gt; showRetry("Location request took too long.");
 *     case UNKNOWN -&gt; showGenericError();
 *     }
 * });
 * </pre>
 *
 * The raw numeric {@link #code()} is also exposed for logging and for safe
 * handling of future browser codes that the enum does not yet know about.
 *
 * @param code
 *            the raw numeric error code as reported by the browser.
 *            Applications should usually call {@link #errorCode()} instead of
 *            comparing this directly
 * @param debugInfo
 *            a free-form description of the failure as reported by the browser.
 *            Useful for log lines and bug reports — the wording is not
 *            standardised across browsers and must not be shown to end users
 *            as-is
 * @since 25.2
 */
public record GeolocationError(int code,
        @JsonProperty("message") String debugInfo)
        implements
            GeolocationOutcome {

    /**
     * Returns the error reason as a typed enum suitable for exhaustive
     * {@code switch}. Returns {@link GeolocationErrorCode#UNKNOWN} if the
     * browser reports a numeric code this version of Flow does not recognise.
     *
     * @return the matching {@link GeolocationErrorCode}, or
     *         {@link GeolocationErrorCode#UNKNOWN} when the raw {@link #code()}
     *         is not one of the known values
     */
    public GeolocationErrorCode errorCode() {
        return GeolocationErrorCode.fromCode(code);
    }
}
