/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.data.converter;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.data.binder.Result;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class IntegerToDoubleConverterTest {

    IntegerToDoubleConverter converter = new IntegerToDoubleConverter();

    @Test
    void testNullConversionToModel() {
        assertEquals(converter.convertToModel(null, null), Result.ok(null));
    }

    @Test
    void testNullConversionToPresentation() {
        assertNull(converter.convertToPresentation(null, null));
    }

    @Test
    void testConvertToModel() {
        assertEquals(Result.ok(42.0), converter.convertToModel(42, null));
    }

    @Test
    void testConvertToPresentation() {
        assertEquals(Integer.valueOf(42),
                converter.convertToPresentation(42.0, null));
    }
}
