/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication.rpc;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.internal.JacksonUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnumDecoderTest {

    private StringToEnumDecoder decoder = new StringToEnumDecoder();

    enum Title {
        MR, MRS;
    }

    @Test
    void isApplicable_applicableToStringAndEnum() {
        assertTrue(decoder.isApplicable(JacksonUtils.createNode("foo"),
                Title.class));
    }

    @Test
    void isApplicable_notApplicableToBooleanAndEnum() {
        assertFalse(decoder.isApplicable(JacksonUtils.createNode(true),
                Enum.class));
    }

    @Test
    void isApplicable_notApplicableToStringAndString() {
        assertFalse(decoder.isApplicable(JacksonUtils.createNode("foo"),
                String.class));
    }

    @Test
    void isApplicable_notApplicableToStringAndAbstractEnum() {
        assertFalse(decoder.isApplicable(JacksonUtils.createNode("foo"),
                Enum.class));
    }

    @Test
    void stringToEnum_convertableString_valueIsConverted()
            throws RpcDecodeException {
        Title title = Title.MRS;
        Title decoded = decoder.decode(JacksonUtils.createNode(title.name()),
                Title.class);
        assertEquals(title, decoded);
    }

    @Test
    void stringToEnum_nonConvertableString_valueIsConverted()
            throws RpcDecodeException {
        assertThrows(IllegalArgumentException.class, () -> {
            decoder.decode(JacksonUtils.createNode("foo"), Title.class);
        });
    }

}
