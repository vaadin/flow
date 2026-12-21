/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.test.ui;

import org.junit.jupiter.api.Assertions;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.component.html.testbench.SpanElement;
import com.vaadin.flow.test.AbstractDefaultIT;
import com.vaadin.flow.test.TestFor;
import com.vaadin.testbench.BrowserTest;

@TestFor(RemoveAddVisibilityView.class)
public class RemoveAddVisibilityIT extends AbstractDefaultIT {

    @BrowserTest
    void elementIsVisibleAfterReattach() {
        open();

        SpanElement span = $(SpanElement.class).first();
        Assertions.assertEquals(Boolean.TRUE.toString(),
                span.getAttribute("hidden"));

        $(NativeButtonElement.class).id("make-visible").click();

        Assertions.assertNull(span.getAttribute("hidden"));
        Assertions.assertEquals("Initially hidden", span.getText());
    }
}
