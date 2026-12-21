/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.trigger.internal;

import com.vaadin.flow.component.Component;

/**
 * Fires on the host component's {@code dblclick} DOM event. The event's
 * coordinates and modifier-key state are available as static
 * {@link Action.Input} sources on {@link MouseEventTrigger.EventData} (also
 * reachable as {@code DoubleClickTrigger.EventData} through inheritance).
 * <p>
 * Example — on double-click, mirror the viewport X coordinate into a field's
 * {@code value} property:
 *
 * <pre>{@code
 * DoubleClickTrigger dbl = new DoubleClickTrigger(panel);
 * dbl.triggers(new SetPropertyAction<>(field, "value",
 *         DoubleClickTrigger.EventData.clientX));
 * }</pre>
 *
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.2
 */
public class DoubleClickTrigger extends MouseEventTrigger {

    /**
     * Creates a double-click trigger on the given host component's root
     * element.
     *
     * @param host
     *            the component to listen on, not {@code null}
     */
    public DoubleClickTrigger(Component host) {
        super(host, "dblclick");
    }
}
