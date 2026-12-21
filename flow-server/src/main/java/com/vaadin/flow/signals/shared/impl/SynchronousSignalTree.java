/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared.impl;

import java.util.Map;
import java.util.Objects;

import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.SignalCommand;

/**
 * A signal tree that immediately confirms commands without waiting for an
 * external system to determine command ordering. This means that
 * {@link #confirmed()} and {@link #submitted()} return the same value. This
 * type of tree is intended for signals that are used only within a single JVM.
 * 
 * @since 25.1
 */
public class SynchronousSignalTree extends SignalTree {

    /**
     * Creates a new synchronous signal tree.
     *
     * @param computedSignal
     *            <code>true</code> if the tree is used for backing a computed
     *            signal, <code>false</code> if it's a standalone tree
     */
    public SynchronousSignalTree(boolean computedSignal) {
        super(computedSignal ? Type.COMPUTED : Type.SYNCHRONOUS);
    }

    private Snapshot snapshot = new Snapshot(id(), false);

    @Override
    public Snapshot confirmed() {
        return Objects.requireNonNull(getWithLock(() -> snapshot));
    }

    @Override
    public Snapshot submitted() {
        return confirmed();
    }

    @Override
    public PendingCommit prepareCommit(CommandsAndHandlers changes) {
        assert hasLock();

        Snapshot oldSnapshot = snapshot;

        MutableTreeRevision builder = new MutableTreeRevision(snapshot);
        Map<Id, CommandResult> results = builder
                .applyAndGetResults(changes.getCommands());

        boolean valid = changes.getCommands().stream()
                .map(SignalCommand::commandId).map(results::get)
                .allMatch(CommandResult::accepted);

        return new PendingCommit() {
            @Override
            public boolean canCommit() {
                assert hasLock();
                return valid;
            }

            @Override
            public void applyChanges() {
                assert hasLock();
                assert valid;

                snapshot = new Snapshot(builder);
            }

            @Override
            public void publishChanges() {
                assert hasLock();
                assert valid;

                notifyObservers(oldSnapshot, snapshot);
                changes.notifyResultHandlers(results);

                notifyProcessedCommandSubscribers(changes.getCommands(),
                        results);
            }

            @Override
            public void markAsAborted() {
                var rejected = CommandResult.rejectAll(results,
                        "Transaction aborted");
                changes.notifyResultHandlers(rejected);

                notifyProcessedCommandSubscribers(changes.getCommands(),
                        rejected);
            }
        };
    }
}
