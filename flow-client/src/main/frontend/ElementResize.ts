/*
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */

/**
 * Size data passed to the observe() callback. Field names match the Java
 * Size record so the value can be Jackson-deserialised on the server when
 * forwarded through a trigger-framework input.
 */
interface Size {
  width: number;
  height: number;
}

const $wnd = window as any;
$wnd.Vaadin ??= {};
$wnd.Vaadin.Flow ??= {};
$wnd.Vaadin.Flow.elementResize = {
  /**
   * Installs a ResizeObserver on the given element and invokes the callback
   * with the rounded content-box width and height each time the element
   * resizes. Returns a function that disconnects the observer.
   *
   * Sub-pixel decimals from contentRect are rounded to integers to avoid
   * spamming equal-after-rounding updates back to the server.
   */
  observe(element: Element, callback: (size: Size) => void): () => void {
    const observer = new ResizeObserver((entries) => {
      for (const entry of entries) {
        if (!entry.target.isConnected) {
          continue;
        }
        callback({
          width: Math.round(entry.contentRect.width),
          height: Math.round(entry.contentRect.height)
        });
      }
    });
    observer.observe(element);
    return () => observer.disconnect();
  }
};

// Empty export to ensure TypeScript emits this as an ES module,
// which is required for Vite to load it via import.
export {};
