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
 * Provides core Flow framework feature flags.
 *
 * @since 25.0
 */
public class CoreFeatureFlagProvider implements FeatureFlagProvider {

    public static final Feature COLLABORATION_ENGINE_BACKEND = new Feature(
            "Collaboration Kit backend for clustering support",
            "collaborationEngineBackend",
            "https://github.com/vaadin/platform/issues/1988", true, null);

    public static final Feature FLOW_FULLSTACK_SIGNALS = new Feature(
            "Flow Full-stack Signals", "flowFullstackSignals",
            "https://github.com/vaadin/platform/issues/7373", true, null);

    public static final Feature ACCESSIBLE_DISABLED_BUTTONS = new Feature(
            "Accessible disabled buttons", "accessibleDisabledButtons",
            "https://github.com/vaadin/web-components/issues/4585", true, null);

    public static final Feature COMPONENT_STYLE_INJECTION = new Feature(
            "Enable theme component style injection", "themeComponentStyles",
            "https://github.com/vaadin/flow/issues/21608", true, null);

    public static final Feature COPILOT_EXPERIMENTAL = new Feature(
            "Copilot experimental features", "copilotExperimentalFeatures",
            "https://vaadin.com/docs/latest/tools/copilot", false, null);

    public static final Feature TAILWIND_CSS = new Feature(
            "Tailwind CSS framework", "tailwindCss",
            "https://github.com/vaadin/flow/issues/21643", true, null);

    @Override
    public List<Feature> getFeatures() {
        return List.of(COLLABORATION_ENGINE_BACKEND, FLOW_FULLSTACK_SIGNALS,
                ACCESSIBLE_DISABLED_BUTTONS, COMPONENT_STYLE_INJECTION,
                COPILOT_EXPERIMENTAL, TAILWIND_CSS);
    }
}
