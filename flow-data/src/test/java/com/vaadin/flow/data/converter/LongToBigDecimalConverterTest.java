/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.data.converter;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.data.binder.Result;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LongToBigDecimalConverterTest {

    LongToBigDecimalConverter converter = new LongToBigDecimalConverter();

    @Test
    void testNullConversionToModel() {
        assertEquals(Result.ok(null), converter.convertToModel(null, null));
    }

    @Test
    void testNullConversionToPresentation() {
        assertNull(converter.convertToPresentation(null, null));
    }

    @Test
    void testConvertToModel() {
        Result<BigDecimal> result = converter.convertToModel(42L, null);
        assertEquals(Result.ok(BigDecimal.valueOf(42)), result);
    }

    @Test
    void testConvertToPresentation() {
        Long value = converter.convertToPresentation(BigDecimal.valueOf(42),
                null);
        assertEquals(Long.valueOf(42), value);
    }

    @Test
    void testConvertToModelWithLargeValue() {
        Result<BigDecimal> result = converter.convertToModel(2147483648L, null); // large
                                                                                 // value
        assertEquals(Result.ok(BigDecimal.valueOf(2147483648L)), result);
    }

    @Test
    void testConvertToPresentationWithLargeValue() {
        Long value = converter
                .convertToPresentation(BigDecimal.valueOf(2147483648L), null); // large
                                                                               // value
        assertEquals(Long.valueOf(2147483648L), value);
    }
}
