/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.fullscreen;

/**
 * The fullscreen state of the browser page, as reported by
 * {@link Fullscreen#stateSignal()}.
 * <p>
 * There are four observable states: the browser cannot go fullscreen at all
 * ({@link #UNSUPPORTED}), it can but the page is not currently fullscreen
 * ({@link #NOT_FULLSCREEN}), the page is fullscreen ({@link #FULLSCREEN}), and
 * an {@link #UNKNOWN} sentinel used before the browser has reported its first
 * value.
 *
 * @see Fullscreen#stateSignal()
 * @see Fullscreen#exit()
 * @since 25.2
 */
public enum FullscreenState {

    /**
     * The browser has not reported a value yet. This is only the signal's
     * initial value before the first client round-trip completes; in practice a
     * real value is in place before any application code runs, and the signal
     * never returns to {@code UNKNOWN} once it has a real value. Treat it as
     * "not known yet" if you ever observe it.
     */
    UNKNOWN,

    /**
     * The browser cannot go fullscreen — either it does not support fullscreen,
     * or the page is not permitted to enter it (for example when embedded in an
     * iframe without the required permission). A fullscreen request started via
     * {@link Fullscreen#onClick} fails in this state.
     */
    UNSUPPORTED,

    /**
     * The browser can go fullscreen and the page is currently not fullscreen.
     * This is the normal state before the user triggers a fullscreen request.
     */
    NOT_FULLSCREEN,

    /**
     * The page is currently displayed in fullscreen.
     */
    FULLSCREEN
}
