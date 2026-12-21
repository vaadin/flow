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
import com.vaadin.flow.signals.shared.SharedValueSignal;

/**
 * Serializable test component using ComponentEffect and shared signal.
 */
@Tag("div")
public class SerializedSharedSignalComponent extends Component {
    int effectExecutionCounter = 0;
    SharedValueSignal<String> signal;
    Registration registration;

    SerializedSharedSignalComponent(SharedValueSignal<String> signal) {
        this.signal = signal;

        registration = Signal.effect(this, () -> {
            signal.get();
            effectExecutionCounter++;
        });
    }
}
