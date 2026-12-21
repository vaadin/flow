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

import org.jspecify.annotations.NullMarked;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.Lookup;

/**
 * <b>Framework internal.</b> Factory SPI that produces
 * {@link GeolocationClient} instances per {@link UI}, resolved via
 * {@link Lookup} the first time {@link Geolocation} is used for a UI. When a
 * factory is registered the resulting client replaces the built-in
 * browser-backed client for every {@code UI} in the application; when none is,
 * {@code Geolocation} uses the browser-backed client.
 * <p>
 * Used by external browserless test drivers to swap the production wire client
 * for an in-memory driver in environments where package-private cross-JAR
 * access is unreliable (split-classloader topologies such as Quarkus).
 * Application code does not reference this interface directly. May be renamed
 * or removed in a future release.
 *
 * @since 25.2
 */
@NullMarked
public interface GeolocationClientFactory extends Serializable {

    /**
     * Creates a {@link GeolocationClient} for the given UI. Called once per UI,
     * the first time a {@link Geolocation} entry point is invoked for that UI.
     *
     * @param ui
     *            the UI for which the client is created
     * @return a client that will receive every {@code Geolocation} call for
     *         that UI; never null
     */
    GeolocationClient create(UI ui);
}
