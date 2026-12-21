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
import java.util.Objects;

import com.vaadin.flow.signals.SignalCommand;

/**
 * Validates whether a signal command is allowed to be executed on a signal.
 * Used to enforce access control, readonly constraints, or custom business
 * rules.
 * <p>
 * Validators can be composed using the {@link #and(CommandValidator)} method to
 * require multiple validation rules to pass.
 * 
 * @since 25.1
 */
@FunctionalInterface
public interface CommandValidator extends Serializable {
    /**
     * A validator that accepts all commands without restriction.
     */
    CommandValidator ACCEPT_ALL = command -> true;

    /**
     * A validator that rejects all commands, making the signal readonly.
     */
    CommandValidator REJECT_ALL = command -> false;

    /**
     * Tests whether the given command is valid and should be allowed to
     * execute.
     *
     * @param command
     *            the command to validate, not <code>null</code>
     * @return <code>true</code> if the command is valid, <code>false</code>
     *         otherwise
     */
    boolean isValid(SignalCommand command);

    /**
     * Returns a composed validator that represents a logical AND of this
     * validator and another. Both validators must accept the command for the
     * composed validator to accept it.
     *
     * @param other
     *            the validator to combine with, not <code>null</code>
     * @return a composed validator, not <code>null</code>
     */
    default CommandValidator and(CommandValidator other) {
        Objects.requireNonNull(other);
        return command -> isValid(command) && other.isValid(command);
    }
}
