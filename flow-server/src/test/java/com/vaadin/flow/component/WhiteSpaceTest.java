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

import com.vaadin.flow.component.HasText.WhiteSpace;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WhiteSpaceTest {

    @Test
    void toString_styleValueIsReturned() {
        assertEquals("nowrap", WhiteSpace.NOWRAP.toString());
        assertEquals("pre-line", WhiteSpace.PRE_LINE.toString());
    }

    @Test
    void forString_enumIsReturned() {
        assertEquals(WhiteSpace.NORMAL, WhiteSpace.forString("normal"));
        assertEquals(WhiteSpace.PRE_WRAP, WhiteSpace.forString("pre-wrap"));
    }
}
