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

import com.vaadin.flow.signals.Signal;

/**
 * Represents an action to be executed as a signal effect. The action is run
 * when the effect is created and subsequently run again whenever any signal
 * dependency changes.
 * <p>
 * Signal effects automatically track dependencies on all signals that are read
 * during the action execution. When any of those signals change, the action is
 * re-run with updated dependencies.
 *
 * @see Signal#unboundEffect(EffectAction)
 * @since 25.1
 */
@FunctionalInterface
public interface EffectAction extends Serializable {
    /**
     * Executes the effect action, automatically tracking signal dependencies.
     */
    void execute();
}
