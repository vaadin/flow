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

import com.vaadin.flow.data.binder.Result;
import com.vaadin.flow.data.binder.ValueContext;

/**
 * A converter that converts from {@link Integer} to {@link BigDecimal} and
 * back.
 *
 * @since 24.5
 */
public class IntegerToBigDecimalConverter
        implements Converter<Integer, BigDecimal> {

    @Override
    public Result<BigDecimal> convertToModel(Integer value,
            ValueContext context) {
        if (value == null) {
            return Result.ok(null);
        }

        return Result.ok(BigDecimal.valueOf(value));
    }

    @Override
    public Integer convertToPresentation(BigDecimal value,
            ValueContext context) {
        if (value == null) {
            return null;
        }

        return value.intValue();
    }
}
