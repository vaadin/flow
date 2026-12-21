/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.fullscreen;

import java.io.Serializable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;

/**
 * Per-UI holder for the fullscreen state signal, the DOM listener that tracks
 * browser fullscreen changes, and the executeJs call that exits fullscreen.
 * Created lazily on first access via {@link Fullscreen} and attached to the UI
 * through {@link com.vaadin.flow.component.ComponentUtil ComponentUtil} data.
 */
final class FullscreenSupport implements Serializable {

    private static final Logger LOGGER = LoggerFactory
            .getLogger(FullscreenSupport.class);

    private final UI ui;
    private final ValueSignal<FullscreenState> state = new ValueSignal<>(
            FullscreenState.UNKNOWN);
    private final Signal<FullscreenState> stateReadOnly = state.asReadonly();

    FullscreenSupport(UI ui) {
        this.ui = ui;
        ui.getElement()
                .addEventListener("vaadin-fullscreen-change",
                        e -> setStateFromClient(e.getEventDetail(String.class)))
                .addEventDetail().allowInert();
    }

    Signal<FullscreenState> stateSignal() {
        return stateReadOnly;
    }

    void exit() {
        ui.getPage()
                .executeJs("window.Vaadin.Flow.fullscreen.exitFullscreen()");
    }

    void setStateFromClient(String value) {
        if (value == null) {
            return;
        }
        try {
            state.set(FullscreenState.valueOf(value));
        } catch (IllegalArgumentException e) {
            LOGGER.debug("Unknown fullscreen state value from client: {}",
                    value);
        }
    }
}
