/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.wakelock;

import com.vaadin.flow.component.UI;

/**
 * Whether the browser can hold a screen wake lock in the current page context.
 * <p>
 * Held by {@link WakeLock#availabilitySignal()}. Reading the value does not
 * call the browser API — it reports whether the next {@link WakeLock#request()}
 * has any chance of succeeding.
 * <p>
 * Typical usage: hide a "keep screen on" toggle entirely when the value is
 * {@link #UNSUPPORTED} (no user action can change this), and otherwise offer it
 * and observe {@link WakeLock#activeSignal(UI)} for the actual state.
 *
 * @since 25.2
 */
public enum WakeLockAvailability {
    /**
     * The browser exposes the Screen Wake Lock API and the page is served from
     * a secure context, so {@link WakeLock#request()} has a chance of
     * succeeding. Whether the browser actually grants the lock still depends on
     * page visibility, battery state, and other transient conditions — observe
     * {@link WakeLock#activeSignal(UI)} for the actual outcome.
     */
    SUPPORTED,

    /**
     * The Screen Wake Lock API is not usable in the current page context — the
     * browser does not implement it, or the page is served over an insecure
     * connection (plain HTTP rather than HTTPS or {@code localhost}). No user
     * action can change this; applications should hide wake-lock-related
     * controls entirely instead of offering a button that would always fail.
     */
    UNSUPPORTED,

    /**
     * The browser has not yet reported a value. This is the seed value held
     * during the brief window between UI attach and the bootstrap response
     * being processed; in practice applications see it only as a transient
     * state.
     */
    UNKNOWN
}
