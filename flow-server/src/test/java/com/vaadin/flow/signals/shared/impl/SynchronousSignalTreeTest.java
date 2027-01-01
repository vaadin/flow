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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.StringNode;

import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.Node;
import com.vaadin.flow.signals.Node.Data;
import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.TestUtil;
import com.vaadin.flow.signals.impl.Transaction;
import com.vaadin.flow.signals.shared.SharedListSignal.ListPosition;
import com.vaadin.flow.signals.shared.impl.CommandResult.Accept;
import com.vaadin.flow.signals.shared.impl.CommandResult.Reject;
import com.vaadin.flow.signals.shared.impl.SignalTree.PendingCommit;
import com.vaadin.flow.signals.shared.impl.SignalTree.Type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class SynchronousSignalTreeTest {

    @Test
    void constructor_false_regularSyncTree() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        assertEquals(Type.SYNCHRONOUS, tree.type());
    }

    @Test
    void constructor_true_computedTree() {
        SynchronousSignalTree tree = new SynchronousSignalTree(true);

        assertEquals(Type.COMPUTED, tree.type());
    }

    @Test
    void hasLock_newInstance_notLocked() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        assertFalse(tree.hasLock());
    }

    @Test
    void getWithLock_usesTheLock() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Boolean hasLock = tree.getWithLock(tree::hasLock);

        assertNotNull(hasLock);
        assertTrue(hasLock);
    }

    @Test
    void runWithLock_usesTheLock() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicBoolean hasLock = new AtomicBoolean();

        tree.runWithLock(() -> {
            hasLock.set(tree.hasLock());
        });

        assertTrue(hasLock.get());
    }

    @Test
    void wrapWithLock_usesTheLock() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicBoolean hasLock = new AtomicBoolean();

        var wrapped = tree.wrapWithLock(() -> {
            hasLock.set(tree.hasLock());
        });

        assertFalse(hasLock.get());

        wrapped.run();

        assertTrue(hasLock.get());
    }

    @Test
    void emptyTree_noChanges_hasEmptyRootNode() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Map<Id, Node> nodes = tree.confirmed().nodes();
        assertEquals(1, nodes.size());

        Data root = (Data) nodes.get(Id.ZERO);
        assertNotNull(root);

        assertNull(root.value());
        assertEquals(0, root.listChildren().size());
        assertEquals(0, root.mapChildren().size());
    }

    @Test
    void commit_withoutLock_throws() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        assertThrows(AssertionError.class, () -> {
            tree.prepareCommit(new CommandsAndHandlers());
        });
    }

    @Test
    void commit_acceptableCommand_changeAppliedAndPublished() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        tree.getLock().lock();
        try {
            AtomicReference<CommandResult> result = new AtomicReference<>();

            PendingCommit commit = tree.prepareCommit(new CommandsAndHandlers(
                    TestUtil.writeRootValueCommand(), result::set));

            assertNull(TestUtil.readConfirmedRootValue(tree));
            assertNull(result.get());

            assertTrue(commit.canCommit());

            commit.applyChanges();

            assertNotNull(TestUtil.readConfirmedRootValue(tree));
            assertSame(tree.confirmed(), tree.submitted());
            assertNull(result.get());

            commit.publishChanges();
            assertInstanceOf(Accept.class, result.get());
        } finally {
            tree.getLock().unlock();
        }
    }

    @Test
    void commit_failingCommand_cannotCommitAndErrorReported() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        tree.getLock().lock();
        try {
            AtomicReference<CommandResult> result = new AtomicReference<>();

            PendingCommit commit = tree.prepareCommit(new CommandsAndHandlers(
                    TestUtil.failingCommand(), result::set));

            assertNull(result.get());
            assertFalse(commit.canCommit());

            commit.markAsAborted();

            assertInstanceOf(Reject.class, result.get());
        } finally {
            tree.getLock().unlock();
        }
    }

    @Test
    void commit_failingCommand_applyAndPublishTrows() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        tree.getLock().lock();
        try {
            PendingCommit commit = tree.prepareCommit(new CommandsAndHandlers(
                    TestUtil.failingCommand(), ignore -> {
                    }));

            assertThrows(AssertionError.class, commit::applyChanges);

            assertThrows(AssertionError.class, commit::publishChanges);
        } finally {
            tree.getLock().unlock();
        }
    }

    @Test
    void apply_multipleAcceptableCommands_allApplied() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        tree.getLock().lock();
        try {
            Id a = Id.random();
            AtomicReference<CommandResult> aResult = new AtomicReference<>();
            Id b = Id.random();
            AtomicReference<CommandResult> bResult = new AtomicReference<>();

            PendingCommit commit = tree.prepareCommit(new CommandsAndHandlers(
                    List.of(new SignalCommand.SetCommand(a, Id.ZERO,
                            new DoubleNode(41)),
                            new SignalCommand.IncrementCommand(b, Id.ZERO, 1)),
                    Map.of(a, aResult::set, b, bResult::set)));

            commit.applyChanges();
            commit.publishChanges();

            assertInstanceOf(Accept.class, aResult.get());
            assertInstanceOf(Accept.class, bResult.get());
            assertEquals(new DoubleNode(42),
                    TestUtil.readConfirmedRootValue(tree));
        } finally {
            tree.getLock().unlock();
        }
    }

    @Test
    void apply_secondCommandInvalidBecauseOfFirst_noneApplied() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        tree.getLock().lock();
        try {
            Id a = Id.random();
            AtomicReference<CommandResult> aResult = new AtomicReference<>();
            Id b = Id.random();
            AtomicReference<CommandResult> bResult = new AtomicReference<>();

            PendingCommit commit = tree.prepareCommit(new CommandsAndHandlers(
                    List.of(new SignalCommand.SetCommand(a, Id.ZERO,
                            new StringNode("text")),
                            new SignalCommand.IncrementCommand(b, Id.ZERO, 1)),
                    Map.of(a, aResult::set, b, bResult::set)));

            assertFalse(commit.canCommit());

            commit.markAsAborted();

            assertEquals("Transaction aborted",
                    ((Reject) aResult.get()).reason());
            assertEquals("Value is not numeric",
                    ((Reject) bResult.get()).reason());
            assertNull(TestUtil.readConfirmedRootValue(tree));
        } finally {
            tree.getLock().unlock();
        }
    }

    @Test
    void applyChange_goodCommand_applied() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        tree.commitSingleCommand(TestUtil.writeRootValueCommand());

        assertNotNull(TestUtil.readConfirmedRootValue(tree));
    }

    @Test
    void applyChange_badCommnad_errorReported() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicReference<CommandResult> result = new AtomicReference<>();

        tree.commitSingleCommand(TestUtil.failingCommand(), result::set);

        assertInstanceOf(Reject.class, result.get());
    }

    @Test
    void applyChange_multipleChanges_allApplied() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(41)));
        tree.commitSingleCommand(
                new SignalCommand.IncrementCommand(Id.random(), Id.ZERO, 1));

        assertNotNull(TestUtil.readConfirmedRootValue(tree));
    }

    @Test
    void observe_multipleChanges_invokedOnce() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicInteger count = new AtomicInteger();

        tree.observeNextChange(Id.ZERO, immediate -> {
            count.incrementAndGet();
            return false;
        });

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(2)));

        assertEquals(1, count.get());

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(3)));

        assertEquals(1, count.get());
    }

    @Test
    void observe_observerReturnsTrue_observerPreserved() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicInteger count = new AtomicInteger();

        tree.observeNextChange(Id.ZERO, immediate -> {
            count.incrementAndGet();
            return true;
        });

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(2)));

        assertEquals(1, count.get());

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(3)));

        assertEquals(2, count.get());
    }

    @Test
    void observe_cancelled_notInvoked() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Registration canceler = tree.observeNextChange(Id.ZERO,
                immediate -> fail());
        canceler.remove();

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(2)));
    }

    @Test
    void observe_otherNodeChanged_notInvoked() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Id child = Id.random();
        tree.commitSingleCommand(new SignalCommand.InsertCommand(child, Id.ZERO,
                null, null, ListPosition.first()));

        tree.observeNextChange(Id.ZERO, immediate -> fail());

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                child, new StringNode("value")));
    }

    @Test
    void observe_observeInCallback_registeredAgain() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        AtomicInteger count = new AtomicInteger();

        tree.observeNextChange(Id.ZERO, immediate -> {
            tree.observeNextChange(Id.ZERO, immediage -> {
                count.incrementAndGet();
                return false;
            });
            return false;
        });

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(2)));

        assertEquals(0, count.get());

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                Id.ZERO, new DoubleNode(3)));

        assertEquals(1, count.get());
    }

    @Test
    void observe_observeAnotherNodeInCallback_observerAdded() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Id childId = Id.random();
        AtomicInteger count = new AtomicInteger();
        tree.observeNextChange(Id.ZERO, immediate -> {
            tree.observeNextChange(childId, immediate2 -> {
                count.incrementAndGet();
                return false;
            });
            return false;
        });

        tree.commitSingleCommand(new SignalCommand.InsertCommand(childId,
                Id.ZERO, null, new DoubleNode(2), ListPosition.last()));

        // Nothing yet since root observer not invoked
        assertEquals(0, count.get());

        tree.commitSingleCommand(TestUtil.writeRootValueCommand());

        // Nothing yet since child observer not invoked
        assertEquals(0, count.get());

        tree.commitSingleCommand(new SignalCommand.SetCommand(Id.random(),
                childId, new DoubleNode(3)));

        assertEquals(1, count.get());
    }

    @Test
    void observe_changeWhileHoldingTreeLocks_invokedAfterLastUnlock() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        SynchronousSignalTree other = new SynchronousSignalTree(false);
        AtomicInteger count = new AtomicInteger();

        tree.observeNextChange(Id.ZERO, immediate -> {
            assertFalse(tree.hasLock());
            assertFalse(other.hasLock());
            count.incrementAndGet();
            return false;
        });

        other.getLock().lock();
        tree.getLock().lock();
        tree.commitSingleCommand(TestUtil.writeRootValueCommand());
        assertEquals(0, count.get());

        tree.getLock().unlock();
        assertEquals(0, count.get());

        other.getLock().unlock();
        assertEquals(1, count.get());
    }

    @Test
    void observe_manyObserversOnSameNode_allInvokedWithoutDeepRecursion() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicInteger count = new AtomicInteger();
        AtomicInteger maxDepth = new AtomicInteger();
        int baseDepth = Thread.currentThread().getStackTrace().length;

        for (int i = 0; i < 20_000; i++) {
            tree.observeNextChange(Id.ZERO, immediate -> {
                count.incrementAndGet();
                maxDepth.accumulateAndGet(
                        Thread.currentThread().getStackTrace().length
                                - baseDepth,
                        Math::max);
                return false;
            });
        }

        tree.commitSingleCommand(TestUtil.writeRootValueCommand());

        assertEquals(20_000, count.get());
        // Removing one observer must not deliver the others recursively
        assertTrue(maxDepth.get() < 100, "Stack depth " + maxDepth.get());
    }

    @ParameterizedTest
    @MethodSource("com.vaadin.flow.signals.shared.impl.AsynchronousSignalTreeTest#applicationFailures")
    void observe_commitAndObserverFail_commitFailureKeptAsPrimary(
            Throwable commitFailure) {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        IllegalArgumentException observerFailure = new IllegalArgumentException();

        tree.observeNextChange(Id.ZERO, immediate -> {
            throw observerFailure;
        });

        SignalCommand command = TestUtil.writeRootValueCommand();
        Throwable thrown = assertThrows(Throwable.class,
                () -> tree.commitSingleCommand(command,
                        result -> AsynchronousSignalTreeTest
                                .sneakyThrow(commitFailure)));

        assertSame(commitFailure, thrown);
        assertEquals(List.of(observerFailure), List.of(thrown.getSuppressed()));
        assertFalse(tree.getLock().isHeldByCurrentThread());
    }

    @Test
    void observe_notifyImmediately_invokedAfterUnlockAsImmediate() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        SynchronousSignalTree other = new SynchronousSignalTree(false);
        List<Boolean> invocations = new ArrayList<>();

        other.getLock().lock();
        tree.observeNextChange(Id.ZERO, immediate -> {
            invocations.add(immediate);
            return true;
        }, true);
        assertEquals(List.of(), invocations);

        other.getLock().unlock();
        assertEquals(List.of(true), invocations);

        tree.commitSingleCommand(TestUtil.writeRootValueCommand());
        assertEquals(List.of(true, false), invocations);
    }

    @Test
    void observe_changesDuringInvocation_coalescedIntoOneReinvocation() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicInteger count = new AtomicInteger();
        AtomicBoolean invoking = new AtomicBoolean();

        tree.observeNextChange(Id.ZERO, immediate -> {
            assertFalse(invoking.getAndSet(true), "Invoked re-entrantly");
            if (count.incrementAndGet() == 1) {
                tree.commitSingleCommand(TestUtil.writeRootValueCommand());
                tree.commitSingleCommand(TestUtil.writeRootValueCommand());
            }
            invoking.set(false);
            return true;
        });

        tree.commitSingleCommand(TestUtil.writeRootValueCommand());

        assertEquals(2, count.get());
    }

    @Test
    void observe_changeFromOtherThreadDuringInvocation_reinvocationReadsLatestValue()
            throws Exception {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        CountDownLatch invoked = new CountDownLatch(1);
        CountDownLatch otherChangeApplied = new CountDownLatch(1);
        List<String> values = new CopyOnWriteArrayList<>();

        tree.observeNextChange(Id.ZERO, immediate -> {
            values.add(Objects
                    .requireNonNull(TestUtil.readTransactionRootValue(tree))
                    .asString());
            if (values.size() == 1) {
                invoked.countDown();
                try {
                    otherChangeApplied.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return true;
        });

        Thread writer = new Thread(() -> Transaction.runInTransaction(() -> {
            TestUtil.readTransactionRootValue(tree);
            Transaction.getCurrent().include(tree,
                    TestUtil.writeRootValueCommand("first"), null);
        }, Transaction.Type.WRITE_THROUGH));
        writer.start();
        assertTrue(invoked.await(10, TimeUnit.SECONDS));

        // Coalesced into the delivery still running on the writer thread,
        // which must not read it through the writer's repeatable-read view
        tree.commitSingleCommand(TestUtil.writeRootValueCommand("second"));
        otherChangeApplied.countDown();
        writer.join(10_000);

        assertEquals(List.of("first", "second"), values);
    }

    @Test
    void observe_commitAndObserverThrowSameInstance_failurePropagated() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        IllegalStateException failure = new IllegalStateException();

        tree.observeNextChange(Id.ZERO, immediate -> {
            throw failure;
        });

        SignalCommand command = TestUtil.writeRootValueCommand();
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> tree.commitSingleCommand(command, result -> {
                    throw failure;
                }));

        assertSame(failure, thrown);
        assertEquals(0, thrown.getSuppressed().length);
    }

    @Test
    void observe_observersThrow_allInvokedFailuresCollectedAndRemoved() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicInteger count = new AtomicInteger();
        // Application code can throw a checked exception it doesn't declare
        Exception first = new Exception("Undeclared checked exception");
        AssertionError second = new AssertionError();
        IllegalStateException third = new IllegalStateException();

        tree.observeNextChange(Id.ZERO, immediate -> {
            count.incrementAndGet();
            AsynchronousSignalTreeTest.sneakyThrow(first);
            return false;
        });
        tree.observeNextChange(Id.ZERO, immediate -> {
            count.incrementAndGet();
            throw second;
        });
        tree.observeNextChange(Id.ZERO, immediate -> {
            count.incrementAndGet();
            throw third;
        });
        tree.observeNextChange(Id.ZERO, immediate -> {
            count.incrementAndGet();
            return true;
        });

        SignalCommand command = TestUtil.writeRootValueCommand();
        Exception thrown = assertThrows(Exception.class,
                () -> tree.commitSingleCommand(command));
        assertSame(first, thrown);
        assertEquals(List.of(second, third), List.of(thrown.getSuppressed()));
        assertEquals(4, count.get());

        tree.commitSingleCommand(TestUtil.writeRootValueCommand());
        assertEquals(5, count.get());
    }

    @Test
    void subscribeToProcessed_noChanges_doesNotReceive() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicReference<Map.Entry<SignalCommand, CommandResult>> resultContainer = new AtomicReference<>();

        tree.subscribeToProcessed((event, result) -> resultContainer
                .set(Map.entry(event, result)));

        assertNull(resultContainer.get());
    }

    @Test
    void subscribeToProcessed_receivesProcessed_bothAcceptedAndFailed() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicReference<Map.Entry<SignalCommand, CommandResult>> resultContainer = new AtomicReference<>();

        tree.subscribeToProcessed((event, result) -> resultContainer
                .set(Map.entry(event, result)));

        var id1 = Id.random();
        tree.commitSingleCommand(
                new SignalCommand.SetCommand(id1, Id.ZERO, new DoubleNode(2)));

        assertEquals(id1, resultContainer.get().getKey().commandId());
        assertTrue(resultContainer.get().getValue().accepted());

        var id2 = Id.random();
        tree.commitSingleCommand(
                new SignalCommand.RemoveByKeyCommand(id2, Id.ZERO, "3"));

        assertEquals(id2, resultContainer.get().getKey().commandId());
        assertFalse(resultContainer.get().getValue().accepted());
    }

    @Test
    void subscribeToProcessed_transactionCommand_receives() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicReference<Map.Entry<SignalCommand, CommandResult>> resultContainer = new AtomicReference<>();

        AtomicInteger count = new AtomicInteger();
        tree.subscribeToProcessed((event, result) -> {
            count.incrementAndGet();
            resultContainer.set(Map.entry(event, result));
        });

        var conditionId = Id.random();
        var conditionCommand = new SignalCommand.ValueCondition(conditionId,
                Id.ZERO, null);
        var setCommandId = Id.random();
        var setCommand = new SignalCommand.SetCommand(setCommandId, Id.ZERO,
                new DoubleNode(2));
        var txCommandID = Id.random();
        var transactionCommand = new SignalCommand.TransactionCommand(
                txCommandID, List.of(conditionCommand, setCommand));

        tree.commitSingleCommand(transactionCommand);

        assertEquals(1, count.get());
        assertEquals(txCommandID, resultContainer.get().getKey().commandId());
    }

    @Test
    void subscribeToProcessed_subscriberRemoved_doesNotReceiveAnymore() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        AtomicReference<Map.@Nullable Entry<SignalCommand, CommandResult>> resultContainer1 = new AtomicReference<>();
        AtomicReference<Map.@Nullable Entry<SignalCommand, CommandResult>> resultContainer2 = new AtomicReference<>();

        var canceler1 = tree.subscribeToProcessed((event,
                result) -> resultContainer1.set(Map.entry(event, result)));

        var canceler2 = tree.subscribeToProcessed((event,
                result) -> resultContainer2.set(Map.entry(event, result)));

        var id1 = Id.random();
        tree.commitSingleCommand(
                new SignalCommand.SetCommand(id1, Id.ZERO, new DoubleNode(2)));

        var result1 = resultContainer1.get();
        assertNotNull(result1);
        assertEquals(id1, result1.getKey().commandId());
        var result2 = resultContainer2.get();
        assertNotNull(result2);
        assertEquals(id1, result2.getKey().commandId());

        canceler1.remove(); // removes the first subscriber

        resultContainer1.set(null);
        resultContainer2.set(null);

        tree.commitSingleCommand(
                new SignalCommand.SetCommand(id1, Id.ZERO, new DoubleNode(3)));
        assertNull(resultContainer1.get());
        result2 = resultContainer2.get();
        assertNotNull(result2);
        assertEquals(id1, result2.getKey().commandId());

        canceler2.remove();
        resultContainer2.set(null);

        tree.commitSingleCommand(
                new SignalCommand.SetCommand(id1, Id.ZERO, new DoubleNode(4)));

        assertNull(resultContainer1.get());
        assertNull(resultContainer2.get());
    }
}
