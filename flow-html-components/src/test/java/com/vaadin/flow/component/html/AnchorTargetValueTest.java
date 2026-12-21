/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.html;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnchorTargetValueTest {

    @Test
    void fromString_notEnum_objectHasValueAndEquals() {
        AnchorTargetValue value = AnchorTargetValue.forString("foo");
        assertEquals("foo", value.getValue());

        AnchorTargetValue value1 = AnchorTargetValue.forString("foo");
        assertEquals(value, value1);
        assertEquals(value.hashCode(), value1.hashCode());
    }

    @Test
    void fromString_enumValue_resultIsEnum() {
        AnchorTargetValue value = AnchorTargetValue
                .forString(AnchorTarget.TOP.getValue());
        assertEquals(AnchorTarget.TOP, value);
    }
}
