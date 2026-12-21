/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.base.devserver.hotswap.impl;

import java.net.URI;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.vaadin.base.devserver.hotswap.HotswapResourceEvent;
import com.vaadin.base.devserver.hotswap.UIUpdateStrategy;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class DefaultTranslationsHotswapperTest {

    DefaultTranslationsHotswapper hotswapper = new DefaultTranslationsHotswapper();
    VaadinService service = new MockVaadinServletService(false);

    @Test
    void defaultI18nFolder_propertyFileChange_sendHrmEventAndRefreshUI() {
        HotswapResourceEvent event = spy(
                new HotswapResourceEvent(service, Set.of(URI.create(
                        "file://some/path/vaadin-i18n/translation.properties"))));
        hotswapper.onResourcesChange(event);

        assertFalse(event.anyUIRequiresPageReload(),
                "Page reload is not necessary");

        UIUpdateStrategy updateStrategy = event
                .getUIUpdateStrategy(new MockUI()).orElse(null);
        assertEquals(UIUpdateStrategy.REFRESH, updateStrategy,
                "Should refresh all UIs");

        verify(event).sendHmrEvent(eq("translations-update"), any());
    }

    @Test
    void nonDefaultI18fFolder_propertyFileChanged_ignore() {
        HotswapResourceEvent event = spy(
                new HotswapResourceEvent(service, Set.of(URI.create(
                        "file://some/path/resources/translation.properties"))));
        hotswapper.onResourcesChange(event);

        assertFalse(event.anyUIRequiresPageReload(),
                "Page reload is not necessary");
        assertTrue(event.getUIUpdateStrategy(new MockUI()).isEmpty(),
                "Should not refresh UIs");

        verify(event, never()).sendHmrEvent(eq("translations-update"), any());
    }

    @Test
    void defaultI18fFolder_nonPropertyFileChanged_ignore() {
        HotswapResourceEvent event = spy(
                new HotswapResourceEvent(service, Set.of(URI.create(
                        "file://some/path/vaadin-i18n/translation.txt"))));
        hotswapper.onResourcesChange(event);

        assertFalse(event.anyUIRequiresPageReload(),
                "Page reload is not necessary");

        assertTrue(event.getUIUpdateStrategy(new MockUI()).isEmpty(),
                "Should not refresh UIs");

        verify(event, never()).sendHmrEvent(eq("translations-update"), any());
    }

}
