/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import com.vaadin.flow.component.html.testbench.DivElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

public class ElementPropertySignalBindingIT extends ChromeBrowserTest {

    @Before
    public void setUp() {
        open();
    }

    @Test
    public void checkInitialPropertyValue_modifyPropertyValue_checkModifiedValue() {
        WebElement resultElement = findElement(
                By.id(ElementPropertySignalBindingView.RESULT_DIV_ID));
        WebElement signalValueElement = findElement(
                By.id(ElementPropertySignalBindingView.SIGNAL_VALUE_DIV_ID));
        WebElement listenerCountElement = findElement(
                By.id(ElementPropertySignalBindingView.LISTENER_COUNT_DIV_ID));

        Assert.assertEquals(ElementPropertySignalBindingView.TEST_PROPERTY_NAME
                + " changed to: foo", resultElement.getText());
        Assert.assertEquals("Signal value: foo", signalValueElement.getText());
        Assert.assertEquals(String.valueOf(1), listenerCountElement.getText());

        $(DivElement.class).id(ElementPropertySignalBindingView.TARGET_DIV_ID)
                .setProperty(
                        ElementPropertySignalBindingView.TEST_PROPERTY_NAME,
                        "changed-value");
        $(DivElement.class).id(ElementPropertySignalBindingView.TARGET_DIV_ID)
                .dispatchEvent("change");

        // change value and trigger event
        Assert.assertEquals(
                ElementPropertySignalBindingView.TEST_PROPERTY_NAME
                        + " changed to: changed-value",
                resultElement.getText());
        Assert.assertEquals("Signal value: changed-value",
                signalValueElement.getText());
        Assert.assertEquals(String.valueOf(2), listenerCountElement.getText());

        // trigger event without change
        $(DivElement.class).id(ElementPropertySignalBindingView.TARGET_DIV_ID)
                .dispatchEvent("change");
        Assert.assertEquals(String.valueOf(2), listenerCountElement.getText());
    }

    @Test
    public void computedSignalBound_modifyPropertyValue_shouldThrow() {
        $(DivElement.class)
                .id(ElementPropertySignalBindingView.SHOULD_THROW_TARGET_DIV_ID)
                .setProperty(
                        ElementPropertySignalBindingView.TEST_PROPERTY_NAME,
                        "changed-value");
        $(DivElement.class)
                .id(ElementPropertySignalBindingView.SHOULD_THROW_TARGET_DIV_ID)
                .dispatchEvent("change");

        Assert.assertTrue(
                "Cannot set value on a read-only signal binding. Provide a write callback to enable two-way binding.",
                isInternalErrorNotificationPresent());
    }

    private boolean isInternalErrorNotificationPresent() {
        if (!isElementPresent(By.className("v-system-error"))) {
            return false;
        }
        return findElement(By.className("v-system-error"))
                .getAttribute("innerHTML").contains("Internal error");
    }
}
