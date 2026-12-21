/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.page;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ColorSchemeTest {

    @Test
    void getValue_returnsCorrectValue() {
        assertEquals("light", ColorScheme.Value.LIGHT.getValue());
        assertEquals("dark", ColorScheme.Value.DARK.getValue());
        assertEquals("light dark", ColorScheme.Value.LIGHT_DARK.getValue());
        assertEquals("dark light", ColorScheme.Value.DARK_LIGHT.getValue());
        assertEquals("normal", ColorScheme.Value.NORMAL.getValue());
        assertEquals("light dark", ColorScheme.Value.SYSTEM.getValue());
    }

    @Test
    void getThemeValue_singleValue_returnsUnchanged() {
        assertEquals("light", ColorScheme.Value.LIGHT.getThemeValue());
        assertEquals("dark", ColorScheme.Value.DARK.getThemeValue());
        assertEquals("normal", ColorScheme.Value.NORMAL.getThemeValue());
    }

    @Test
    void getThemeValue_multiValue_replacesSpaceWithHyphen() {
        assertEquals("light-dark",
                ColorScheme.Value.LIGHT_DARK.getThemeValue());
        assertEquals("dark-light",
                ColorScheme.Value.DARK_LIGHT.getThemeValue());
        assertEquals("light-dark", ColorScheme.Value.SYSTEM.getThemeValue());
    }

    @Test
    void fromString_validValues_returnsCorrectEnum() {
        assertEquals(ColorScheme.Value.LIGHT,
                ColorScheme.Value.fromString("light"));
        assertEquals(ColorScheme.Value.DARK,
                ColorScheme.Value.fromString("dark"));
        assertEquals(ColorScheme.Value.LIGHT_DARK,
                ColorScheme.Value.fromString("light dark"));
        assertEquals(ColorScheme.Value.DARK_LIGHT,
                ColorScheme.Value.fromString("dark light"));
        assertEquals(ColorScheme.Value.NORMAL,
                ColorScheme.Value.fromString("normal"));
    }

    @Test
    void fromString_nullOrEmpty_returnsNormal() {
        assertEquals(ColorScheme.Value.NORMAL,
                ColorScheme.Value.fromString(null));
        assertEquals(ColorScheme.Value.NORMAL,
                ColorScheme.Value.fromString(""));
    }

    @Test
    void fromString_unrecognizedValue_returnsNormal() {
        assertEquals(ColorScheme.Value.NORMAL,
                ColorScheme.Value.fromString("invalid"));
        assertEquals(ColorScheme.Value.NORMAL,
                ColorScheme.Value.fromString("light-dark"));
    }

    @Test
    void fromString_lightDark_returnsLightDarkNotSystem() {
        // Ensure backward compatibility: parsing "light dark" returns
        // LIGHT_DARK
        assertEquals(ColorScheme.Value.LIGHT_DARK,
                ColorScheme.Value.fromString("light dark"));
        // SYSTEM and LIGHT_DARK should be functionally equivalent
        assertEquals(ColorScheme.Value.LIGHT_DARK.getValue(),
                ColorScheme.Value.SYSTEM.getValue());
    }
}
