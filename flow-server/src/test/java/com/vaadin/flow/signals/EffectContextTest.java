/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EffectContextTest {

    @Test
    void isInitialRun_returnsValueFromConstructor() {
        EffectContext initial = new EffectContext(true, false);
        assertTrue(initial.isInitialRun());

        EffectContext subsequent = new EffectContext(false, false);
        assertFalse(subsequent.isInitialRun());
    }

    @Test
    void isBackgroundChange_falseOnInitialRun() {
        EffectContext ctx = new EffectContext(true, true);
        assertFalse(ctx.isBackgroundChange(),
                "Initial run should never be a background change even if invalidated from background");
    }

    @Test
    void isBackgroundChange_trueWhenNotInitialAndInvalidatedFromBackground() {
        EffectContext ctx = new EffectContext(false, true);
        assertTrue(ctx.isBackgroundChange());
    }

    @Test
    void isBackgroundChange_falseWhenNotInitialAndInvalidatedFromRequest() {
        EffectContext ctx = new EffectContext(false, false);
        assertFalse(ctx.isBackgroundChange());
    }
}
