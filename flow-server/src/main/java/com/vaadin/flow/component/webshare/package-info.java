/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
/**
 * Server-side access to the browser's Web Share API, which opens the device's
 * native share sheet so the user can send a title, text, and/or URL to another
 * app.
 * <p>
 * Use
 * {@link com.vaadin.flow.component.webshare.WebShare#onClick(com.vaadin.flow.component.Component)
 * WebShare.onClick(component)} to share when a component is clicked, building
 * the payload with {@link com.vaadin.flow.component.webshare.ShareContent}, and
 * {@link com.vaadin.flow.component.webshare.WebShare#supportSignal()} to check
 * whether sharing is available before showing a share button.
 * <p>
 * Sharing goes through {@code onClick} rather than an ordinary server-side
 * click listener because the browser only opens the share sheet while it is
 * handling a genuine user gesture, which is no longer valid by the time a
 * server round trip completes. The Web Share API also requires a secure context
 * (HTTPS or {@code localhost}) and is not available on every desktop browser.
 */
@NullMarked
package com.vaadin.flow.component.webshare;

import org.jspecify.annotations.NullMarked;
