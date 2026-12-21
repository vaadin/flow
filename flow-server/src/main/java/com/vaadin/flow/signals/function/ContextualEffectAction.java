/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.function;

import java.io.Serializable;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.signals.EffectContext;
import com.vaadin.flow.signals.Signal;

/**
 * Represents a context-aware action to be executed as a signal effect. The
 * action receives an {@link EffectContext} that provides information about why
 * the effect is running, such as whether it is the initial execution or whether
 * the change originated from a background context.
 * <p>
 * Signal effects automatically track dependencies on all signals that are read
 * during the action execution. When any of those signals change, the action is
 * re-run with updated dependencies.
 *
 * @see Signal#effect(Component, ContextualEffectAction)
 * @see EffectContext
 * @since 25.1
 */
@FunctionalInterface
public interface ContextualEffectAction extends Serializable {
    /**
     * Executes the effect action with the given context, automatically tracking
     * signal dependencies.
     *
     * @param context
     *            the effect context providing information about why the effect
     *            is running
     */
    void execute(EffectContext context);
}
