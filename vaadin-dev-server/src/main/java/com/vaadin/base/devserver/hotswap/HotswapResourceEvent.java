/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.base.devserver.hotswap;

import java.net.URI;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinService;

/**
 * Event object passed to {@link VaadinHotswapper} implementations during
 * hotswap processing of resources.
 * <p>
 * The type of modification (creation, modification, deletion) is not considered
 * because IDEs may triggers multiple events for a single file; for example, a
 * modification will trigger a creation and a deletion event.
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
public class HotswapResourceEvent extends HotswapEvent {

    private final Set<URI> changedResources;

    /**
     * Creates a new hotswap class event.
     *
     * @param vaadinService
     *            the active {@link VaadinService} instance
     * @param changedResources
     *            the set of resources that were updated
     */
    public HotswapResourceEvent(VaadinService vaadinService,
            Set<URI> changedResources) {
        super(vaadinService);
        this.changedResources = Set.copyOf(Objects.requireNonNull(
                changedResources, "Changed resources cannot be null"));
    }

    public Set<URI> getChangedResources() {
        return changedResources;
    }

    /**
     * Determines if any of the changed resources URI match the given regular
     * expression.
     *
     * @param regexp
     *            the regular expression to match against the string
     *            representation of the URIs
     * @return true if at least one URI matches the regular expression, false
     *         otherwise
     */
    public boolean anyMatches(String regexp) {
        Predicate<String> predicate = Pattern.compile(regexp)
                .asMatchPredicate();
        return changedResources.stream().map(URI::toString).anyMatch(predicate);
    }

}
