/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
/**
 * Server-side access to the browser's clipboard — both writing (copy) and
 * reading (paste).
 * <p>
 * Use
 * {@link com.vaadin.flow.component.clipboard.Clipboard#onClick(com.vaadin.flow.component.Component)
 * Clipboard.onClick(component)} to copy text, an image, or custom content to
 * the clipboard when a component is clicked. Use
 * {@link com.vaadin.flow.component.clipboard.Clipboard#onPaste(com.vaadin.flow.component.Component, com.vaadin.flow.function.SerializableConsumer)
 * Clipboard.onPaste(...)} to react to text the user pastes onto a component,
 * and {@code Clipboard.onFilePaste(...)} to receive pasted files.
 * <p>
 * Copying goes through {@code onClick} rather than an ordinary server-side
 * click listener because the browser only grants clipboard write access while
 * it is handling a genuine user gesture, which is no longer valid by the time a
 * server round trip completes. Clipboard access also requires a secure context
 * (HTTPS or {@code localhost}).
 */
@NullMarked
package com.vaadin.flow.component.clipboard;

import org.jspecify.annotations.NullMarked;
