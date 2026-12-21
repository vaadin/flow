/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.dom.SignalsUnitTest;
import com.vaadin.flow.signals.Signal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Unit tests for {@link UI#localeSignal()}.
 */
class UILocaleSignalTest extends SignalsUnitTest {

    @Test
    void localeSignal_initialValue_matchesGetLocale() {
        UI ui = UI.getCurrent();
        Signal<Locale> signal = ui.localeSignal();

        assertNotNull(signal, "localeSignal() should never return null");
        assertEquals(ui.getLocale(), signal.peek(),
                "Signal value should match getLocale()");
    }

    @Test
    void localeSignal_setLocale_signalUpdated() {
        UI ui = UI.getCurrent();
        Signal<Locale> signal = ui.localeSignal();

        Locale initialLocale = ui.getLocale();
        Locale newLocale = Locale.FRENCH;

        // Ensure we're actually changing the locale
        if (initialLocale.equals(newLocale)) {
            newLocale = Locale.GERMAN;
        }

        ui.setLocale(newLocale);

        assertEquals(newLocale, signal.peek(),
                "Signal should reflect the new locale after setLocale()");
        assertEquals(newLocale, ui.getLocale(),
                "getLocale() should also return the new locale");
    }

    @Test
    void localeSignal_multipleLocaleChanges_signalFollows() {
        UI ui = UI.getCurrent();
        Signal<Locale> signal = ui.localeSignal();

        ui.setLocale(Locale.FRENCH);
        assertEquals(Locale.FRENCH, signal.peek());

        ui.setLocale(Locale.GERMAN);
        assertEquals(Locale.GERMAN, signal.peek());

        ui.setLocale(Locale.JAPANESE);
        assertEquals(Locale.JAPANESE, signal.peek());
    }

    @Test
    void localeSignal_bindValue_updatesLocale() {
        UI ui = UI.getCurrent();
        LocaleField field = new LocaleField();
        ui.add(field);

        field.bindValue(ui.localeSignal(), ui::setLocale);

        assertEquals(ui.getLocale(), field.getValue());

        // Simulate user picking a new locale in the field
        field.setValueFromClient(Locale.JAPANESE);
        assertEquals(Locale.JAPANESE, ui.getLocale());

        // Programmatic setLocale propagates back to the field
        ui.setLocale(Locale.GERMAN);
        assertEquals(Locale.GERMAN, field.getValue());
    }

    @Test
    void setLocale_uiLocaleIndependentFromSession() {
        UI ui = UI.getCurrent();

        // Set UI to a locale different from the session
        ui.setLocale(Locale.GERMAN);
        assertEquals(Locale.GERMAN, ui.getLocale());

        // UI locale and session locale are independent
        assertNotEquals(ui.getLocale(), ui.getSession().getLocale());
    }

    @Tag("select")
    private static class LocaleField
            extends AbstractField<LocaleField, Locale> {

        public LocaleField() {
            super(Locale.getDefault());
        }

        @Override
        protected void setPresentationValue(Locale newPresentationValue) {
            // NOP
        }

        public void setValueFromClient(Locale value) {
            setModelValue(value, true);
        }
    }
}
