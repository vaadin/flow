/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpStatusCodeTest {

    @Test
    void isValidStatusCode_invalidCode_returnsFalse() {
        Set<Integer> validCodes = Stream.of(HttpStatusCode.values())
                .map(HttpStatusCode::getCode).collect(Collectors.toSet());

        IntStream.rangeClosed(-1000, 1000)
                .filter(sc -> !validCodes.contains(sc))
                .forEach(sc -> assertFalse(HttpStatusCode.isValidStatusCode(sc),
                        sc + " should be invalid, but was not"));
    }

    @Test
    void isValidStatusCode_validCode_returnsTrue() {
        Stream.of(HttpStatusCode.values()).mapToInt(HttpStatusCode::getCode)
                .forEach(sc -> assertTrue(HttpStatusCode.isValidStatusCode(sc),
                        sc + " should be valid, but was not"));

    }

}
