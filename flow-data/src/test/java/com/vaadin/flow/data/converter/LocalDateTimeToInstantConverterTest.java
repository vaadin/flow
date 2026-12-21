/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.data.converter;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.data.binder.Result;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LocalDateTimeToInstantConverterTest {

    private static final Instant INSTANT_EXAMPLE = Instant
            .parse("2007-12-03T10:15:30.00Z");
    private static final LocalDateTime LOCAL_DATE_TIME_EXAMPLE = LocalDateTime
            .of(2007, 12, 3, 10, 15, 30);
    LocalDateTimeToInstantConverter converter = new LocalDateTimeToInstantConverter(
            ZoneId.of("UTC"));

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
        assertEquals(Result.ok(INSTANT_EXAMPLE),
                converter.convertToModel(LOCAL_DATE_TIME_EXAMPLE, null));
    }

    @Test
    void testConvertToPresentation() {
        assertEquals(LOCAL_DATE_TIME_EXAMPLE,
                converter.convertToPresentation(INSTANT_EXAMPLE, null));
    }
}
