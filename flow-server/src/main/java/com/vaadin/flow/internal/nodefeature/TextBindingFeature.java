/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.shared.Registration;
import com.vaadin.signals.Signal;

/**
 * Node feature for binding a {@link Signal} to the text content of a node.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
public class TextBindingFeature extends ServerSideFeature {
    /**
     * Creates a TextBindingFeature for the given node.
     *
     * @param node
     *            the node which supports the feature
     */
    public TextBindingFeature(StateNode node) {
        super(node);
    }

    private Registration registration;
    private Signal<String> textSignal;

    public void setBinding(Registration registration,
            Signal<String> textSignal) {
        this.registration = registration;
        this.textSignal = textSignal;
    }

    public boolean hasBinding() {
        return textSignal != null && registration != null;
    }

    public void removeBinding() {
        if (registration != null) {
            registration.remove();
        }
        registration = null;
        textSignal = null;
    }
}
