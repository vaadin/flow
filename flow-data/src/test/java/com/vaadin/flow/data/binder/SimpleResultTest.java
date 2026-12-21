/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.data.binder;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class SimpleResultTest {

    @Test
    void twoEqualSimpleResults_objectsAreEqual() {
        SimpleResult<String> one = new SimpleResult<String>("foo", null);
        SimpleResult<String> two = new SimpleResult<String>("foo", null);
        assertEquals(one, two);
    }

    @Test
    void differentValues_objectsAreUnequal() {
        SimpleResult<String> one = new SimpleResult<String>("foo", null);
        SimpleResult<String> two = new SimpleResult<String>("baz", null);
        assertNotEquals(one, two);
    }

    @Test
    void differentMessages_objectsAreUnequal() {
        SimpleResult<String> one = new SimpleResult<String>(null, "bar");
        SimpleResult<String> two = new SimpleResult<String>(null, "baz");
        assertNotEquals(one, two);
    }

    @Test
    void differentClasses_objectsAreUnequal() {
        SimpleResult<String> one = new SimpleResult<String>("foo", null);
        SimpleResult<String> two = new SimpleResult<String>("foo", null) {
        };
        assertNotEquals(one, two);
    }

    @Test
    void nullIsNotEqualToObject() {
        SimpleResult<String> one = new SimpleResult<String>("foo", null);
        assertNotEquals(one, null);
    }

    @Test
    void twoEqualSimpleResults_hashCodeIsTheSame() {
        SimpleResult<String> one = new SimpleResult<String>("foo", null);
        SimpleResult<String> two = new SimpleResult<String>("foo", null);
        assertEquals(one.hashCode(), two.hashCode());
    }
}
