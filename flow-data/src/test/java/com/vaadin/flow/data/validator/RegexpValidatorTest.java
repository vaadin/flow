/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.data.validator;

import org.junit.jupiter.api.Test;

class RegexpValidatorTest extends ValidatorTestBase {

    @Test
    void testNullStringFails() {
        assertPasses(null, new RegexpValidator("Should be 'abc'", "abc"));
    }

    @Test
    void testEmptyPatternMatchesEmptyString() {
        assertPasses("", new RegexpValidator("Should be empty", "", true));
    }

    @Test
    void testEmptyPatternDoesNotMatchNonEmptyString() {
        assertFails("x", new RegexpValidator("Should be empty", "", true));
    }

    @Test
    void testPatternMatchesString() {
        RegexpValidator v = new RegexpValidator(
                "Should be foo and bar repeating", "(foo|bar)+", true);

        assertPasses("foo", v);
        assertPasses("barfoo", v);
        assertPasses("foobarbarbarfoobarfoofoobarbarfoofoofoobar", v);
    }

    @Test
    void testPatternDoesNotMatchString() {
        RegexpValidator v = new RegexpValidator(
                "Should be foo and bar repeating", "(foo|bar)+", true);

        assertFails("", v);
        assertFails("barf", v);
        assertFails(" bar", v);
        assertFails("foobarbarbarfoobar.foofoobarbarfoofoofoobar", v);
    }

    @Test
    void testEmptyPatternFoundInAnyString() {
        RegexpValidator v = new RegexpValidator("Should always pass", "",
                false);

        assertPasses("", v);
        assertPasses("      ", v);
        assertPasses("qwertyuiopasdfghjklzxcvbnm", v);
    }

    @Test
    void testPatternFoundInString() {
        RegexpValidator v = new RegexpValidator("Should contain a number",
                "\\d+", false);

        assertPasses("0", v);
        assertPasses("     123     ", v);
        assertPasses("qwerty9iop", v);
    }

    @Test
    void testPatternNotFoundInString() {
        RegexpValidator v = new RegexpValidator("Should contain a number",
                "\\d+", false);

        assertFails("", v);
        assertFails("qwertyiop", v);
    }
}
