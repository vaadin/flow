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

import java.io.Serializable;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.function.SerializableSupplier;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.function.TransactionTask;
import com.vaadin.flow.signals.function.ValueSupplier;
import com.vaadin.flow.signals.operations.SignalOperation;
import com.vaadin.flow.signals.operations.SignalOperation.ResultOrError;
import com.vaadin.flow.signals.operations.TransactionOperation;
import com.vaadin.flow.signals.shared.impl.CommandsAndHandlers.CommandResultHandler;
import com.vaadin.flow.signals.shared.impl.MutableTreeRevision;
import com.vaadin.flow.signals.shared.impl.SignalTree;
import com.vaadin.flow.signals.shared.impl.StagedTransaction;
import com.vaadin.flow.signals.shared.impl.TreeRevision;

/**
 * A context for running commands that might be related to each other. The
 * current transaction is registered as a {@link ThreadLocal} that is used by
 * all signal operations running on that thread. Transactions can be nested so
 * that changes from an inner transaction are rolled up to the outer
 * transaction.
 * 
 * @since 25.1
 */
public abstract class Transaction implements Serializable {
    private transient @Nullable ArrayDeque<Runnable> finalizeTasks;

    /**
     * Creates a new transaction.
     */
    public Transaction() {
    }

    /**
     * A transaction that applies commands directly to the underlying tree
     * immediately rather than collecting them for an eventual commit operation.
     * Committing and rolling back are no-ops since all commands have already
     * been applied.
     */
    private abstract static class ImmediateTransaction extends Transaction {
        @Override
        public void include(SignalTree tree, SignalCommand command,
                @Nullable CommandResultHandler resultHandler,
                boolean applyToTree) {
            if (applyToTree) {
                tree.commitSingleCommand(command, resultHandler);
            }
        }

        @Override
        protected void commit(Consumer<ResultOrError<Void>> resultHandler) {
            resultHandler.accept(new SignalOperation.Result<>(null));
        }

        @Override
        protected void rollback() {
            // nop
        }
    }

    /**
     * An immediate transaction with repeatable reads. Stores a mutable tree
     * revision for each participating tree that is updated based on any
     * commands applied within the transaction. It is safe to add trees on
     * demand since we don't give any guarantees about ordering of operations
     * between separate trees.
     */
    private static class RepeatableReadTransaction
            extends ImmediateTransaction {

        private final Map<SignalTree, MutableTreeRevision> trees = new HashMap<>();
        private final Transaction outer;

        public RepeatableReadTransaction(Transaction outer) {
            assert outer != null;
            this.outer = outer;
        }

        private MutableTreeRevision getOrCreateReadRevision(SignalTree tree) {
            return trees.computeIfAbsent(tree,
                    newTree -> new MutableTreeRevision(outer.read(newTree)));
        }

        @Override
        public void include(SignalTree tree, SignalCommand command,
                @Nullable CommandResultHandler resultHandler,
                boolean applyToTree) {
            // Update the read revision first so that change observers can read
            // the updated value
            getOrCreateReadRevision(tree).apply(command, null);

            super.include(tree, command, resultHandler, applyToTree);

            // Let an outer transaction update its own read revision
            outer.include(tree, command, null, false);
        }

        @Override
        public TreeRevision read(SignalTree tree) {
            return getOrCreateReadRevision(tree);
        }
    }

    /**
     * An immediate transaction that reads directly from the submitted tree
     * state. Used for both the default ROOT transaction and the
     * EXPLICITLY_NO_TRANSACTION sentinel since they share identical behavior.
     */
    private static class DirectReadTransaction extends ImmediateTransaction {
        @Override
        public TreeRevision read(SignalTree tree) {
            return tree.submitted();
        }
    }

    /**
     * The default stateless transaction logic that is used when no transaction
     * is active. Applies commands directly to the underlying tree and reads
     * directly from the tree. This is basically not a transaction at all but
     * still expressed as a transaction so that transaction-aware logic doesn't
     * have to check whether a transaction is active.
     */
    private static final Transaction ROOT = new DirectReadTransaction();

    /**
     * Sentinel value used to indicate that the developer has explicitly opted
     * out of any transaction context. When this value is stored in the
     * thread-local, the fallback mechanism is bypassed and ROOT behavior is
     * used instead.
     */
    private static final Transaction EXPLICITLY_NO_TRANSACTION = new DirectReadTransaction();

    /**
     * The type of a transaction, determining how it handles reads and writes.
     */
    public enum Type {
        /**
         * A conventional read-write transaction that stages commands to be
         * submitted as a single commit. Provides repeatable reads that are
         * updated by changes from any staged commands.
         */
        STAGED {
            @Override
            Transaction create(Transaction outer) {
                return new StagedTransaction(outer);
            }
        },
        /**
         * A transaction that applies commands immediately to the underlying
         * tree while providing repeatable reads that are updated by changes
         * from applied commands.
         */
        WRITE_THROUGH {
            @Override
            Transaction create(Transaction outer) {
                return new RepeatableReadTransaction(outer);
            }
        };

        /**
         * Creates a new transaction instance of this type as an inner
         * transaction for the provided outer transaction.
         *
         * @param outer
         *            the outer transaction to use, not <code>null</code>
         * @return a new transaction instance, not <code>null</code>
         * @throws IllegalStateException
         *             if this transaction type is not compatible with the
         *             provided outer transaction
         */
        abstract Transaction create(Transaction outer)
                throws IllegalStateException;
    }

    private static final ThreadLocal<Transaction> currentTransaction = new ThreadLocal<>();

    private static volatile @Nullable SerializableSupplier<@Nullable Transaction> transactionFallback;

    /**
     * Sets a supplier that provides a fallback transaction when no explicit
     * transaction is active on the current thread. The supplier is called each
     * time a transaction is needed and no thread-local transaction is set.
     * <p>
     * The supplier should return <code>null</code> if no fallback is available
     * for the current context (e.g. no session lock is held).
     * <p>
     * The code that provides a fallback transaction owns it and must finalize
     * it with {@link #finalizeTransaction()} when it stops providing it, since
     * signal listeners that are added while the transaction hides a change are
     * only notified at that point.
     *
     * @param fallback
     *            the fallback supplier, or <code>null</code> to remove the
     *            fallback
     */
    public static void setTransactionFallback(
            @Nullable SerializableSupplier<@Nullable Transaction> fallback) {
        transactionFallback = fallback;
    }

    private static @Nullable Transaction getFallback() {
        SerializableSupplier<@Nullable Transaction> fallback = transactionFallback;
        return fallback != null ? fallback.get() : null;
    }

    /**
     * Gets the current transaction handler. If no explicit transaction is
     * active on the current thread, a fallback from
     * {@link #setTransactionFallback} is used if available. If no fallback is
     * available either, the stateless ROOT transaction is returned.
     *
     * @return the current transaction handler, not <code>null</code>
     */
    public static Transaction getCurrent() {
        Transaction transaction = currentTransaction.get();
        if (transaction != null) {
            return transaction == EXPLICITLY_NO_TRANSACTION ? ROOT
                    : transaction;
        }
        Transaction fallback = getFallback();
        if (fallback != null) {
            return fallback;
        }
        return ROOT;
    }

    /**
     * Checks whether a transaction is currently active on the current thread.
     * Returns <code>true</code> if an explicit transaction is set or if a
     * fallback transaction is available from the signal environment. Returns
     * <code>false</code> if the thread is explicitly running without a
     * transaction.
     *
     * @return <code>true</code> if a transaction is active
     */
    public static boolean inTransaction() {
        Transaction transaction = currentTransaction.get();
        if (transaction != null) {
            return transaction != EXPLICITLY_NO_TRANSACTION;
        }
        return getFallback() != null;
    }

    /**
     * Checks whether an explicit transaction (started via
     * {@link #runInTransaction}) is currently active on the current thread.
     * Unlike {@link #inTransaction()}, this method does not consider fallback
     * transactions set via {@link #setTransactionFallback}.
     * <p>
     * This is used by local signal types that are incompatible with
     * transactional semantics to guard against being used in explicit
     * transactions while still allowing use when a session-scoped fallback
     * transaction is active.
     *
     * @return <code>true</code> if an explicit transaction is active
     */
    public static boolean inExplicitTransaction() {
        Transaction transaction = currentTransaction.get();
        if (transaction == null || transaction == EXPLICITLY_NO_TRANSACTION) {
            return false;
        }
        if (transaction instanceof StagedTransaction staged
                && staged.isCommitting()) {
            return false;
        }
        return true;
    }

    /**
     * Runs the given supplier in a regular transaction and returns an operation
     * object that wraps the supplier value. The created transaction handler
     * will be available from {@link #getCurrent()}.
     * <p>
     * The transaction will be committed after running the task, or rolled back
     * if the task throws an exception.
     *
     *
     * @param <T>
     *            the supplier type
     * @param transactionTask
     *            the supplier to run in a transaction, not <code>null</code>
     * @return the operation object that wraps the supplier value, not
     *         <code>null</code>
     */
    public static <T extends @Nullable Object> TransactionOperation<T> runInTransaction(
            ValueSupplier<T> transactionTask) {
        return runInTransaction(transactionTask, Type.STAGED);
    }

    /**
     * Runs the given supplier in a transaction of the given type and returns an
     * operation object that wraps the supplier value. The created transaction
     * handler will be available from {@link #getCurrent()}.
     *
     * @param <T>
     *            the supplier type
     * @param transactionTask
     *            the supplier to run in a transaction, not <code>null</code>
     * @param transactionType
     *            the type of the transaction, not <code>null</code>
     * @return the operation object that wraps the supplier value, not
     *         <code>null</code>
     */
    public static <T extends @Nullable Object> TransactionOperation<T> runInTransaction(
            ValueSupplier<T> transactionTask, Type transactionType) {
        Transaction previousThreadLocal = currentTransaction.get();
        Transaction outer = getCurrent();

        Transaction inner = transactionType.create(outer);
        currentTransaction.set(inner);
        Throwable failure = null;
        boolean committed = false;
        try {
            T value = transactionTask.supply();
            TransactionOperation<T> op = new TransactionOperation<>(value);

            inner.commit(op.result()::complete);
            committed = true;

            return op;
        } catch (Throwable e) { // NOSONAR
            // Throwable so that a failing finalize task can't replace an error
            // from the transaction task; it is rethrown unchanged
            failure = e;
            throw e;
        } finally {
            try {
                if (!committed) {
                    inner.rollback();
                }
            } finally {
                if (previousThreadLocal == null) {
                    currentTransaction.remove();
                } else {
                    currentTransaction.set(previousThreadLocal);
                }
                finalizeAfterRun(inner, failure);
            }
        }
    }

    private static void finalizeAfterRun(Transaction transaction,
            @Nullable Throwable failure) {
        try {
            transaction.finalizeTransaction();
        } catch (RuntimeException e) {
            if (failure == null) {
                throw e;
            }
            // Don't hide the exception from the transaction task
            failure.addSuppressed(e);
        }
    }

    @SuppressWarnings("NullAway")
    private static ValueSupplier<Void> asSupplier(TransactionTask task) {
        return () -> {
            task.execute();
            return null;
        };
    }

    /**
     * Runs the given task in a transaction of the given type and returns an
     * operation object without a value. The created transaction handler will be
     * available from {@link #getCurrent()}.
     * <p>
     * The transaction will be committed after running the task, or rolled back
     * if the task throws an exception.
     *
     * @param transactionTask
     *            the task to run, not <code>null</code>
     * @param transactionType
     *            the type of the transaction, not <code>null</code>
     * @return the operation object, not <code>null</code>
     */
    public static TransactionOperation<Void> runInTransaction(
            TransactionTask transactionTask, Type transactionType) {
        return runInTransaction(asSupplier(transactionTask), transactionType);
    }

    /**
     * Runs the given task in a regular transaction and returns an operation
     * object without a value. The created transaction handler will be available
     * from {@link #getCurrent()}.
     * <p>
     * The transaction will be committed after running the task, or rolled back
     * if the task throws an exception.
     *
     * @param transactionTask
     *            the task to run, not <code>null</code>
     * @return the operation object, not <code>null</code>
     */
    public static TransactionOperation<Void> runInTransaction(
            TransactionTask transactionTask) {
        return runInTransaction(asSupplier(transactionTask));
    }

    /**
     * Runs the given supplier outside any transaction and returns the supplied
     * value. The current transaction will be restored after the task has been
     * run.
     *
     * @param <T>
     *            the supplier type
     * @param task
     *            the supplier to run, not <code>null</code>
     * @return the value returned from the supplier
     */
    public static <T extends @Nullable Object> T runWithoutTransaction(
            ValueSupplier<T> task) {
        Transaction previousTransaction = currentTransaction.get();
        try {
            currentTransaction.set(EXPLICITLY_NO_TRANSACTION);

            return task.supply();
        } finally {
            if (previousTransaction == null) {
                currentTransaction.remove();
            } else {
                currentTransaction.set(previousTransaction);
            }
        }
    }

    /**
     * Runs the given task outside any transaction. The current transaction will
     * be restored after the task has been run.
     *
     * @param task
     *            the task to run, not <code>null</code>
     */
    public static void runWithoutTransaction(TransactionTask task) {
        runWithoutTransaction(asSupplier(task));
    }

    /**
     * Creates a new write-through transaction that provides repeatable reads
     * while applying commands immediately to the underlying tree. This is
     * intended for use as a session-scoped fallback transaction.
     *
     * @return a new write-through transaction, not <code>null</code>
     */
    public static Transaction createWriteThrough() {
        return Type.WRITE_THROUGH.create(ROOT);
    }

    /**
     * Includes the given command to the given tree in the context of this
     * transaction and optionally also sets the command to be applied to the
     * underlying signal tree. Depending on the transaction type, an applied
     * command may be applied immediately, collected to be applied upon
     * committing, or rejected with an {@link IllegalStateException}.
     *
     * @param tree
     *            the signal tree against which to run the command, not
     *            <code>null</code>
     * @param command
     *            the command to include, not <code>null</code>
     * @param resultHandler
     *            the handler of the command result, or <code>null</code> to
     *            ignore the result
     * @param applyToTree
     *            <code>true</code> to apply the command to the underlying tree,
     *            <code>false</code> to only update the transaction's
     *            repeatable-read revision
     */
    public abstract void include(SignalTree tree, SignalCommand command,
            @Nullable CommandResultHandler resultHandler, boolean applyToTree);

    /**
     * Includes the given command to the given tree in the context of this
     * transaction and sets the command to be applied to the underlying signal
     * tree. Depending on the transaction type, an applied command may be
     * applied immediately, collected to be applied upon committing, or rejected
     * with an {@link IllegalStateException}.
     *
     * @param tree
     *            the signal tree against which to run the command, not
     *            <code>null</code>
     * @param command
     *            the command to apply, not <code>null</code>
     * @param resultHandler
     *            the handler of the command result, or <code>null</code> to
     *            ignore the result
     */
    public void include(SignalTree tree, SignalCommand command,
            @Nullable CommandResultHandler resultHandler) {
        include(tree, command, resultHandler, true);
    }

    /**
     * Gets a revision for reading from the given tree in the context of this
     * transaction.
     *
     * @param tree
     *            the tree to read from, not <code>null</code>
     * @return a tree revision to read from, not <code>null</code>
     */
    public abstract TreeRevision read(SignalTree tree);

    /**
     * Registers a task to run once this transaction has been finalized, i.e.
     * when it no longer applies to the code that runs on the thread. The task
     * runs outside this transaction, in the context of the code that finalized
     * it. This can be used to react to changes that this transaction hides
     * because it keeps returning the values it first read.
     * <p>
     * A transaction run with {@link #runInTransaction} is finalized when that
     * method returns. Other transactions are finalized by the code that owns
     * them, with {@link #finalizeTransaction()}.
     *
     * @param task
     *            the task to run, not <code>null</code>
     * @return a registration that can be used to remove the task before it has
     *         been run, not <code>null</code>
     */
    public Registration runAfterFinalize(Runnable task) {
        Objects.requireNonNull(task, "Task cannot be null");
        synchronized (this) {
            if (finalizeTasks == null) {
                finalizeTasks = new ArrayDeque<>();
            }
            finalizeTasks.add(task);
        }
        return () -> {
            synchronized (this) {
                if (finalizeTasks != null) {
                    finalizeTasks.remove(task);
                }
            }
        };
    }

    /**
     * Finalizes this transaction, running the tasks registered with
     * {@link #runAfterFinalize(Runnable)}. This is intended for the code that
     * owns a transaction that isn't run with {@link #runInTransaction}, to be
     * called once the transaction no longer applies to the code that runs on
     * the thread. The caller must make sure that this transaction isn't the
     * current transaction while the tasks run.
     * <p>
     * All tasks are run even if some of them throw. The first exception is then
     * rethrown, with any later ones added as suppressed exceptions, so that the
     * caller can handle it after doing any necessary cleanup in a
     * <code>finally</code> block.
     */
    public void finalizeTransaction() {
        assert currentTransaction.get() != this
                : "Cannot finalize the current transaction";
        RuntimeException failure = null;
        Runnable task;
        while ((task = pollFinalizeTask()) != null) {
            try {
                task.run();
            } catch (Exception e) {
                if (failure == null) {
                    failure = e instanceof RuntimeException runtimeException
                            ? runtimeException
                            : new IllegalStateException(e);
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private synchronized @Nullable Runnable pollFinalizeTask() {
        return finalizeTasks != null ? finalizeTasks.poll() : null;
    }

    /**
     * Commits any staged commands in this transaction.
     *
     * @param resultHandler
     *            a consumer to update the result value in the corresponding
     *            transaction operation, not <code>null</code>
     */
    protected abstract void commit(Consumer<ResultOrError<Void>> resultHandler);

    /**
     * Rolls back any staged commands in this transaction and notifies the
     * result handlers for those commands.
     */
    protected abstract void rollback();
}
