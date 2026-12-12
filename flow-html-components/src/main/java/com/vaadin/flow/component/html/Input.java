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
package com.vaadin.flow.component.html;

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.component.AbstractSinglePropertyField;
import com.vaadin.flow.component.Focusable;
import com.vaadin.flow.component.HasAriaLabel;
import com.vaadin.flow.component.HasPlaceholder;
import com.vaadin.flow.component.HasSize;
import com.vaadin.flow.component.HasStyle;
import com.vaadin.flow.component.InputMode;
import com.vaadin.flow.component.PropertyDescriptor;
import com.vaadin.flow.component.PropertyDescriptors;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.data.value.HasValueChangeMode;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.shared.Registration;

/**
 * Component representing an <code>&lt;input&gt;</code> element.
 * <p>
 * An empty form field. The type attribute selects the control (text, checkbox,
 * and so on).
 * <p>
 * When a keyboard shortcut is triggered while the input has focus, the input
 * sends its value to the server before the shortcut listener runs. After that,
 * it sends its value again when it loses focus. This happens in every value
 * change mode, unless synchronization is turned off with
 * {@code setValueChangeMode(null)}. So in {@link ValueChangeMode#ON_CHANGE
 * ON_CHANGE} or {@link ValueChangeMode#ON_BLUR ON_BLUR} mode, a value change
 * event can fire while the input still has focus, or on blur without a native
 * {@code change} event. See
 * {@link com.vaadin.flow.component.ShortcutRegistration}.
 *
 * @see <a href=
 *      "https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/input">MDN:
 *      &lt;input&gt;</a>
 * @author Vaadin Ltd
 * @since 1.0
 */
@Tag(Tag.INPUT)
public class Input extends AbstractSinglePropertyField<Input, String>
        implements Focusable<Input>, HasSize, HasStyle, HasValueChangeMode,
        HasAriaLabel, HasPlaceholder {

    private static final PropertyDescriptor<String, String> placeholderDescriptor = PropertyDescriptors
            .attributeWithDefault("placeholder", "");

    private static final PropertyDescriptor<String, String> typeDescriptor = PropertyDescriptors
            .attributeWithDefault("type", "text");

    /** The value change timeout in milliseconds. */
    private int valueChangeTimeout = DEFAULT_CHANGE_TIMEOUT;

    /** The value change mode currently applied to the element. */
    private ValueChangeMode currentMode;

    /** Synchronizes the value right before a keyboard shortcut is sent. */
    private Registration shortcutSyncRegistration;

    /**
     * Creates a new input without any specific type, with
     * {@link ValueChangeMode#ON_CHANGE ON_CHANGE} value change mode.
     */
    public Input() {
        this(ValueChangeMode.ON_CHANGE);
    }

    /**
     * Creates a new input without any specific type.
     *
     * @param valueChangeMode
     *            initial value change mode, or <code>null</code> to disable the
     *            value synchronization
     * @since 2.0
     */
    public Input(ValueChangeMode valueChangeMode) {
        super("value", "", false);
        setValueChangeMode(valueChangeMode);
    }

    public void setPlaceholder(String placeholder) {
        set(placeholderDescriptor, placeholder);
    }

    public String getPlaceholder() {
        return get(placeholderDescriptor);
    }

    /**
     * Sets the type of this input.
     *
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/HTML/Element/input">
     *      Overview of supported type values</a>
     *
     * @param type
     *            the type, not <code>null</code>
     */
    public void setType(String type) {
        set(typeDescriptor, type);
    }

    /**
     * Gets the type of this input.
     *
     * @return the input type, by default "text"
     */
    public String getType() {
        return get(typeDescriptor);
    }

    /**
     * Sets the name of this input. A {@link NativeForm} only submits the value
     * of an input that has a name, and sends it under that name.
     *
     * @param name
     *            the name, or {@code null} to remove the attribute
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/input#name">The
     *      name attribute (MDN)</a>
     * @since 25.4
     */
    public void setName(@Nullable String name) {
        getElement().setAttribute("name", name);
    }

    /**
     * Gets the name of this input.
     *
     * @return the name, or {@code null} if not set
     * @see #setName(String)
     * @since 25.4
     */
    public @Nullable String getName() {
        return getElement().getAttribute("name");
    }

    /**
     * Sets the autocomplete hint of this input, which tells the browser and
     * password managers what kind of value the field expects, such as
     * {@code "username"}, {@code "current-password"}, {@code "new-password"},
     * {@code "email"} or {@code "off"}.
     *
     * @param autocomplete
     *            the space-separated autocomplete tokens, or {@code null} to
     *            remove the attribute
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Attributes/autocomplete">The
     *      autocomplete attribute (MDN)</a>
     * @since 25.4
     */
    public void setAutocomplete(@Nullable String autocomplete) {
        getElement().setAttribute("autocomplete", autocomplete);
    }

    /**
     * Gets the autocomplete hint of this input.
     *
     * @return the autocomplete tokens, or {@code null} if not set
     * @see #setAutocomplete(String)
     * @since 25.4
     */
    public @Nullable String getAutocomplete() {
        return getElement().getAttribute("autocomplete");
    }

    /**
     * Sets the {@link InputMode} that hints at the type of virtual keyboard to
     * display when the user interacts with the field on a mobile device. If not
     * set, the browser defaults to {@link InputMode#TEXT}.
     *
     * @param inputMode
     *            the {@code inputmode} value, or {@code null} to unset
     * @see <a href=
     *      "https://developer.mozilla.org/en-US/docs/Web/HTML/Global_attributes/inputmode">The
     *      inputmode global attribute (MDN)</a>
     * @since 25.3
     */
    public void setInputMode(InputMode inputMode) {
        getElement().setAttribute("inputmode",
                inputMode == null ? null : inputMode.getValue());
    }

    /**
     * Gets the {@link InputMode} of this input.
     *
     * @return the {@code inputmode} value, or {@code null} if not set
     * @see #setInputMode(InputMode)
     * @since 25.3
     */
    public InputMode getInputMode() {
        String inputMode = getElement().getAttribute("inputmode");
        if (inputMode == null || inputMode.isEmpty()) {
            return null;
        }
        return InputMode.valueOf(inputMode.toUpperCase());
    }

    @Override
    public ValueChangeMode getValueChangeMode() {
        return currentMode;
    }

    @Override
    public void setValueChangeMode(ValueChangeMode valueChangeMode) {
        currentMode = valueChangeMode;
        setSynchronizedEvent(
                ValueChangeMode.eventForMode(valueChangeMode, "input"));
        applyChangeTimeout();
        updateShortcutSync();
    }

    /*
     * A keyboard shortcut listener should see what the user has typed. In
     * ON_CHANGE and ON_BLUR mode the value would otherwise be sent only when
     * the input loses focus or the user commits it. The listener does not
     * depend on the mode, so it is kept in every mode instead of being replaced
     * whenever the mode changes.
     */
    private void updateShortcutSync() {
        if (currentMode == null && shortcutSyncRegistration != null) {
            shortcutSyncRegistration.remove();
            shortcutSyncRegistration = null;
        } else if (currentMode != null && shortcutSyncRegistration == null) {
            shortcutSyncRegistration = getElement()
                    .addEventListener("vaadin-sync", event -> {
                    }).synchronizeProperty("value");
        }
    }

    @Override
    public void setValueChangeTimeout(int valueChangeTimeout) {
        this.valueChangeTimeout = valueChangeTimeout;
        applyChangeTimeout();
    }

    /**
     * {@inheritDoc}
     *
     * The default value is {@link HasValueChangeMode#DEFAULT_CHANGE_TIMEOUT}.
     *
     * @since 2.0
     */
    @Override
    public int getValueChangeTimeout() {
        return valueChangeTimeout;
    }

    private void applyChangeTimeout() {
        ValueChangeMode.applyChangeTimeout(currentMode, valueChangeTimeout,
                getSynchronizationRegistration());
    }
}
