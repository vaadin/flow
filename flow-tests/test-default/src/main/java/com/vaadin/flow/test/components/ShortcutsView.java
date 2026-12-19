/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.test.components;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.KeyModifier;
import com.vaadin.flow.component.ShortcutRegistration;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.router.Route;

@Route("shortcuts")
public class ShortcutsView extends Div {

    private Paragraph invisibleP = new Paragraph("invisible");
    private boolean attached = false;

    private ShortcutRegistration flipFloppingRegistration;

    public ShortcutsView() {
        Paragraph blur = new Paragraph();
        blur.setId("blur");
        Input actual = new Input();
        actual.setId("actual");
        actual.setValue("testing...");

        add(actual, blur);

        // clickShortcutWorks
        NativeButton button = new NativeButton();
        button.setId("button");
        button.setText("Button triggered by Alt + B");
        button.addClickListener(e -> actual.setValue("button"));
        button.addClickShortcut(Key.KEY_B, KeyModifier.ALT);

        // focusShortcutWorks
        Input input = new Input();
        input.setId("input");
        input.setValue("Got focus by Alt + F");
        input.addFocusShortcut(Key.KEY_F, KeyModifier.ALT);

        // shortcutsOnlyWorkWhenComponentIsVisible
        UI.getCurrent().addShortcutListener(() -> {
            invisibleP.setVisible(!invisibleP.isVisible());
            actual.setValue("toggled!");
        }, Key.KEY_I, KeyModifier.ALT);

        Shortcuts
                .addShortcutListener(invisibleP,
                        () -> actual.setValue("invisibleP"), Key.KEY_V)
                .withAlt();

        add(button, input, invisibleP);

        // shortcutOnlyWorksWhenComponentIsEnabled
        NativeButton disabledButton = new NativeButton();
        disabledButton.addClickListener(event -> {
            actual.setValue("DISABLED CLICKED");
            disabledButton.setEnabled(false);
        });
        disabledButton.addClickShortcut(Key.KEY_U, KeyModifier.SHIFT,
                KeyModifier.CONTROL);

        add(disabledButton);

        // DisabledUpdateMode.ALWAYS makes shortcut work when component is
        // disabled
        NativeButton disabledButtonWithAlwaysMode = new NativeButton();
        disabledButtonWithAlwaysMode.setEnabled(false);
        disabledButtonWithAlwaysMode.addClickListener(event -> {
            actual.setValue("DISABLED CLICKED");
        });
        disabledButtonWithAlwaysMode
                .addClickShortcut(Key.KEY_P, KeyModifier.SHIFT,
                        KeyModifier.CONTROL)
                .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);

        add(disabledButtonWithAlwaysMode);

        // listenOnScopesTheShortcut
        Div subview = new Div();
        subview.setId("subview");

        Input focusTarget = new Input();
        focusTarget.setId("focusTarget");
        focusTarget.setValue("Listening to Alt + S when it gets focus");

        subview.add(focusTarget);

        Shortcuts.addShortcutListener(subview, () -> actual.setValue("subview"),
                Key.KEY_S, KeyModifier.ALT).listenOn(subview);

        add(subview);

        // multipleListenOnScopesTheShortcut
        Paragraph multipleListenOnDesc = new Paragraph(
                "Alt+H on either of the three following inputs triggers a shortcut.");
        Input listenOn1 = new Input();
        listenOn1.setId("listenOn1");
        Input listenOn2 = new Input();
        listenOn2.setId("listenOn2");
        Input listenOn3 = new Input();
        listenOn3.setId("listenOn3");

        Shortcuts
                .addShortcutListener(subview,
                        () -> actual.setValue(
                                "Alt+H triggered on one of the listenOns"),
                        Key.KEY_H, KeyModifier.ALT)
                .listenOn(listenOn1, listenOn2, listenOn3);

        add(listenOn1, listenOn2, listenOn3);

        // shortcutsOnlyWorkWhenComponentIsAttached
        Paragraph attachable = new Paragraph("attachable");
        attachable.setId("attachable");

        Shortcuts
                .addShortcutListener(attachable,
                        () -> actual.setValue("attachable"), Key.KEY_A)
                .withAlt();

        UI.getCurrent().addShortcutListener(() -> {
            attached = !attached;
            if (attached) {
                add(attachable);
            } else {
                remove(attachable);
            }
            actual.setValue("toggled!");
        }, Key.KEY_Y, KeyModifier.ALT);

        // modifyingShortcutShouldChangeShortcutEvent
        flipFloppingRegistration = UI.getCurrent()
                .addShortcutListener(event -> {
                    if (event.getKeyModifiers().contains(KeyModifier.ALT)) {
                        actual.setValue("Alt");
                        flipFloppingRegistration
                                .withModifiers(KeyModifier.SHIFT);
                    } else if (event.getKeyModifiers()
                            .contains(KeyModifier.SHIFT)) {
                        actual.setValue("Shift");
                        flipFloppingRegistration.withModifiers(KeyModifier.ALT);
                    } else {
                        actual.setValue("Failed");
                    }

                }, Key.KEY_G, KeyModifier.ALT);

        // clickShortcutAllowsKeyDefaults: the inputs send their value only on
        // change, which the browser fires for an Enter it is allowed to handle
        Div wrapper1 = new Div();
        Div wrapper2 = new Div();
        final ChangeSyncedInput clickInput1 = new ChangeSyncedInput(
                "click-input-1");

        final ChangeSyncedInput clickInput2 = new ChangeSyncedInput(
                "click-input-2");

        NativeButton clickButton1 = new NativeButton("CB1",
                event -> actual.setValue("click: " + clickInput1.getValue()));
        clickButton1.addClickShortcut(Key.ENTER).listenOn(wrapper1);

        NativeButton clickButton2 = new NativeButton("CB2",
                event -> actual.setValue("click: " + clickInput2.getValue()));
        ShortcutRegistration reg = clickButton2.addClickShortcut(Key.ENTER)
                .listenOn(wrapper2);
        // this matches the default of other shortcuts but changes
        // the default of the click shortcut
        reg.setBrowserDefaultAllowed(false);

        wrapper1.add(clickInput1, clickButton1);
        wrapper2.add(clickInput2, clickButton2);
        add(wrapper1, wrapper2);

        // clickShortcutWithMultipleListenOnAllowsKeyDefaults
        Div wrapper3 = new Div();
        final ChangeSyncedInput clickInput3 = new ChangeSyncedInput(
                "click-input-3");

        final ChangeSyncedInput clickInput4 = new ChangeSyncedInput(
                "click-input-4");

        NativeButton clickButton3 = new NativeButton("CB3",
                event -> actual.setValue("click3: " + clickInput3.getValue()
                        + "," + clickInput4.getValue()));
        clickButton3.addClickShortcut(Key.ENTER).listenOn(clickInput3,
                clickInput4);

        wrapper3.add(clickInput3, clickInput4, clickButton3);
        add(wrapper3);

        Div wrapper4 = new Div();
        final ChangeSyncedInput clickInput5 = new ChangeSyncedInput(
                "click-input-5");

        final ChangeSyncedInput clickInput6 = new ChangeSyncedInput(
                "click-input-6");

        final ChangeSyncedInput clickInput7 = new ChangeSyncedInput(
                "click-input-7");

        NativeButton clickButton4 = new NativeButton("CB4",
                event -> actual.setValue("click4: " + clickInput5.getValue()
                        + "," + clickInput6.getValue()));
        clickButton4.addClickShortcut(Key.ENTER)
                .listenOn(clickInput5, clickInput6)
                // sets setResetFocusOnActiveElement
                // to true and this will cause input value change being
                // triggered no matter what
                // setBrowserDefaultAllowed is.
                .resetFocusOnActiveElement().setBrowserDefaultAllowed(false);

        NativeButton clickButton5 = new NativeButton("CB5",
                event -> actual.setValue("click5: " + clickInput7.getValue()));
        reg = clickButton5.addClickShortcut(Key.ENTER).listenOn(clickInput7);
        // this matches the default of other shortcuts but changes
        // the default of the click shortcut
        reg.setBrowserDefaultAllowed(false);

        wrapper4.add(clickInput5, clickInput6, clickInput7, clickButton4,
                clickButton5);
        add(wrapper4);

        // removingShortcutCleansJavascriptEventSettingsItUsed
        AtomicReference<ShortcutRegistration> removalAtomicReference = new AtomicReference<>();
        final Input removalInput = new Input(ValueChangeMode.EAGER);
        removalInput.setId("removal-input");
        ShortcutRegistration removalRegistration = Shortcuts
                .addShortcutListener(removalInput, () -> {
                    removalInput
                            .setValue(removalInput.getValue().toUpperCase());
                    removalAtomicReference.get().remove();
                }, Key.KEY_D);
        removalAtomicReference.set(removalRegistration);
        add(removalInput);

        // bindingShortcutToSameKeyWithDifferentModifiers_shouldNot_triggerTwice
        AtomicInteger oCounter = new AtomicInteger(0);
        AtomicInteger oShiftCounter = new AtomicInteger(0);
        AtomicInteger oAltCounter = new AtomicInteger(0);
        UI.getCurrent()
                .addShortcutListener(
                        () -> actual.setValue("" + oCounter.incrementAndGet()
                                + oShiftCounter.get() + oAltCounter.get()),
                        Key.KEY_O);
        UI.getCurrent()
                .addShortcutListener(() -> actual.setValue("" + oCounter.get()
                        + oShiftCounter.incrementAndGet() + oAltCounter.get()),
                        Key.KEY_O, KeyModifier.SHIFT);
        UI.getCurrent().addShortcutListener(
                () -> actual.setValue("" + oCounter.get() + oShiftCounter.get()
                        + oAltCounter.incrementAndGet()),
                Key.KEY_O, KeyModifier.ALT);
    }

    /**
     * A text input that sends its value only on the {@code change} event and,
     * unlike {@link Input}, not before a keyboard shortcut.
     */
    @Tag(Tag.INPUT)
    private static class ChangeSyncedInput extends Component {

        ChangeSyncedInput(String id) {
            setId(id);
            getElement().setAttribute("type", "text");
            getElement().addPropertyChangeListener("value", "change", event -> {
            });
        }

        String getValue() {
            return getElement().getProperty("value", "");
        }
    }
}
