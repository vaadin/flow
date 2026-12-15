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
package com.vaadin.flow.signals.shared.impl;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.SignalCommand;

/**
 * A signal tree that submits commands to an event log and asynchronously waits
 * for external confirmation before completing handling of the command. This
 * means that {@link #submitted} may contain changes that are not yet in
 * {@link #confirmed} and might never end up there if a concurrent change causes
 * a conflict. This type of tree is intended for signals that are synchronized
 * across a cluster.
 * <p>
 * At most one batch of commands is submitted at a time. Commands applied while
 * waiting for confirmation are collected and submitted together once the
 * previous batch has been confirmed. This ensures that commands from this tree
 * are confirmed in the order they were applied regardless of how the submission
 * is delivered.
 * 
 * @since 25.1
 */
public abstract class AsynchronousSignalTree extends SignalTree {
    private final CommandsAndHandlers unconfirmedCommands = new CommandsAndHandlers();

    private Snapshot confirmed = new Snapshot(id(), true);

    private Snapshot submitted = new Snapshot(id(), true);

    /*
     * Ids of the submitted commands that are not yet confirmed. Nothing more is
     * submitted until this is empty.
     */
    private Set<Id> inFlightCommandIds = new HashSet<>();

    /*
     * Commands that have been applied but not yet submitted, in the order they
     * were applied.
     */
    private final List<SignalCommand> queuedCommands = new ArrayList<>();

    /**
     * Creates a new asynchronous signal tree.
     */
    protected AsynchronousSignalTree() {
        super(Type.ASYNCHRONOUS);
    }

    /**
     * Submits a sequence of commands to the event log. It is expected that the
     * same sequence of commands will eventually be passed back to
     * {@link #confirm(List)}. No further commands are submitted until that has
     * happened.
     * <p>
     * Every submitted command must be passed back to {@link #confirm(List)}
     * exactly once. If a command is lost or dropped, the tree keeps waiting for
     * it and no later changes from this tree are submitted. The commands may be
     * confirmed in several smaller lists, but in the submitted order.
     * <p>
     * The list may contain commands from several separate changes that were
     * applied while the previous list was waiting for confirmation. There is no
     * limit on its size, so an implementation with a size limit for a single
     * message should split the list into several messages.
     * <p>
     * This method is called while holding the tree lock, either from the thread
     * that applied a change or from {@link #confirm(List)} to submit changes
     * that were applied while waiting for the previous confirmation. In the
     * latter case, it runs on the thread that delivers the confirmation, so
     * anything that depends on the current thread, such as the current
     * {@link com.vaadin.flow.server.VaadinService}, may differ from the thread
     * that applied the change. It should not block while waiting for the
     * commands to be confirmed.
     * <p>
     * Throwing an exception from this method is taken to mean that none of the
     * commands were handed to the event log, unless all of them have already
     * been passed to {@link #confirm(List)} before the exception is thrown. The
     * commands are then kept and submitted again together with the next applied
     * change or with the next call to {@link #confirm(List)}, and the exception
     * is rethrown to the caller. An implementation that might already have
     * delivered the commands when a later step fails, or that has passed only
     * some of them to {@link #confirm(List)}, must therefore not throw, since
     * that would cause the same commands to be submitted twice.
     *
     * @param commands
     *            the list of commands to submit, not <code>null</code>
     */
    protected abstract void submit(List<SignalCommand> commands);

    /**
     * Adds a sequence of commands to the confirmed snapshot. The commands might
     * originate from this tree instance through {@link #submit(List)} or from a
     * different tree in the same cluster that uses the same underlying event
     * log. Any remaining commands that have been submitted but not yet
     * confirmed will be re-applied on top of the new confirmed state.
     *
     * @param commands
     *            the sequence of confirmed commands, not <code>null</code>
     */
    public void confirm(List<SignalCommand> commands) {
        runWithLock(() -> {
            commands.forEach(
                    command -> inFlightCommandIds.remove(command.commandId()));

            /*
             * Also submits commands that were put back in the queue after a
             * failed submit, so that they are not stuck until the next applied
             * change
             */
            runThenSubmitQueued(() -> applyConfirmed(commands));
        });
    }

    /*
     * Submits queued commands even if the action throws, since the queue is
     * otherwise only submitted again when the next change is applied. If both
     * fail, the action's exception is thrown with the other one attached.
     * Errors are included since an AssertionError from application code
     * shouldn't leave the queue unsubmitted either; they are always rethrown.
     */
    private void runThenSubmitQueued(Runnable action) {
        try {
            action.run();
        } catch (Exception | Error e) { // NOSONAR always rethrown
            try {
                submitQueuedCommandsIfIdle();
            } catch (Exception | Error submitFailure) { // NOSONAR attached
                e.addSuppressed(submitFailure);
            }
            throw e;
        }

        submitQueuedCommandsIfIdle();
    }

    /*
     * A listener notified while confirming may have applied a change that was
     * already submitted as a new batch
     */
    private void submitQueuedCommandsIfIdle() {
        if (inFlightCommandIds.isEmpty()) {
            submitQueuedCommands();
        }
    }

    private void applyConfirmed(List<SignalCommand> commands) {
        MutableTreeRevision builder = new MutableTreeRevision(confirmed);

        Map<Id, CommandResult> results = builder.applyAndGetResults(commands);

        confirmed = new Snapshot(builder);

        /*
         * Check if the confirmed commands were at the head of
         * unconfirmedCommands. If so, the same commands were already applied
         * during latency compensation with the same results, so submitted
         * doesn't change and we can skip re-applying and notifying observers.
         */
        boolean confirmedFromHead = wereAtHead(
                unconfirmedCommands.getCommands(), commands);

        // Remove any pending commands that are now confirmed from the queue
        unconfirmedCommands.removeHandledCommands(results.keySet());

        Snapshot oldSubmitted = submitted;

        if (confirmedFromHead) {
            // submitted doesn't change so no need to rebuild or notify
        } else if (!unconfirmedCommands.isEmpty()) {
            // Re-apply pending commands that remain in the queue
            builder.apply(unconfirmedCommands.getCommands());

            submitted = new Snapshot(builder);
        } else {
            submitted = confirmed;
        }

        if (!confirmedFromHead) {
            notifyObservers(oldSubmitted, submitted);
        }

        unconfirmedCommands.notifyResultHandlers(results, commands);

        notifyProcessedCommandSubscribers(commands, results);
    }

    private void submitQueuedCommands() {
        assert hasLock();

        if (queuedCommands.isEmpty()) {
            return;
        }

        List<SignalCommand> batch = List.copyOf(queuedCommands);
        queuedCommands.clear();

        Set<Id> batchIds = new HashSet<>();
        batch.forEach(command -> batchIds.add(command.commandId()));
        inFlightCommandIds = batchIds;

        boolean accepted = false;
        try {
            submit(batch);
            accepted = true;
        } finally {
            // Put the batch back to submit it together with the next commands
            if (!accepted && inFlightCommandIds == batchIds
                    && !batchIds.isEmpty()) {
                inFlightCommandIds = new HashSet<>();
                queuedCommands.addAll(0, batch);
            }
        }
    }

    /**
     * Checks whether all confirmed commands appear at the head of the
     * unconfirmed command list. This means the confirmed commands were the
     * first commands submitted to this tree and no reordering or external
     * commands were involved. Uses the top-level command list to determine the
     * count rather than the results key set, since results may also include
     * sub-command IDs from transaction commands.
     * <p>
     * When this returns {@code true} and there are additional unconfirmed
     * commands beyond the confirmed ones, submitted still doesn't need to be
     * rebuilt. If unconfirmed was [A, B, C] and confirmed is [A], then the
     * current submitted was built as {@code old_confirmed + A + B + C}. After
     * confirming A, the new confirmed is {@code old_confirmed + A}, so
     * rebuilding would give {@code (old_confirmed + A) + B + C} which is the
     * same as the current submitted.
     */
    private static boolean wereAtHead(List<SignalCommand> unconfirmedCommands,
            List<SignalCommand> confirmedCommands) {
        int confirmedCount = confirmedCommands.size();
        if (confirmedCount == 0) {
            return true;
        }
        if (confirmedCount > unconfirmedCommands.size()) {
            return false;
        }
        for (int i = 0; i < confirmedCount; i++) {
            if (!unconfirmedCommands.get(i).commandId()
                    .equals(confirmedCommands.get(i).commandId())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public PendingCommit prepareCommit(CommandsAndHandlers changes) {
        assert hasLock();

        Snapshot oldSnapshot = submitted;

        MutableTreeRevision builder = new MutableTreeRevision(submitted);

        builder.apply(changes.getCommands());

        Snapshot newSnapshot = new Snapshot(builder);

        return new PendingCommit() {
            @Override
            public boolean canCommit() {
                assert hasLock();

                // Can always "commit" since conflicts will be resolved only
                // when confirmed
                return true;
            }

            @Override
            public void applyChanges() {
                assert hasLock();

                unconfirmedCommands.add(changes);
                submitted = newSnapshot;
            }

            @Override
            public void publishChanges() {
                assert hasLock();

                /*
                 * Queue before notifying so that a change committed by an
                 * observer is submitted after this one rather than before it
                 */
                queuedCommands.addAll(changes.getCommands());

                runThenSubmitQueued(
                        () -> notifyObservers(oldSnapshot, newSnapshot));
            }

            @Override
            public void markAsAborted() {
                // Async transactions cannot be aborted
                throw new UnsupportedOperationException();
            }
        };
    }

    @Override
    public Snapshot confirmed() {
        return Objects.requireNonNull(getWithLock(() -> confirmed));
    }

    @Override
    public Snapshot submitted() {
        return Objects.requireNonNull(getWithLock(() -> submitted));
    }
}
