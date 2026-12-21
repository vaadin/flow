/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import com.vaadin.flow.dom.DomListenerRegistration;

/**
 * Dialog modality mode.
 * 
 * @since 25.0
 */
public enum ModalityMode {

    /**
     * Doesn’t use modality at all. No modality curtain, focus trap, pointer
     * event blocking, and request blocking.
     */
    MODELESS,
    /**
     * A visual curtain dims the background behind the dialog, trapping focus
     * and blocking pointer events. Background components can't receive requests
     * unless explicitly enabled via low-level APIs like
     * {@link DomListenerRegistration#allowInert()}.
     */
    STRICT,
    /**
     * Behaves like {@link #STRICT} except that request are not blocked.
     */
    VISUAL
}
