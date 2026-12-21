/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.signal;

import org.junit.Assert;
import org.junit.Test;

import com.vaadin.flow.component.html.testbench.DivElement;
import com.vaadin.flow.component.html.testbench.InputTextElement;
import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

/**
 * Integration tests for binding component value state to signals.
 */
public class BindValueIT extends ChromeBrowserTest {

    @Test
    public void setValue_updatesInputAndSignalValue() {
        open();

        NativeButtonElement changeValue = $(NativeButtonElement.class)
                .id("change-value-button");

        changeValue.click();

        Assert.assertEquals("foo", getTargetInput().getValue());
        Assert.assertEquals("foo", getSignalValueText());
        Assert.assertEquals("foo", getSignalValueText());
        Assert.assertEquals("1", getCounterNumber());
    }

    @Test
    public void changeSignalValue_updatesInputValue() {
        open();

        NativeButtonElement changeSignalValue = $(NativeButtonElement.class)
                .id("change-signal-value-button");

        Assert.assertEquals("", getTargetInput().getValue());
        Assert.assertEquals("", getValueText());
        Assert.assertEquals("", getSignalValueText());
        changeSignalValue.click();
        Assert.assertEquals("bar", getTargetInput().getValue());
        Assert.assertEquals("bar", getValueText());
        Assert.assertEquals("bar", getSignalValueText());
        Assert.assertEquals("1", getCounterNumber());

        // expect no change when clicking again
        changeSignalValue.click();
        Assert.assertEquals("bar", getTargetInput().getValue());
        Assert.assertEquals("bar", getValueText());
        Assert.assertEquals("bar", getSignalValueText());
        Assert.assertEquals("1", getCounterNumber());
    }

    @Test
    public void setValueAndChangeSignalValueMixed_updatesInputAndSignalValue() {
        open();

        NativeButtonElement changeSignalValue = $(NativeButtonElement.class)
                .id("change-signal-value-button");
        NativeButtonElement changeValue = $(NativeButtonElement.class)
                .id("change-value-button");

        changeSignalValue.click();
        changeValue.click();
        Assert.assertEquals("foo", getTargetInput().getValue());
        Assert.assertEquals("foo", getValueText());
        Assert.assertEquals("foo", getSignalValueText());
        Assert.assertEquals("2", getCounterNumber());

        changeSignalValue.click();
        changeValue.click();
        changeSignalValue.click();
        Assert.assertEquals("bar", getTargetInput().getValue());
        Assert.assertEquals("bar", getValueText());
        Assert.assertEquals("bar", getSignalValueText());
        Assert.assertEquals("5", getCounterNumber());
    }

    @Test
    public void setValueAndChangeSignalValueMixed_updatesTransformedInputAndSignalValue() {
        open();

        NativeButtonElement changeSignalValue = $(NativeButtonElement.class)
                .id("change-signal-value-button");
        NativeButtonElement changeUppercaseValue = $(NativeButtonElement.class)
                .id("change-uppercase-value-button");
        // bindUppercaseValue unregisters value change listener in the other
        // input
        NativeButtonElement bindUppercaseValue = $(NativeButtonElement.class)
                .id("bind-uppercase-value-button");

        changeSignalValue.click();
        bindUppercaseValue.click();
        changeUppercaseValue.click();
        Assert.assertEquals("FOO", getTargetInput().getValue());
        Assert.assertEquals("FOO", getUppercaseTargetInput().getValue());
        Assert.assertEquals("FOO", getValueText());
        Assert.assertEquals("FOO", getSignalValueText());
        Assert.assertEquals("3", getCounterNumber());

        changeSignalValue.click();
        Assert.assertEquals("bar", getTargetInput().getValue());
        Assert.assertEquals("bar", getUppercaseTargetInput().getValue());
        Assert.assertEquals("bar", getValueText());
        Assert.assertEquals("bar", getSignalValueText());
        Assert.assertEquals("4", getCounterNumber());
    }

    // This simulates internal value change via subclassing or similar
    @Test
    public void changeValueInternally_updatesModelAndSignalValue() {
        open();

        NativeButtonElement changeSignalValue = $(NativeButtonElement.class)
                .id("internal-change-value-button");

        Assert.assertEquals("", getTargetInput().getValue());
        Assert.assertEquals("", getValueText());
        Assert.assertEquals("", getSignalValueText());
        changeSignalValue.click();
        Assert.assertEquals("", getTargetInput().getValue());
        Assert.assertEquals("bar", getValueText());
        Assert.assertEquals("bar", getSignalValueText());
        Assert.assertEquals("1", getCounterNumber());

        // expect no change when clicking again
        changeSignalValue.click();
        Assert.assertEquals("", getTargetInput().getValue());
        Assert.assertEquals("bar", getValueText());
        Assert.assertEquals("bar", getSignalValueText());
        Assert.assertEquals("1", getCounterNumber());
    }

    @Test
    public void changeValueFromClient_updatesSignalValue() {
        open();

        InputTextElement targetInput = getTargetInput();

        Assert.assertEquals("", getValueText());
        Assert.assertEquals("", getSignalValueText());

        targetInput.setValue("foo");
        Assert.assertEquals("foo", getValueText());
        Assert.assertEquals("foo", getSignalValueText());
        Assert.assertEquals("1", getCounterNumber());
    }

    private InputTextElement getTargetInput() {
        return $(InputTextElement.class).id("target");
    }

    private InputTextElement getUppercaseTargetInput() {
        return $(InputTextElement.class).id("target2");
    }

    private String getValueText() {
        return $(DivElement.class).id("value-info").getText()
                .replaceFirst("Value:", "").trim();
    }

    private String getSignalValueText() {
        return $(DivElement.class).id("signal-value-info").getText()
                .replaceFirst("Signal:", "").trim();
    }

    private String getCounterNumber() {
        return $(DivElement.class).id("counter").getText()
                .replaceFirst("ValueChange #", "");
    }
}
