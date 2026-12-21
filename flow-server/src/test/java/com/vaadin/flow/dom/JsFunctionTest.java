/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.dom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class JsFunctionTest {

    @Test
    void withArguments_alreadySet_throws() {
        JsFunction fn = JsFunction.of("return a;").withArguments("a");
        assertThrows(IllegalStateException.class, () -> fn.withArguments("b"));
    }
}
