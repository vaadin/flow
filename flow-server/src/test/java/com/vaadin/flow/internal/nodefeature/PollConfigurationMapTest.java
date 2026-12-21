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

class PollConfigurationMapTest
        extends AbstractMapFeatureTest<PollConfigurationMap> {

    private final PollConfigurationMap map = createFeature();

    @Test
    void setDefaultPollInterval() {
        assertEquals(-1, map.getPollInterval());
    }

    @Test
    void setGetPollInterval() {
        super.testInt(map, PollConfigurationMap.POLL_INTERVAL_KEY,
                map::setPollInterval, map::getPollInterval);
    }
}
