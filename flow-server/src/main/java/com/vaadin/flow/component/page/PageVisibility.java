/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.page;

/**
 * The visibility state of the browser page, as reported by
 * {@link Page#pageVisibilitySignal()}.
 * <p>
 * Distinguishes three observable states — the page is visible and focused
 * ({@link #VISIBLE}), visible but not focused ({@link #VISIBLE_NOT_FOCUSED}),
 * and hidden ({@link #HIDDEN}) — plus an {@link #UNKNOWN} sentinel used before
 * the browser has reported its first value. Use it to pause work the user
 * cannot see, such as polling or animations:
 *
 * <pre>{@code
 * Page page = UI.getCurrent().getPage();
 * Signal.effect(this, () -> {
 *     if (page.pageVisibilitySignal().get() == PageVisibility.HIDDEN) {
 *         pausePolling();
 *     } else {
 *         resumePolling();
 *     }
 * });
 * }</pre>
 *
 * @see Page#pageVisibilitySignal()
 * @since 25.2
 */
public enum PageVisibility {

    /**
     * The browser has not reported a value yet. This is only the signal's
     * initial value before the first client round-trip completes; in practice a
     * real value is in place before any application code runs, and the signal
     * never returns to {@code UNKNOWN} once it has a real value. Treat it as
     * "not known yet" if you ever observe it.
     */
    UNKNOWN,

    /**
     * The page is visible and currently has focus — the user is looking at this
     * tab and it is the active window.
     */
    VISIBLE,

    /**
     * The page is visible but does not have focus, for example when it sits
     * behind another window or the user is interacting with a different
     * application.
     */
    VISIBLE_NOT_FOCUSED,

    /**
     * The page is not visible, for example when its browser tab is in the
     * background or the window is minimized.
     */
    HIDDEN
}
