/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.SignalBinding;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.signals.Signal;

/**
 * A component which supports a placeholder.
 * <p>
 * A placeholder is a text that should be displayed in the input element, when
 * the user has not entered a value.
 * <p>
 * The default implementations sets the <code>placeholder</code> property for
 * this element. Override all methods in this interface if the placeholder
 * should be set in some other way.
 * 
 * @since 24.3
 */
public interface HasPlaceholder extends HasElement {
    /**
     * Sets the placeholder text that should be displayed in the input element,
     * when the user has not entered a value
     *
     * @param placeholder
     *            the placeholder text, may be null.
     */
    default void setPlaceholder(String placeholder) {
        getElement().setProperty("placeholder",
                placeholder == null ? "" : placeholder);
    }

    /**
     * The placeholder text that should be displayed in the input element, when
     * the user has not entered a value
     *
     * @return the {@code placeholder} property from the web component. May be
     *         null if not yet set.
     */
    default String getPlaceholder() {
        return getElement().getProperty("placeholder");
    }

    /**
     * Binds a signal's value to the component's placeholder. The placeholder is
     * set immediately with the current signal value when the binding is
     * created, and is kept synchronized with any subsequent signal value
     * changes while the component is in attached state.
     * <p>
     * Passing {@code null} as the {@code signal} removes any existing binding
     * for the given placeholder. When unbinding, the current placeholder is
     * left unchanged.
     * <p>
     * While a binding for the placeholder is active, any attempt to set the
     * placeholder manually throws
     * {@link com.vaadin.flow.signals.BindingActiveException}. The same happens
     * when trying to bind a new signal while one is already bound.
     * <p>
     * When the component is in the detached state, signal value changes have no
     * effect.
     *
     * @param placeholderSignal
     *            the signal to bind, not <code>null</code>
     * @throws com.vaadin.flow.signals.BindingActiveException
     *             thrown when there is already an existing binding
     * @see #setPlaceholder(String)
     * @see Element#bindProperty(String, Signal, SerializableConsumer)
     *
     * @since 25.1
     */
    default SignalBinding<String> bindPlaceholder(
            Signal<String> placeholderSignal) {
        return getElement().bindProperty("placeholder", placeholderSignal,
                null);
    }
}
