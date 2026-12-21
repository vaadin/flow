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

import com.vaadin.flow.component.Component;
import com.vaadin.flow.function.SerializableConsumer;

/**
 * Configuration for
 * {@link Clipboard#onPaste(Component, PasteOptions, SerializableConsumer)
 * Clipboard.onPaste}.
 *
 * @param includeInputFieldPastes
 *            whether to forward pastes whose composed path crosses an editable
 *            target ({@code <input>}, {@code <textarea>}, or an element with
 *            {@code contenteditable}). The {@link #defaults()} factory sets
 *            this to {@code false} &mdash; pastes into a focused form field,
 *            including a focused field inside a Vaadin web component's shadow
 *            DOM, are skipped &mdash; which is typically what page-wide
 *            listeners want. The {@link #includingInputFields()} factory sets
 *            this to {@code true}, so the listener observes every paste
 *            regardless of focus; this is also the default when no options are
 *            passed to
 *            {@link Clipboard#onPaste(Component, SerializableConsumer)}.
 * @since 25.2
 */
public record PasteOptions(
        boolean includeInputFieldPastes) implements Serializable {

    /**
     * Returns the default options: editable-target pastes are skipped.
     *
     * @return default options, equivalent to {@code new PasteOptions(false)}
     */
    public static PasteOptions defaults() {
        return new PasteOptions(false);
    }

    /**
     * @return options that also forward pastes targeting input fields, text
     *         areas, and {@code contenteditable} elements; equivalent to
     *         {@code new PasteOptions(true)}.
     */
    public static PasteOptions includingInputFields() {
        return new PasteOptions(true);
    }
}
