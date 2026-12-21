/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.tests.server.component;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;

/**
 * Serializable test component using ComponentEffect and local signal.
 */
@Tag("div")
class SerializedLocalSignalComponent extends Component {
    int effectExecutionCounter = 0;
    ValueSignal<String> signal;
    Registration registration;

    SerializedLocalSignalComponent(ValueSignal<String> signal) {
        this.signal = signal;

        registration = Signal.effect(this, () -> {
            signal.get();
            effectExecutionCounter++;
        });

        getElement().bindText(signal);
        getElement().bindAttribute("attr", signal);
        getElement().bindProperty("prop", signal, null);
        getElement().bindEnabled(
                signal.map(value -> value != null && !value.isEmpty()));
        getElement().bindVisible(Signal.computed(() -> signal.get() != null));

        // Use updater helper for explicit two-way binding
        getElement().bindProperty("two-way-prop",
                signal.map(str -> str + "!!!"),
                signal.updater((str, value) -> value.replace("!!!", "")));

        // sync property from the client
        getElement().addPropertyChangeListener("two-way-prop",
                "two-way-prop-changed", e -> {
                });
    }

}
