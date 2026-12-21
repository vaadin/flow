/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.screenorientation;

/**
 * Typed reasons why a screen-orientation lock request can fail.
 * <p>
 * Returned by {@link ScreenOrientationLockError#errorCode()}. The client maps
 * the browser failure to one of these constants before reporting it to the
 * server, so application code can branch with an exhaustive {@code switch}
 * instead of inspecting browser-specific error strings.
 * 
 * @since 25.2
 */
public enum ScreenOrientationLockErrorCode {
    /**
     * The browser does not implement the Screen Orientation API, or does not
     * allow locking on this device (for example a desktop that has no physical
     * orientation to lock to).
     */
    NOT_SUPPORTED,

    /**
     * A security requirement blocked the request: the document is hidden, or
     * orientation locking is forbidden by permissions policy or a sandboxed
     * {@code <iframe>} that omits the {@code allow-orientation-lock} keyword.
     * Note this is distinct from the common fullscreen requirement — a lock
     * attempted outside fullscreen typically fails with {@link #NOT_SUPPORTED}
     * rather than this code.
     */
    SECURITY,

    /**
     * A newer lock or unlock call superseded this request before the browser
     * resolved it.
     */
    ABORT,

    /**
     * The request failed for a reason that does not match a more specific code.
     * See {@link ScreenOrientationLockError#debugInfo()} for the underlying
     * browser message.
     */
    UNKNOWN;
}
