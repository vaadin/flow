/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.trigger.internal;

import java.util.Objects;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;

/**
 * Reads a JavaScript property from a target component's root element at the
 * moment a trigger fires.
 * <p>
 * Common targets and properties:
 * <ul>
 * <li>{@code TextField.value} →
 * {@code new PropertyInput<>(textField, "value", String.class)}
 * <li>{@code Checkbox.checked} →
 * {@code new PropertyInput<>(checkbox, "checked", Boolean.class)}
 * </ul>
 *
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @param <T>
 *            the runtime type of the value produced
 * @since 25.2
 */
public class PropertyInput<T> extends Action.Input<T> {

    private final Element target;
    private final String propertyName;

    /**
     * Creates a property input that reads the given JS property from the given
     * target component.
     *
     * @param target
     *            the component to read from, not {@code null}
     * @param propertyName
     *            the JS property name, not {@code null}
     * @param valueType
     *            runtime type of the produced value, not {@code null}
     */
    public PropertyInput(Component target, String propertyName,
            Class<T> valueType) {
        this.target = Objects.requireNonNull(target).getElement();
        this.propertyName = Objects.requireNonNull(propertyName);
        Objects.requireNonNull(valueType);
    }

    @Override
    public JsFunction toJs(Trigger trigger) {
        // Both target (Element) and propertyName (String) are JsFunction
        // captures — JsFunction's wire encoding handles Element-to-DOM-ref
        // mapping and JSON-quotes the property name.
        return JsFunction.of("return $0[$1]", target, propertyName);
    }
}
