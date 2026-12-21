/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.trigger.internal;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.tests.util.MockUI;

import static com.vaadin.flow.component.trigger.internal.TriggerTestUtil.singleInstallFn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TimeoutTriggerTest {

    @Test
    void install_armsSetTimeoutWithDelay() {
        UI ui = new MockUI();
        TagComponent host = new TagComponent("div");
        ui.getElement().appendChild(host.getElement());

        new TimeoutTrigger(host, Duration.ofMillis(250))
                .triggers(new SetPropertyAction<>(host, "value", ""));

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        // Action at $0, delay in milliseconds at $1; the returned function
        // clears the timer on removal. No user content leaks into the body.
        JsFunction install = singleInstallFn(ui);
        assertEquals("const id = setTimeout(() => $0(), $1);"
                + "return () => clearTimeout(id);", install.getBody());
        assertEquals(250L, install.getCaptures().get(1));
    }

    @Test
    void negativeDelay_throws() {
        UI ui = new MockUI();
        TagComponent host = new TagComponent("div");
        ui.getElement().appendChild(host.getElement());

        assertThrows(IllegalArgumentException.class,
                () -> new TimeoutTrigger(host, Duration.ofMillis(-1)));
    }
}
