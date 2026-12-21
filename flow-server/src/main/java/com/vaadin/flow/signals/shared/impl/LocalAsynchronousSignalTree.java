/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared.impl;

import java.util.List;

import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.SignalEnvironment;

/**
 * An asynchronous signal tree for single-JVM use that dispatches
 * {@link #confirm(List)} using the default effect dispatcher from
 * {@link SignalEnvironment}. This makes the behavior consistent with clustered
 * implementations where confirmation happens asynchronously.
 * 
 * @since 25.1
 */
public class LocalAsynchronousSignalTree extends AsynchronousSignalTree {

    @Override
    protected void submit(List<SignalCommand> commands) {
        SignalEnvironment.getDefaultEffectDispatcher()
                .execute(() -> confirm(commands));
    }
}
