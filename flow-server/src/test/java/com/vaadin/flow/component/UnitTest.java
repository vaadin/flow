/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class UnitTest {

    @Test
    void getUnit() {
        assertFalse(Unit.getUnit(null).isPresent());
        assertFalse(Unit.getUnit("").isPresent());
        assertFalse(Unit.getUnit("10unknown").isPresent());

        assertEquals(Unit.PERCENTAGE, Unit.getUnit("100%").get());
        assertEquals(Unit.PIXELS, Unit.getUnit("100px").get());
    }
}
