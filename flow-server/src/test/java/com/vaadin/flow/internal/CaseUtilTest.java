/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests for the {@link CaseUtil}.
 */
class CaseUtilTest {

    @Test
    void upperCaseUnderscoreToHumanFriendly() {
        assertNull(CaseUtil.upperCaseUnderscoreToHumanFriendly(null));
        assertEquals("", CaseUtil.upperCaseUnderscoreToHumanFriendly(""));
        assertEquals("My Bean Container", CaseUtil
                .upperCaseUnderscoreToHumanFriendly("MY_BEAN_CONTAINER"));
        assertEquals("Awesome Url Factory", CaseUtil
                .upperCaseUnderscoreToHumanFriendly("AWESOME_URL_FACTORY"));
        assertEquals("Something",
                CaseUtil.upperCaseUnderscoreToHumanFriendly("SOMETHING"));
    }

    @Test
    void capitalize() {
        assertNull(CaseUtil.capitalize(null));
        assertEquals("", CaseUtil.capitalize(""));
        assertEquals("Great", CaseUtil.capitalize("great"));
        assertEquals("WONDERFUL", CaseUtil.capitalize("WONDERFUL"));
    }
}
