/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.trigger.internal;

import java.util.Objects;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;

/**
 * Input that produces the source {@code <img>} element of a component, for use
 * as the image slot of {@link WriteToClipboardAction}. The TS helper
 * ({@code window.Vaadin.Flow.clipboard.writePayload}) re-encodes it to
 * {@code image/png} via a canvas round-trip — the only image MIME type every
 * browser's asynchronous Clipboard API accepts on write.
 * <p>
 * The Java type parameter is purely a marker: the value never crosses the
 * network — the action calls the TS helper with the live {@link Element}
 * reference and the canvas conversion happens entirely on the client.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.2
 */
public class ImageBlobInput extends Action.Input<Object> {

    private final Element source;

    /**
     * Creates an image input that yields the given component's root element as
     * the source {@code <img>}.
     *
     * @param source
     *            the component carrying the {@code <img>} root element, not
     *            {@code null}; its root tag must be {@code img}
     * @throws IllegalArgumentException
     *             if the source's root element is not an {@code <img>}
     */
    public ImageBlobInput(Component source) {
        this(Objects.requireNonNull(source, "source must not be null")
                .getElement());
    }

    /**
     * Creates an image input that yields the given element as the source
     * {@code <img>}.
     *
     * @param source
     *            the source {@code <img>} element, not {@code null}; its tag
     *            must be {@code img}
     * @throws IllegalArgumentException
     *             if the source element is not an {@code <img>}
     */
    public ImageBlobInput(Element source) {
        Objects.requireNonNull(source, "source must not be null");
        if (!Tag.IMG.equals(source.getTag())) {
            throw new IllegalArgumentException(
                    "source element must be <img>, was <" + source.getTag()
                            + ">");
        }
        this.source = source;
    }

    @Override
    public JsFunction toJs(Trigger trigger) {
        return JsFunction.of("return $0", source);
    }
}
