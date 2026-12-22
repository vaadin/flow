/*
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */

/**
 * Returns whether the current browser exposes the Web Share API
 * (`navigator.share`). Used by the bootstrap path to seed the server-side
 * support signal without waiting for a DOM event.
 */
export function isShareSupported(): boolean {
  return typeof navigator.share === 'function';
}
