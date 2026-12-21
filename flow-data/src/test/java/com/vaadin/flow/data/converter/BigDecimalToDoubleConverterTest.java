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

class BigDecimalToDoubleConverterTest {

    BigDecimalToDoubleConverter converter = new BigDecimalToDoubleConverter();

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
        Result<Double> result = converter
                .convertToModel(BigDecimal.valueOf(42.42), null);
        assertEquals(Result.ok(42.42), result);
    }

    @Test
    void testConvertToPresentation() {
        BigDecimal value = converter.convertToPresentation(42.42, null);
        assertEquals(BigDecimal.valueOf(42.42), value);
    }

    @Test
    void testConvertToModelWithDifferentScales() {
        Result<Double> result = converter
                .convertToModel(new BigDecimal("42.420"), null);
        assertEquals(Result.ok(42.42), result);
    }

    @Test
    void testConvertToPresentationWithDifferentScales() {
        BigDecimal value = converter.convertToPresentation(42.42, null);
        assertEquals(new BigDecimal("42.42"), value);
    }
}
