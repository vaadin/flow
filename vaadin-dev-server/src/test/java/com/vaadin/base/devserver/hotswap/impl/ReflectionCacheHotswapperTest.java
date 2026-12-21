/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.base.devserver.hotswap.impl;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.vaadin.base.devserver.hotswap.HotswapClassEvent;
import com.vaadin.flow.internal.ReflectionCache;
import com.vaadin.flow.server.MockVaadinServletService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReflectionCacheHotswapperTest {

    private MockVaadinServletService service = new MockVaadinServletService(
            false);
    private ReflectionCacheHotswapper hotswapper = new ReflectionCacheHotswapper();
    private ReflectionCache<CacheKey, CacheValue> cache = new ReflectionCache<>(
            CacheValue::new);

    @Test
    void onClassesChange_classCached_clearCache() {
        cache.get(CacheKey.class).value = "BASE";
        cache.get(CacheSubKey.class).value = "SUBCLASS";
        hotswapper.onClassesChange(
                new HotswapClassEvent(service, Set.of(CacheKey.class), true));

        assertNull(cache.get(CacheKey.class).value,
                "Should have clean cache for cached class change");
        assertEquals("SUBCLASS", cache.get(CacheSubKey.class).value,
                "Should not have cleared cache for other cached class");
    }

    @Test
    void onClassesChange_classNotCached_doNotClearCache() {
        cache.get(CacheKey.class).value = "BEFORE";
        hotswapper.onClassesChange(
                new HotswapClassEvent(service, Set.of(String.class), true));

        assertEquals("BEFORE", cache.get(CacheKey.class).value,
                "Should not have cleared cache for non cached class change");
    }

    static class CacheKey {
    }

    static class CacheSubKey extends CacheKey {
    }

    static class CacheValue {
        private final Class<CacheKey> key;
        private String value;

        CacheValue(Class<CacheKey> key) {
            this.key = key;
        }

    }
}
