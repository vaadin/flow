/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.trigger.internal;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.tests.util.MockUI;

import static com.vaadin.flow.component.trigger.internal.TriggerTestUtil.actionOf;
import static com.vaadin.flow.component.trigger.internal.TriggerTestUtil.singleInstallFn;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DoubleClickTriggerTest {

    @Test
    void usesDblclickAndSharesMouseEventData() {
        UI ui = new MockUI();
        TagComponent panel = new TagComponent("div");
        TagComponent field = new TagComponent("input");
        ui.getElement().appendChild(panel.getElement(), field.getElement());

        new DoubleClickTrigger(panel).triggers(new SetPropertyAction<>(field,
                "value", DoubleClickTrigger.EventData.clientX));

        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        // Install body is the generic DomEventTrigger install; the event name
        // is a capture at $1, distinguishing dblclick from click only via that
        // capture.
        JsFunction install = singleInstallFn(ui);
        assertEquals(
                "this.addEventListener($1, $0);"
                        + "return () => this.removeEventListener($1, $0);",
                install.getBody());
        assertEquals("dblclick", install.getCaptures().get(1));

        // The EventData field is inherited from MouseEventTrigger.EventData and
        // resolves to the same event[clientX] expression as on ClickTrigger.
        JsFunction source = (JsFunction) actionOf(install).getCaptures().get(2);
        assertEquals("clientX", source.getCaptures().get(0));
    }
}
