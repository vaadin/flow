/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.experimental;

import java.util.List;

/**
 * Provides Hilla-related feature flags.
 *
 * @since 25.0
 */
public class HillaFeatureFlagProvider implements FeatureFlagProvider {

    public static final Feature HILLA_FULLSTACK_SIGNALS = new Feature(
            "Hilla Full-stack Signals", "fullstackSignals",
            "https://github.com/vaadin/hilla/discussions/1902", true, null);

    @Override
    public List<Feature> getFeatures() {
        return List.of(HILLA_FULLSTACK_SIGNALS);
    }
}
