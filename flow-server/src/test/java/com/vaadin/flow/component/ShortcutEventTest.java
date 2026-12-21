/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.util.Arrays;
import java.util.HashSet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ShortcutEventTest {

    private ShortcutEvent eventNoModifiers = event(Key.KEY_F);
    private ShortcutEvent eventOneModifier = event(Key.KEY_F, KeyModifier.ALT);
    private ShortcutEvent eventTwoModifiers = event(Key.KEY_F, KeyModifier.ALT,
            KeyModifier.CONTROL);

    private ShortcutEvent eventWithAltAndAltGr = event(Key.KEY_F,
            KeyModifier.ALT, KeyModifier.ALT_GRAPH);

    @Test
    void matches() {
        assertFalse(eventNoModifiers.matches(null),
                "Null key should return false");
        assertFalse(eventNoModifiers.matches(Key.KEY_F, KeyModifier.ALT),
                "Extra modifier should return false");
        assertFalse(eventOneModifier.matches(Key.KEY_F),
                "Missing modifier should return false");
        assertFalse(
                eventWithAltAndAltGr.matches(Key.KEY_F, KeyModifier.ALT,
                        KeyModifier.ALT_GRAPH, KeyModifier.CONTROL),
                "Matching key and two modifiers (Alt, Alt_Gr) plus an extra one (Control), "
                        + "should return false");

        assertTrue(eventNoModifiers.matches(Key.KEY_F),
                "Matching key should return true");
        assertTrue(eventOneModifier.matches(Key.KEY_F, KeyModifier.ALT),
                "Matching key and modifier should return true");
        assertTrue(
                eventTwoModifiers.matches(Key.KEY_F, KeyModifier.ALT,
                        KeyModifier.CONTROL),
                "Matching key and two modifiers should return true");
        assertTrue(
                eventWithAltAndAltGr.matches(Key.KEY_F, KeyModifier.ALT_GRAPH,
                        KeyModifier.ALT),
                "Matching key and two modifiers (Alt_Gr, Alt) should return true");
    }

    private static ShortcutEvent event(Key key, KeyModifier... modifiers) {
        Component component = mock(Component.class);
        return new ShortcutEvent(component, component, key,
                new HashSet<>(Arrays.asList(modifiers)));
    }
}
