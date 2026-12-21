/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.experimental;

import java.io.Serializable;
import java.util.List;

/**
 * Service provider interface for modules to declare their feature flags.
 * <p>
 * Implementations should be registered via the Java Service Provider Interface
 * mechanism by creating a file named
 * {@code META-INF/services/com.vaadin.experimental.FeatureFlagProvider}
 * containing the fully qualified class name of the implementation.
 * <p>
 * This allows each module to define its own feature flags that will only be
 * loaded when the module is on the classpath.
 *
 * @since 25.0
 */
public interface FeatureFlagProvider extends Serializable {

    /**
     * Returns the list of features provided by this module.
     * <p>
     * The returned list should be immutable and not change during the lifetime
     * of the application.
     *
     * @return list of features, never null
     */
    List<Feature> getFeatures();
}
