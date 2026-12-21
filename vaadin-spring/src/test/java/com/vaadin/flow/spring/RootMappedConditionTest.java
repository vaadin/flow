/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RootMappedConditionTest {

    @Test
    void lookupProperty() {
        assertUrlMapping("url-mapping");
        assertUrlMapping("urlmapping");
        assertUrlMapping("urlMapping");
        assertUrlMapping("URL-mapping");
        assertUrlMapping("URLMAPPING");
    }

    private void assertUrlMapping(String key) {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("vaadin." + key, "abc");
        assertEquals("abc", RootMappedCondition.getUrlMapping(environment));
    }
}
