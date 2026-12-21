/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.function.DeploymentConfiguration;

/**
 * An abstract base class for DeploymentConfiguration implementations. This
 * class provides default implementation for common config properties.
 *
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public abstract class AbstractDeploymentConfiguration extends
        AbstractPropertyConfiguration implements DeploymentConfiguration {

    private volatile Set<String> urlSafeSchemes;

    /**
     * Creates a new configuration based on {@code properties}.
     *
     * @param properties
     *            configuration properties
     * @since 6.0
     */
    protected AbstractDeploymentConfiguration(Map<String, String> properties) {
        super(properties);
    }

    @Override
    public String getUIClassName() {
        return getStringProperty(InitParameters.UI_PARAMETER,
                UI.class.getName());
    }

    @Override
    public String getClassLoaderName() {
        return getStringProperty("ClassLoader", null);
    }

    @Override
    public Set<String> getUrlSafeSchemes() {
        Set<String> cached = urlSafeSchemes;
        if (cached == null) {
            cached = parseUrlSafeSchemes(
                    getStringProperty(InitParameters.URL_SAFE_SCHEMES, null));
            urlSafeSchemes = cached;
        }
        return cached;
    }

    private static Set<String> parseUrlSafeSchemes(String configured) {
        if (configured == null || configured.isBlank()) {
            return Constants.DEFAULT_URL_SAFE_SCHEMES;
        }
        Set<String> schemes = new HashSet<>();
        for (String scheme : configured.split(",")) {
            String trimmed = scheme.trim();
            if (!trimmed.isEmpty()) {
                schemes.add(trimmed.toLowerCase(Locale.ROOT));
            }
        }
        return schemes.isEmpty() ? Constants.DEFAULT_URL_SAFE_SCHEMES
                : Set.copyOf(schemes);
    }

}
