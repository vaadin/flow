/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.util.EventObject;

/**
 * Event fired to {@link SessionLockListener}s around acquisition and release of
 * a Vaadin session lock.
 * <p>
 * The same lock instance protects a session whether it is acquired by the
 * framework while handling a request or via {@link VaadinSession#lock()} (for
 * example from {@link com.vaadin.flow.component.UI#access(Command)}). A
 * listener receives {@link SessionLockListener#lockRequested},
 * {@link SessionLockListener#lockAcquired} and
 * {@link SessionLockListener#lockReleased} on the same thread for a given
 * outermost lock-hold, so timing state can be kept in a thread local.
 *
 * @see SessionLockListener
 * @since 25.2
 */
public class SessionLockEvent extends EventObject {

    /**
     * Creates a new session lock event.
     *
     * @param service
     *            the Vaadin service whose session lock is being acquired or
     *            released, not {@code null}
     */
    public SessionLockEvent(VaadinService service) {
        super(service);
    }

    /**
     * Gets the Vaadin service from which this event originates.
     *
     * @return the Vaadin service instance
     */
    @Override
    public VaadinService getSource() {
        return (VaadinService) super.getSource();
    }

    /**
     * Gets the Vaadin service from which this event originates.
     *
     * @return the Vaadin service instance
     */
    public VaadinService getService() {
        return getSource();
    }
}
