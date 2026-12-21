/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoadingIndicatorConfigurationMapTest
        extends AbstractMapFeatureTest<LoadingIndicatorConfigurationMap> {
    private final LoadingIndicatorConfigurationMap map = createFeature();

    @Test
    void defaults() {
        assertEquals(LoadingIndicatorConfigurationMap.FIRST_DELAY_DEFAULT,
                map.getFirstDelay());
        assertEquals(LoadingIndicatorConfigurationMap.SECOND_DELAY_DEFAULT,
                map.getSecondDelay());
        assertEquals(LoadingIndicatorConfigurationMap.THIRD_DELAY_DEFAULT,
                map.getThirdDelay());
        assertEquals(
                LoadingIndicatorConfigurationMap.DEFAULT_THEME_APPLIED_DEFAULT,
                map.isApplyDefaultTheme());
    }

    @Test
    void setGetFirstDelay() {
        testInt(map, LoadingIndicatorConfigurationMap.FIRST_DELAY_KEY,
                map::setFirstDelay, map::getFirstDelay);
    }

    @Test
    void setGetSecondDelay() {
        testInt(map, LoadingIndicatorConfigurationMap.SECOND_DELAY_KEY,
                map::setSecondDelay, map::getSecondDelay);
    }

    @Test
    void setGetThirdDelay() {
        testInt(map, LoadingIndicatorConfigurationMap.THIRD_DELAY_KEY,
                map::setThirdDelay, map::getThirdDelay);
    }

    @Test
    void setGetDefaultThemeApplied() {
        testBoolean(map,
                LoadingIndicatorConfigurationMap.DEFAULT_THEME_APPLIED_KEY,
                map::setApplyDefaultTheme, map::isApplyDefaultTheme);
    }
}
