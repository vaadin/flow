/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.html;

import java.util.Objects;

import com.vaadin.flow.component.ClickNotifier;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HtmlContainer;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.signals.Signal;

/**
 * Component representing a <code>&lt;span&gt;</code> element.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
@Tag(Tag.SPAN)
public class Span extends HtmlContainer implements ClickNotifier<Span> {

    /**
     * Creates a new empty span.
     */
    public Span() {
        super();
    }

    /**
     * Creates a new span with the given child components.
     *
     * @param components
     *            the child components
     */
    public Span(Component... components) {
        super(components);
    }

    /**
     * Creates a new span with the given text.
     *
     * @param text
     *            the text
     */
    public Span(String text) {
        super();
        setText(text);
    }

    /**
     * Creates a new span with its text content bound to the given signal.
     *
     * @param textSignal
     *            the signal to bind, not {@code null}
     * @see #bindText(Signal)
     * @since 25.1
     */
    public Span(Signal<String> textSignal) {
        Objects.requireNonNull(textSignal, "textSignal must not be null");
        bindText(textSignal);
    }
}
