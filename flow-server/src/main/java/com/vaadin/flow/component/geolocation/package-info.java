/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
/**
 * Server-side access to the browser's Geolocation API for reading the user's
 * location.
 * <p>
 * {@link com.vaadin.flow.component.geolocation.Geolocation#getPosition(com.vaadin.flow.function.SerializableConsumer, com.vaadin.flow.function.SerializableConsumer)
 * Geolocation.getPosition(...)} reads the location once;
 * {@link com.vaadin.flow.component.geolocation.Geolocation#watchPosition(com.vaadin.flow.component.Component)
 * Geolocation.watchPosition(...)} returns a
 * {@link com.vaadin.flow.component.geolocation.GeolocationWatcher} that
 * delivers continuous updates (as a listener or a reactive signal) and stops
 * automatically when its owning component is detached.
 * {@link com.vaadin.flow.component.geolocation.Geolocation#availabilityHintSignal()}
 * gives a best-effort hint about whether permission has been granted, so you
 * can decide whether to prompt the user.
 * <p>
 * Geolocation requires a secure context (HTTPS or {@code localhost}) and
 * explicit user permission; the first request shows the browser's permission
 * prompt, and a denied or unavailable request reports a
 * {@link com.vaadin.flow.component.geolocation.GeolocationError}. Accuracy
 * varies by device, and fields such as altitude and speed may be absent when
 * the device cannot measure them.
 */
@NullMarked
package com.vaadin.flow.component.geolocation;

import org.jspecify.annotations.NullMarked;
