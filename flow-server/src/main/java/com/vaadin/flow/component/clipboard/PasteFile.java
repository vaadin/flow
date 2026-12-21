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

import com.vaadin.flow.function.SerializableConsumer;

/**
 * A single file delivered to a {@link Clipboard#onFilePaste} listener through
 * {@link PasteFileHandler#perFile(SerializableConsumer)
 * PasteFileHandler.perFile} or the {@code onFile} step of a
 * {@link PasteFileHandler#batch() batch}. Carries the file's bytes plus the
 * metadata needed to render it ({@link #fileName()}, {@link #contentType()},
 * {@link #size()}) and the correlation needed to group it with the rest of the
 * paste it came from ({@link #pasteId()}, {@link #newPaste()},
 * {@link #totalFiles()}).
 * <p>
 * The {@link #pasteId() paste id} is the monotonic sequence number emitted by
 * the client paste-upload helper (see {@link Clipboard#PASTE_ID_HEADER}). All
 * files originating from the same paste gesture share one id; subsequent pastes
 * carry strictly larger ids. {@link #newPaste()} is {@code true} on the first
 * file of each paste to reach the listener. Every file the browser uploads is
 * delivered and pastes complete independently, even when their uploads
 * interleave in transit, so application code wanting a "show the latest paste
 * only" UI tracks the highest paste id seen and filters in its own callback.
 * <p>
 * {@link #fileName()} is supplied by the browser and is <em>not</em> sanitized;
 * treat it as untrusted and never use it directly as a filesystem path without
 * sanitizing it first.
 *
 * @param pasteId
 *            the paste sequence number this file belongs to
 * @param newPaste
 *            whether this is the first file of a new paste reaching the
 *            listener; subsequent files of the same paste arrive with
 *            {@code false}
 * @param totalFiles
 *            the total number of files the originating paste contained, as
 *            reported by the browser (see
 *            {@link Clipboard#PASTE_FILE_COUNT_HEADER})
 * @param fileName
 *            the original file name as reported by the browser
 * @param contentType
 *            the MIME type as reported by the browser, or {@code null} when the
 *            browser did not provide one
 * @param size
 *            the size of the uploaded body in bytes
 * @param bytes
 *            the uploaded body
 * @since 25.2
 */
public record PasteFile(long pasteId, boolean newPaste, int totalFiles,
        String fileName, @Nullable String contentType, long size,
        byte[] bytes) implements Serializable {
}
