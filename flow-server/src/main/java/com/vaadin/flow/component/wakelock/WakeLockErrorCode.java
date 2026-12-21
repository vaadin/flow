/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.wakelock;

/**
 * Reason a
 * {@link WakeLock#request(com.vaadin.flow.function.SerializableConsumer)
 * WakeLock.request(onError)} call failed.
 *
 * @since 25.2
 */
public enum WakeLockErrorCode {
    /**
     * The Screen Wake Lock API is unusable in this context — the browser does
     * not implement it, or the page is served over an insecure connection (not
     * HTTPS or {@code localhost}). This matches the
     * {@link WakeLockAvailability#UNSUPPORTED} availability hint, so you can
     * hide wake-lock controls up front rather than letting the request fail.
     */
    UNSUPPORTED,

    /**
     * The browser refused the request, usually because the tab is currently
     * hidden, a permissions policy blocks wake lock in this frame, or the
     * operating system's power-management settings prevent it.
     */
    NOT_ALLOWED,

    /**
     * The request failed for a reason that does not match a more specific code.
     * See {@link WakeLockError#message()} for the underlying browser message.
     */
    UNKNOWN
}
