/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.screenorientation;

import java.io.Serializable;

/**
 * Describes a failed screen-orientation lock request.
 * <p>
 * The client maps the browser failure to a typed
 * {@link ScreenOrientationLockErrorCode} before reporting it, so application
 * code can branch on {@link #errorCode()} with an exhaustive {@code switch}.
 * {@link #debugInfo()} carries the free-form browser description of the failure
 * — useful for log lines and bug reports, but the wording is not standardised
 * across browsers and must not be shown to end users as-is.
 *
 * @param errorCode
 *            the typed reason for the failure, never {@code null}
 * @param debugInfo
 *            a free-form description of the failure as reported by the browser,
 *            suitable for logging; never {@code null} but possibly empty
 * @since 25.2
 */
public record ScreenOrientationLockError(
        ScreenOrientationLockErrorCode errorCode,
        String debugInfo) implements Serializable {
}
