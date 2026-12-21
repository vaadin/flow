/*
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */

type VaadinPageVisibility = 'VISIBLE' | 'VISIBLE_NOT_FOCUSED' | 'HIDDEN';

// Firefox defers the visibilitychange event while the window is blurred, so
// a blur handler needs to wait long enough for that delivery to land before
// concluding the state is really "visible but not focused".
const FIREFOX_BLUR_SETTLE_MS = 500;
const DEFAULT_BLUR_SETTLE_MS = 10;

/**
 * Returns the current visibility state synchronously. Used by the bootstrap
 * path to seed the server-side signal without waiting for a DOM event.
 */
export function currentVisibility(): VaadinPageVisibility {
  if (document.hidden) {
    return 'HIDDEN';
  }
  return document.hasFocus() ? 'VISIBLE' : 'VISIBLE_NOT_FOCUSED';
}

function isFirefox(): boolean {
  // Firefox is the only supported browser that reorders visibilitychange
  // relative to blur; UA sniffing is acceptable here because the alternative
  // is waiting the longer interval on every browser.
  return navigator.userAgent.indexOf('Firefox') > -1;
}

let blurTimer: ReturnType<typeof setTimeout> | undefined;

// Dispatch on document.body so the server-side Page facade (listening on
// the UI element, which is body) can update its signal.
function dispatch(state: VaadinPageVisibility): void {
  document.body.dispatchEvent(new CustomEvent('vaadin-page-visibility-change', { detail: state }));
}

function clearBlurTimer(): void {
  if (blurTimer !== undefined) {
    clearTimeout(blurTimer);
    blurTimer = undefined;
  }
}

document.addEventListener('visibilitychange', () => {
  clearBlurTimer();
  dispatch(document.hidden ? 'HIDDEN' : 'VISIBLE');
});

window.addEventListener('blur', () => {
  clearBlurTimer();
  const delay = isFirefox() ? FIREFOX_BLUR_SETTLE_MS : DEFAULT_BLUR_SETTLE_MS;
  blurTimer = setTimeout(() => {
    blurTimer = undefined;
    if (!document.hidden) {
      dispatch('VISIBLE_NOT_FOCUSED');
    }
  }, delay);
});

window.addEventListener('focus', () => {
  clearBlurTimer();
  if (!document.hidden) {
    dispatch('VISIBLE');
  }
});
