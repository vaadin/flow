/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.base.devserver.hotswap;

import java.util.Objects;
import java.util.Set;

import tools.jackson.databind.JsonNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;

/**
 * Event object passed to {@link VaadinHotswapper} implementations during
 * hotswap processing of Java classes for a specific {@link VaadinSession}.
 * <p>
 * This event provides methods for {@link VaadinHotswapper} implementations to:
 * <ul>
 * <li>Trigger UI updates with {@link #triggerUpdate(UIUpdateStrategy)} or
 * {@link #triggerUpdate(UI, UIUpdateStrategy)}</li>
 * <li>Update client-side resources via
 * {@link #updateClientResource(String, String)}</li>
 * <li>Send Hot Module Replacement messages via
 * {@link #sendHmrEvent(String, JsonNode)}</li>
 * </ul>
 * <p>
 * The event enforces a priority system where {@link UIUpdateStrategy#RELOAD}
 * takes precedence over {@link UIUpdateStrategy#REFRESH}. Once a RELOAD
 * strategy is set (either globally or for a specific UI), it cannot be changed
 * to REFRESH. This ensures that critical updates requiring a full page reload
 * are not downgraded to partial refreshes.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 25.1
 */
public class HotswapClassSessionEvent extends HotswapClassEvent {
    private final VaadinSession vaadinSession;

    /**
     * Creates a new hotswap class event.
     *
     * @param vaadinService
     *            the active {@link VaadinService} instance
     * @param classes
     *            the set of classes that were updated
     * @param redefined
     *            {@literal true} if the classes have been redefined by the
     *            hotswap mechanism, {@literal false} if they have been loaded
     *            for the first time by the ClassLoader
     */
    public HotswapClassSessionEvent(VaadinService vaadinService,
            VaadinSession vaadinSession, Set<Class<?>> classes,
            boolean redefined) {
        super(vaadinService, classes, redefined);
        this.vaadinSession = Objects.requireNonNull(vaadinSession,
                "VaadinSession cannot be null");
    }

    /**
     * Retrieves the associated {@link VaadinSession} for this event.
     *
     * @return the {@link VaadinSession} instance linked to this event, never
     *         null
     */
    public final VaadinSession getVaadinSession() {
        return vaadinSession;
    }

}
