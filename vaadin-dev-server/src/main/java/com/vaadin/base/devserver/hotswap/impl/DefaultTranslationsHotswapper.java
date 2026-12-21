/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.base.devserver.hotswap.impl;

import java.util.ResourceBundle;

import com.vaadin.base.devserver.hotswap.HotswapResourceEvent;
import com.vaadin.base.devserver.hotswap.UIUpdateStrategy;
import com.vaadin.base.devserver.hotswap.VaadinHotswapper;
import com.vaadin.flow.internal.JacksonUtils;

/**
 * Handles the automatic hotswapping of translation resources in a Vaadin-based
 * application. This class listens for changes in application resources and
 * takes appropriate actions to update related translations dynamically.
 * <p>
 * When a resource file matching the path pattern for translation properties
 * (e.g., `vaadin-i18n/*.properties`) is changed, this class performs two main
 * actions: 1. Clears the {@link ResourceBundle} cache to ensure the latest
 * translations are loaded. 2. Notifies the client about the translation updates
 * by triggering an appropriate update event and UI refreshes.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 25.1
 */
public class DefaultTranslationsHotswapper implements VaadinHotswapper {

    @Override
    public void onResourcesChange(HotswapResourceEvent event) {
        if (event.anyMatches(".*/vaadin-i18n/.*\\.properties")) {
            // Clear resource bundle cache so that translations (and other
            // resources) are reloaded
            ResourceBundle.clearCache();

            // Trigger any potential Hilla translation updates
            event.sendHmrEvent("translations-update",
                    JacksonUtils.createObjectNode());

            // Trigger any potential Flow translation updates
            event.triggerUpdate(UIUpdateStrategy.REFRESH);
        }
    }
}
