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
 * Provides test-only feature flags.
 * <p>
 * This provider is only available during test execution and will not be
 * included in production builds.
 *
 * @since 25.0
 */
public class TestFeatureFlagProvider implements FeatureFlagProvider {

    public static final Feature EXAMPLE = new Feature(
            "Example feature. Internally used for testing purposes. Does not have any effect on production applications.",
            "exampleFeatureFlag", "https://github.com/vaadin/flow/pull/12004",
            false,
            "com.vaadin.flow.server.frontend.NodeTestComponents$ExampleExperimentalComponent");

    @Override
    public List<Feature> getFeatures() {
        return List.of(EXAMPLE);
    }

}
