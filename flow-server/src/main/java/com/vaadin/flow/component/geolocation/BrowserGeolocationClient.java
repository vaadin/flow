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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.DomListenerRegistration;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.shared.Registration;

/**
 * {@link GeolocationClient} implementation backed by the real browser
 * Geolocation API via {@code window.Vaadin.Flow.geolocation} and DOM events.
 * This is the default implementation used when no
 * {@link GeolocationClientFactory} is registered through
 * {@link com.vaadin.flow.di.Lookup Lookup}.
 * <p>
 * <b>Framework internal.</b> Application code does not reference this class
 * directly.
 */
@NullMarked
final class BrowserGeolocationClient implements GeolocationClient {

    private static final Logger LOGGER = LoggerFactory
            .getLogger(BrowserGeolocationClient.class);

    private record GetResult(@Nullable GeolocationPosition position,
            @Nullable GeolocationError error,
            @Nullable String availability) implements Serializable {
    }

    private record AvailabilityDetail(
            @Nullable String availability) implements Serializable {
    }

    private final UI ui;
    private final List<SerializableConsumer<GeolocationAvailability>> availabilityListeners = new ArrayList<>();
    private final DomListenerRegistration availabilityChangeRegistration;
    private GeolocationAvailability currentAvailability;
    private boolean closed;

    BrowserGeolocationClient(UI ui, GeolocationAvailability seed) {
        this.ui = ui;
        this.currentAvailability = seed;
        availabilityChangeRegistration = ui.getElement()
                .addEventListener("vaadin-geolocation-availability-change",
                        e -> updateAvailability(
                                e.getEventDetail(AvailabilityDetail.class)
                                        .availability()))
                .addEventDetail().allowInert();
    }

    @Override
    public CompletableFuture<GeolocationOutcome> get(
            GeolocationOptions options) {
        CompletableFuture<GeolocationOutcome> future = new CompletableFuture<>();
        ui.getElement()
                .executeJs("return window.Vaadin.Flow.geolocation.get($0)",
                        options)
                .then(GetResult.class, result -> {
                    updateAvailability(result.availability());
                    if (result.position() != null) {
                        future.complete(result.position());
                    } else if (result.error() != null) {
                        future.complete(result.error());
                    } else {
                        future.completeExceptionally(new IllegalStateException(
                                "Geolocation get() returned neither position nor error"));
                    }
                }, err -> future.completeExceptionally(new RuntimeException(
                        "Client-side geolocation.get failed: " + err)));
        return future;
    }

    @Override
    public WatchHandle startWatch(Component owner, GeolocationOptions options,
            SerializableConsumer<GeolocationResult> onUpdate) {
        return new BrowserWatchHandle(owner, options, onUpdate);
    }

    @Override
    public Registration subscribeAvailability(
            SerializableConsumer<GeolocationAvailability> onChange) {
        availabilityListeners.add(onChange);
        return () -> availabilityListeners.remove(onChange);
    }

    @Override
    public GeolocationAvailability currentAvailability() {
        return currentAvailability;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        availabilityChangeRegistration.remove();
        availabilityListeners.clear();
    }

    private void updateAvailability(@Nullable String value) {
        if (value == null) {
            return;
        }
        GeolocationAvailability next;
        try {
            next = GeolocationAvailability.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return;
        }
        if (next == currentAvailability) {
            return;
        }
        currentAvailability = next;
        for (SerializableConsumer<GeolocationAvailability> listener : new ArrayList<>(
                availabilityListeners)) {
            listener.accept(next);
        }
    }

    private final class BrowserWatchHandle implements WatchHandle {

        private final String watchKey = UUID.randomUUID().toString();
        private final Component owner;
        private @Nullable DomListenerRegistration positionListener;
        private @Nullable DomListenerRegistration errorListener;
        private boolean active = true;

        BrowserWatchHandle(Component owner, GeolocationOptions options,
                SerializableConsumer<GeolocationResult> onUpdate) {
            this.owner = owner;
            Element el = owner.getElement();
            positionListener = el
                    .addEventListener("vaadin-geolocation-position",
                            e -> onUpdate.accept(e
                                    .getEventDetail(GeolocationPosition.class)))
                    .addEventDetail().allowInert();
            errorListener = el
                    .addEventListener("vaadin-geolocation-error",
                            e -> onUpdate.accept(
                                    e.getEventDetail(GeolocationError.class)))
                    .addEventDetail().allowInert();
            el.executeJs("window.Vaadin.Flow.geolocation.watch(this, $0, $1)",
                    options, watchKey).then(ignored -> {
                    }, err -> {
                        LOGGER.debug("Client-side geolocation.watch failed: {}",
                                err);
                        onUpdate.accept(new GeolocationError(
                                GeolocationErrorCode.UNKNOWN.code(),
                                "Client-side geolocation bridge failure"));
                    });
        }

        @Override
        public void stop() {
            if (!active) {
                return;
            }
            active = false;
            if (positionListener != null) {
                positionListener.remove();
                positionListener = null;
            }
            if (errorListener != null) {
                errorListener.remove();
                errorListener = null;
            }
            ui.getPage()
                    .executeJs("window.Vaadin.Flow.geolocation.clearWatch($0)",
                            watchKey)
                    .then(ignored -> {
                    }, err -> LOGGER.debug(
                            "Client-side geolocation.clearWatch failed: {}",
                            err));
        }

        @Override
        public boolean isActive() {
            return active;
        }
    }
}
