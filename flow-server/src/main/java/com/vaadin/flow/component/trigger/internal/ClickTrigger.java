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
 * Fires on the host component's {@code click} DOM event. The event's
 * coordinates and modifier-key state are available as static
 * {@link Action.Input} sources on {@link MouseEventTrigger.EventData} (also
 * reachable as {@code ClickTrigger.EventData} through inheritance).
 * <p>
 * Example — on click, mirror the screen coordinates of the click into two input
 * fields' {@code value} properties:
 *
 * <pre>{@code
 * ClickTrigger click = new ClickTrigger(button);
 * click.triggers(
 *         new SetPropertyAction<>(xField, "value",
 *                 ClickTrigger.EventData.screenX),
 *         new SetPropertyAction<>(yField, "value",
 *                 ClickTrigger.EventData.screenY));
 * }</pre>
 *
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.2
 */
public class ClickTrigger extends MouseEventTrigger {

    /**
     * Creates a click trigger on the given host component's root element.
     *
     * @param host
     *            the component to listen on, not {@code null}
     */
    public ClickTrigger(Component host) {
        super(host, "click");
    }
}
