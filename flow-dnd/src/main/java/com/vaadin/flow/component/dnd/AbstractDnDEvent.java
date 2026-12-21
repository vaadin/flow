/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.dnd;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;

/**
 * Abstract base class for HTML5 drag and drop events.
 * <p>
 * In the browser, drag events inherit from {@code MouseEvent}, so this class
 * provides access to common mouse event properties like cursor coordinates.
 *
 * @param <T>
 *            Type of the component associated with the event.
 * @author Vaadin Ltd
 * @since 25.2
 */
public abstract class AbstractDnDEvent<T extends Component>
        extends ComponentEvent<T> {

    private final int clientX;
    private final int clientY;

    /**
     * Creates a new drag and drop event.
     *
     * @param source
     *            the component that is the source of the event
     * @param fromClient
     *            {@code true} if the event originated from the client side,
     *            {@code false} otherwise
     * @param clientX
     *            the x coordinate of the mouse pointer relative to the
     *            viewport, excluding any scroll offset
     * @param clientY
     *            the y coordinate of the mouse pointer relative to the
     *            viewport, excluding any scroll offset
     */
    protected AbstractDnDEvent(T source, boolean fromClient, int clientX,
            int clientY) {
        super(source, fromClient);
        this.clientX = clientX;
        this.clientY = clientY;
    }

    /**
     * Gets the x coordinate of the mouse pointer relative to the viewport,
     * excluding any scroll offset.
     * <p>
     * This is useful for positioning elements based on where the drag/drop
     * operation occurred.
     *
     * @return the x coordinate relative to the viewport
     */
    public int getClientX() {
        return clientX;
    }

    /**
     * Gets the y coordinate of the mouse pointer relative to the viewport,
     * excluding any scroll offset.
     * <p>
     * This is useful for positioning elements based on where the drag/drop
     * operation occurred.
     *
     * @return the y coordinate relative to the viewport
     */
    public int getClientY() {
        return clientY;
    }

    /**
     * Returns the component associated with this event.
     *
     * @return the component associated with this event
     */
    public T getComponent() {
        return getSource();
    }
}
