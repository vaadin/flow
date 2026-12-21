/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.clipboard;

import java.io.Serializable;

import org.jspecify.annotations.Nullable;

/**
 * Textual clipboard contents delivered to {@link ClipboardBinding#read}'s
 * payload handler. Either field may be {@code null} if the corresponding MIME
 * type was not present on the clipboard item.
 *
 * @param text
 *            {@code text/plain} contents, or {@code null} if not present
 * @param html
 *            {@code text/html} contents, or {@code null} if not present
 * @since 25.2
 */
public record ClipboardPayload(@Nullable String text,
        @Nullable String html) implements Serializable {
}
