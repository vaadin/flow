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
package com.vaadin.flow.signals.impl;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.SignalCommand.TransactionCommand;
import com.vaadin.flow.signals.SignalTestBase;
import com.vaadin.flow.signals.TestUtil;
import com.vaadin.flow.signals.function.TransactionTask;
import com.vaadin.flow.signals.impl.Transaction.Type;
import com.vaadin.flow.signals.operations.SignalOperation;
import com.vaadin.flow.signals.operations.TransactionOperation;
import com.vaadin.flow.signals.shared.impl.AsynchronousSignalTreeTest.AsyncTestTree;
import com.vaadin.flow.signals.shared.impl.CommandResult.Accept;
import com.vaadin.flow.signals.shared.impl.CommandResult.Reject;
import com.vaadin.flow.signals.shared.impl.CommandsAndHandlersTest.ResultHandler;
import com.vaadin.flow.signals.shared.impl.StagedTransaction;
import com.vaadin.flow.signals.shared.impl.SynchronousSignalTree;
import com.vaadin.flow.signals.shared.impl.TreeRevision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransactionTest extends SignalTestBase {

    @Test
    void finalizeTransaction_tasksThrow_remainingTasksRunAndFirstErrorRethrown() {
        Transaction transaction = Transaction.createWriteThrough();
        List<String> ran = new ArrayList<>();
        RuntimeException first = new RuntimeException("first");
        RuntimeException second = new RuntimeException("second");

        transaction.runAfterFinalize(() -> {
            throw first;
        });
        transaction.runAfterFinalize(() -> ran.add("task"));
        transaction.runAfterFinalize(() -> {
            throw second;
        });

        RuntimeException thrown = assertThrows(RuntimeException.class,
                transaction::finalizeTransaction);

        assertSame(first, thrown);
        assertEquals(List.of(second), List.of(thrown.getSuppressed()));
        assertEquals(List.of("task"), ran);

        // Tasks run only once
        transaction.finalizeTransaction();
        assertEquals(List.of("task"), ran);
    }

    @Test
    void runInTransaction_taskAndFinalizeTaskThrow_taskExceptionThrown() {
        // Application code can throw a checked exception it does not declare
        IOException taskFailure = new IOException("task");
        RuntimeException finalizeFailure = new RuntimeException("finalize");

        IOException thrown = assertThrows(IOException.class,
                () -> Transaction.runInTransaction(() -> {
                    Transaction.getCurrent().runAfterFinalize(() -> {
                        throw finalizeFailure;
                    });
                    throw com.vaadin.tests.util.TestUtil
                            .sneakyThrow(taskFailure);
                }));

        assertSame(taskFailure, thrown);
        assertEquals(List.of(finalizeFailure), List.of(thrown.getSuppressed()));
    }

    @Test
    void runInTransaction_finalizeTaskThrows_exceptionPropagated() {
        RuntimeException finalizeFailure = new RuntimeException("finalize");
        Transaction outer = Transaction.getCurrent();

        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> Transaction.runInTransaction(() -> {
                    Transaction.getCurrent().runAfterFinalize(() -> {
                        throw finalizeFailure;
                    });
                }));

        assertSame(finalizeFailure, thrown);
        assertSame(outer, Transaction.getCurrent());
    }

    @Test
    void finalizeTransaction_calledOnCurrentTransaction_throws() {
        List<String> ran = new ArrayList<>();

        Transaction.runInTransaction(() -> {
            Transaction current = Transaction.getCurrent();
            current.runAfterFinalize(() -> ran.add("task"));

            assertThrows(AssertionError.class, current::finalizeTransaction);
            assertEquals(List.of(), ran);
        });

        assertEquals(List.of("task"), ran);
    }

    @Test
    void runAfterFinalize_removedBeforeFinalize_notRun() {
        Transaction transaction = Transaction.createWriteThrough();
        List<String> ran = new ArrayList<>();

        transaction.runAfterFinalize(() -> ran.add("task")).remove();
        transaction.finalizeTransaction();

        assertEquals(List.of(), ran);
    }

    @Test
    void getCurrentTransaction_noTransaction_rootTransaction() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Transaction transaction = Transaction.getCurrent();
        assertFalse(Transaction.inTransaction());

        TreeRevision revision = transaction.read(tree);
        assertSame(tree.submitted(), revision);

        transaction.include(tree, TestUtil.writeRootValueCommand(), null);
        assertNotNull(TestUtil.readSubmittedRootValue(tree));
    }

    @Test
    void runInTransaction_supplier_valueReturned() {
        String value = "the value";

        TransactionOperation<String> operation = Transaction
                .runInTransaction(() -> {
                    assertTrue(Transaction.inTransaction());
                    return value;
                });

        assertSame(value, operation.returnValue());
    }

    @Test
    void runInTransaction_defaultTransactionType_isFull() {
        Transaction transaction = Transaction.runInTransaction(() -> {
            return Transaction.getCurrent();
        }).returnValue();

        assertInstanceOf(StagedTransaction.class, transaction);
    }

    @Test
    void runInTransaction_successfulFull_committed()
            throws InterruptedException, ExecutionException {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand command = TestUtil.writeRootValueCommand();

        SignalOperation<Void> operation = Transaction.runInTransaction(() -> {
            Transaction transaction = Transaction.getCurrent();
            assertInstanceOf(StagedTransaction.class, transaction);

            transaction.include(tree, command, null);
            assertEquals(List.of(), tree.submitted,
                    "Nothing should be submitted before the transaction ends");
        });

        List<SignalCommand> commands = tree.submitted.get(0);
        assertEquals(1, commands.size());
        assertInstanceOf(SignalCommand.TransactionCommand.class,
                commands.get(0));

        SignalCommand.TransactionCommand tx = (TransactionCommand) commands
                .get(0);
        assertEquals(List.of(command), tx.commands());

        assertFalse(operation.result().isDone());

        tree.confirmSubmitted();

        assertTrue(operation.result().isDone());
        assertTrue(operation.result().get().successful());
    }

    @Test
    void runInTransaction_throwingFull_rolledBack() {
        AsyncTestTree tree = new AsyncTestTree();
        ResultHandler handler = new ResultHandler();

        // Application code can throw a checked exception it does not declare
        assertThrows(IOException.class, () -> {
            Transaction.runInTransaction(() -> {
                Transaction.getCurrent().include(tree,
                        TestUtil.writeRootValueCommand(), handler);
                throw com.vaadin.tests.util.TestUtil
                        .sneakyThrow(new IOException());
            });
        });

        assertFalse(Transaction.inTransaction());
        assertEquals(List.of(), tree.submitted);
        assertInstanceOf(Reject.class, handler.result);
    }

    @Test
    void runInTransaction_throwingWriteThrough_appliedAsExecuted() {
        AsyncTestTree tree = new AsyncTestTree();
        ResultHandler handler = new ResultHandler();

        assertThrows(RuntimeException.class, () -> {
            Transaction.runInTransaction(() -> {
                Transaction.getCurrent().include(tree,
                        TestUtil.writeRootValueCommand(), handler);
                throw new RuntimeException();
            }, Type.WRITE_THROUGH);
        });

        assertEquals(1, tree.submitted.size());

        tree.confirmSubmitted();
        assertInstanceOf(Accept.class, handler.result);
    }

    @Test
    void runWithoutTransaction_runnable_isRun() {
        AtomicBoolean invoked = new AtomicBoolean();

        Transaction.runWithoutTransaction(() -> {
            assertFalse(Transaction.inTransaction());

            invoked.set(true);
        });

        assertTrue(invoked.get());
    }

    @Test
    void runWithoutTransaction_supplier_valueIsReturned() {
        String value = "value";

        String result = Transaction.runWithoutTransaction(() -> {
            return value;
        });

        assertSame(value, result);
    }

    @Test
    void writeThrough_acceptedChange_operationResultSuccessful()
            throws InterruptedException, ExecutionException {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        ResultHandler handler = new ResultHandler();

        TransactionOperation<Void> operation = Transaction
                .runInTransaction(() -> {
                    Transaction.getCurrent().include(tree,
                            TestUtil.writeRootValueCommand(), handler);
                }, Type.WRITE_THROUGH);

        assertTrue(operation.result().isDone());
        assertTrue(operation.result().get().successful());

        assertNotNull(handler.result);
        assertTrue(handler.result.accepted());
    }

    @Test
    void writeThrough_rejectedChange_operationResultSuccessful()
            throws InterruptedException, ExecutionException {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        ResultHandler handler = new ResultHandler();

        TransactionOperation<Void> operation = Transaction
                .runInTransaction(() -> {
                    Transaction.getCurrent().include(tree,
                            TestUtil.failingCommand(), handler);
                }, Type.WRITE_THROUGH);

        assertTrue(operation.result().isDone());
        assertTrue(operation.result().get().successful());

        assertNotNull(handler.result);
        assertFalse(handler.result.accepted());
    }

    @Test
    void writeThrough_externalChange_repeatableRead() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Transaction.runInTransaction(() -> {
            JsonNode beforeUpdate = TestUtil.readTransactionRootValue(tree);

            // Writes directly to the tree, skipping the transaction
            tree.commitSingleCommand(TestUtil.writeRootValueCommand());

            JsonNode afterUpdate = TestUtil.readTransactionRootValue(tree);
            assertNull(afterUpdate);
            assertSame(beforeUpdate, afterUpdate);
        }, Type.WRITE_THROUGH);

        JsonNode outsideTransaction = TestUtil.readTransactionRootValue(tree);
        assertNotNull(outsideTransaction);
    }

    @Test
    void writeThrough_changeThroughTransaction_visibleAndWrittenImmediately() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Transaction.runInTransaction(() -> {
            JsonNode beforeUpdate = TestUtil.readTransactionRootValue(tree);
            assertNull(beforeUpdate);

            Transaction.getCurrent().include(tree,
                    TestUtil.writeRootValueCommand(), null);

            assertNotNull(TestUtil.readSubmittedRootValue(tree));

            JsonNode afterUpdate = TestUtil.readTransactionRootValue(tree);
            assertNotNull(afterUpdate);
        }, Type.WRITE_THROUGH);
    }

    @Test
    void writeThrough_writesBypassingTransaction_readValuesLockedAfterFirstTxUse() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Transaction.runInTransaction(() -> {
            tree.commitSingleCommand(TestUtil.writeRootValueCommand("value"));

            String value = Objects
                    .requireNonNull(TestUtil.readTransactionRootValue(tree))
                    .asString();
            assertEquals("value", value);

            tree.commitSingleCommand(TestUtil.writeRootValueCommand("value2"));

            String value2 = Objects
                    .requireNonNull(TestUtil.readTransactionRootValue(tree))
                    .asString();
            assertEquals("value", value2);
        }, Type.WRITE_THROUGH);
    }

    @Test
    void writeThrough_readInNestedTx_readsFromOuterTx() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Transaction.runInTransaction(() -> {
            // Read just to participate
            TestUtil.readTransactionRootValue(tree);

            // Make an external change that isn't visible in the transaction
            tree.commitSingleCommand(TestUtil.writeRootValueCommand());

            Transaction.runInTransaction(() -> {
                assertNull(TestUtil.readTransactionRootValue(tree),
                        "Inner transaction should read values from the outer transaction");
            });
        }, Type.WRITE_THROUGH);
    }

    @Test
    void writeThrough_writeInNestedTx_visibleInOuterTx() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        Transaction.runInTransaction(() -> {
            // Read just to participate
            TestUtil.readTransactionRootValue(tree);

            Transaction.runInTransaction(() -> {
                Transaction.getCurrent().include(tree,
                        TestUtil.writeRootValueCommand(), null);
            }, Type.WRITE_THROUGH);

            assertNotNull(TestUtil.readTransactionRootValue(tree));
        }, Type.WRITE_THROUGH);
    }

    @Test
    void writeThrough_readValueInObserver_updatedValueRead() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        List<String> invocations = new ArrayList<>();
        tree.observeNextChange(Id.ZERO, immediate -> {
            invocations.add(Objects
                    .requireNonNull(TestUtil.readTransactionRootValue(tree))
                    .asString());
            return true;
        });

        Transaction.runInTransaction(() -> {
            // Include original value in read revision
            TestUtil.readTransactionRootValue(tree);

            Transaction.getCurrent().include(tree,
                    TestUtil.writeRootValueCommand("update"), null);
        }, Type.WRITE_THROUGH);

        assertEquals(List.of("update"), invocations);
    }

    @Test
    void transactionWrapping_inFull_acceptAll() {
        Transaction.runInTransaction(() -> {
            Transaction.runInTransaction(dummyTask(), Type.STAGED);
            Transaction.runInTransaction(dummyTask(), Type.WRITE_THROUGH);
            Transaction.runWithoutTransaction(dummyTask());
        }, Type.STAGED);
    }

    @Test
    void transactionWrapping_inWriteThrough_acceptAll() {
        Transaction.runInTransaction(() -> {
            Transaction.runInTransaction(dummyTask(), Type.STAGED);
            Transaction.runInTransaction(dummyTask(), Type.WRITE_THROUGH);
            Transaction.runWithoutTransaction(dummyTask());
        }, Type.WRITE_THROUGH);
    }

    @Test
    void fallback_providesRepeatableReads() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        Transaction fallbackTx = Transaction.createWriteThrough();

        useTransactionFallback(() -> fallbackTx);

        JsonNode firstRead = TestUtil.readTransactionRootValue(tree);

        // External write bypassing the transaction
        tree.commitSingleCommand(TestUtil.writeRootValueCommand("external"));

        JsonNode secondRead = TestUtil.readTransactionRootValue(tree);
        assertSame(firstRead, secondRead,
                "Fallback transaction should provide repeatable reads");
    }

    @Test
    void noFallback_withoutRegistration_rootBehavior() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);

        assertFalse(Transaction.inTransaction());
        Transaction current = Transaction.getCurrent();

        TreeRevision revision = current.read(tree);
        assertSame(tree.submitted(), revision);
    }

    @Test
    void runWithoutTransaction_bypassesFallback() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        Transaction fallbackTx = Transaction.createWriteThrough();

        useTransactionFallback(() -> fallbackTx);

        assertTrue(Transaction.inTransaction(),
                "Fallback should make inTransaction() return true");

        Transaction.runWithoutTransaction(() -> {
            assertFalse(Transaction.inTransaction(),
                    "runWithoutTransaction should bypass fallback");

            // Read directly from tree (ROOT behavior)
            TreeRevision revision = Transaction.getCurrent().read(tree);
            assertSame(tree.submitted(), revision);
        });

        assertTrue(Transaction.inTransaction(),
                "Fallback should be restored after runWithoutTransaction");
    }

    @Test
    void runInTransaction_nestsWithFallback() {
        SynchronousSignalTree tree = new SynchronousSignalTree(false);
        Transaction fallbackTx = Transaction.createWriteThrough();

        useTransactionFallback(() -> fallbackTx);

        assertTrue(Transaction.inTransaction());

        Transaction.runInTransaction(() -> {
            assertTrue(Transaction.inTransaction());
            assertInstanceOf(StagedTransaction.class, Transaction.getCurrent());
        });

        // After explicit transaction completes, fallback should still be
        // active
        assertTrue(Transaction.inTransaction(),
                "Fallback should still be active after nested transaction");
    }

    @Test
    void inTransaction_reflectsFallback() {
        Transaction fallbackTx = Transaction.createWriteThrough();

        assertFalse(Transaction.inTransaction());

        useTransactionFallback(() -> fallbackTx);

        assertTrue(Transaction.inTransaction(),
                "inTransaction should return true when fallback is active");

        Transaction.runWithoutTransaction(() -> {
            assertFalse(Transaction.inTransaction(),
                    "inTransaction should return false inside runWithoutTransaction");
        });

        assertTrue(Transaction.inTransaction());
    }

    private static TransactionTask dummyTask() {
        return () -> {
        };
    }
}
