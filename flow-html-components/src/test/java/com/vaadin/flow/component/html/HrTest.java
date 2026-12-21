/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.html;

import org.junit.Assert;
import org.junit.Test;

public class HrTest extends ComponentTest {

    // Actual test methods in super class

    @Override
    protected void addProperties() {
        // Component defines no new properties
    }

    @Test
    public void ariaHiddenSetByDefault() {
        Hr hr = new Hr();
        Assert.assertEquals("true",
                hr.getElement().getAttribute("aria-hidden"));
    }
}
