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

/**
 * Fired by the {@code onStart} step of a {@link PasteFileHandler#batch()} once
 * per paste, immediately before the paste's first {@link PasteFile} is
 * delivered. Carries the paste correlation token and the total file count the
 * browser declared (so a UI can show "0 / N" before any file has arrived).
 * <p>
 * {@code onStart} fires exactly once per paste. Pastes are tracked
 * independently, so a late upload from an earlier paste arrives against that
 * paste's already-started batch and does not regenerate a start event.
 *
 * @param pasteId
 *            the paste sequence number; matches the {@link PasteFile#pasteId()}
 *            of the files about to be delivered
 * @param totalFiles
 *            the number of files the browser said the paste contains
 * @since 25.2
 */
public record PasteStart(long pasteId, int totalFiles) implements Serializable {
}
