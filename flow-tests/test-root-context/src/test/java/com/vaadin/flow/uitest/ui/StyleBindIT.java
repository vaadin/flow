/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import org.junit.Test;

import com.vaadin.flow.component.html.testbench.DivElement;
import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.component.html.testbench.SpanElement;
import com.vaadin.flow.testutil.ChromeBrowserTest;

public class StyleBindIT extends ChromeBrowserTest {

    @Test
    public void toggleSignal_updatesBackgroundColor() {
        open("com.vaadin.flow.uitest.ui.StyleBindView");

        DivElement target = $(DivElement.class).id("target");
        NativeButtonElement setRed = $(NativeButtonElement.class).id("set-red");
        NativeButtonElement setGreen = $(NativeButtonElement.class)
                .id("set-green");
        NativeButtonElement setNull = $(NativeButtonElement.class)
                .id("set-null");

        // Initial red
        waitUntil(d -> "rgba(255, 0, 0, 1)"
                .equals(target.getCssValue("background-color")));

        // Change to green
        setGreen.click();
        waitUntil(d -> "rgba(0, 128, 0, 1)"
                .equals(target.getCssValue("background-color")));

        // Clear
        setNull.click();
        // not trying to guess the value of computed CSS when the style property
        // is absent, it may vary depending on the environment
        waitUntil(d -> !"rgba(0, 128, 0, 1)"
                .equals(target.getCssValue("background-color")));

        // Back to red
        setRed.click();
        waitUntil(d -> "rgba(255, 0, 0, 1)"
                .equals(target.getCssValue("background-color")));
    }

    @Test
    public void manualSetRemove_throwsBindingActiveException() {
        open("com.vaadin.flow.uitest.ui.StyleBindView");

        SpanElement status = $(SpanElement.class).id("status");
        NativeButtonElement manualSet = $(NativeButtonElement.class)
                .id("manual-set");
        NativeButtonElement manualRemove = $(NativeButtonElement.class)
                .id("manual-remove");

        manualSet.click();
        waitUntil(d -> "BindingActiveException".equals(status.getText()));

        manualRemove.click();
        waitUntil(d -> "BindingActiveException".equals(status.getText()));
    }

    @Test
    public void manualSetRemove_bindingRemoved_setsAndRemoves() {
        open("com.vaadin.flow.uitest.ui.StyleBindView");

        SpanElement status = $(SpanElement.class).id("status");
        NativeButtonElement manualSet = $(NativeButtonElement.class)
                .id("manual-set");
        NativeButtonElement manualRemove = $(NativeButtonElement.class)
                .id("manual-remove");
        NativeButtonElement removeBinding = $(NativeButtonElement.class)
                .id("remove-binding");

        removeBinding.click();

        manualSet.click();
        waitUntil(d -> "manual-set-ok".equals(status.getText()));

        manualRemove.click();
        waitUntil(d -> "manual-remove-ok".equals(status.getText()));
    }

    @Test
    public void detachAttach_noUpdatesWhileDetached_thenAppliesOnReattach() {
        open("com.vaadin.flow.uitest.ui.StyleBindView");

        DivElement target = $(DivElement.class).id("target");
        NativeButtonElement setGreen = $(NativeButtonElement.class)
                .id("set-green");
        NativeButtonElement detach = $(NativeButtonElement.class).id("detach");
        NativeButtonElement attach = $(NativeButtonElement.class).id("attach");

        // Ensure red initially
        waitUntil(d -> "rgba(255, 0, 0, 1)"
                .equals(target.getCssValue("background-color")));

        // Detach and change to green while detached
        detach.click();
        setGreen.click();

        // While detached, there is no element to read style from. Reattach and
        // expect latest value applied
        attach.click();
        waitUntil(d -> "rgba(0, 128, 0, 1)".equals($(DivElement.class)
                .id("target").getCssValue("background-color")));
    }
}
