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
package com.vaadin.flow.signals;

import java.io.Serializable;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.dom.ElementEffect;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.function.ContextualEffectAction;
import com.vaadin.flow.signals.function.EffectAction;
import com.vaadin.flow.signals.function.SignalComputation;
import com.vaadin.flow.signals.function.SignalMapper;
import com.vaadin.flow.signals.function.TransactionTask;
import com.vaadin.flow.signals.function.ValueSupplier;
import com.vaadin.flow.signals.impl.CachedSignal;
import com.vaadin.flow.signals.impl.Effect;
import com.vaadin.flow.signals.impl.Transaction;
import com.vaadin.flow.signals.impl.Transaction.Type;
import com.vaadin.flow.signals.impl.UsageTracker;
import com.vaadin.flow.signals.operations.TransactionOperation;

/**
 * A signal is a reactive value holder with automatic subscription and
 * unsubscription of listeners.
 * <p>
 * Reactivity is based on {@link Signal#unboundEffect(EffectAction)} callbacks
 * that detect the signals used during invocation. The callback will be run
 * again whenever there's a change to any of the signal instances used in the
 * previous invocation. Detection is based on running {@link #get()}.
 * {@link #untracked(ValueSupplier)} can be used to read the value within an
 * effect without registering a dependency.
 * <p>
 * This interface can be used for creating simple computed signals as a lambda
 * function that uses other signals.
 *
 * @param <T>
 *            the signal value type
 * @since 25.1
 */
@FunctionalInterface
public interface Signal<T extends @Nullable Object> extends Serializable {
    /**
     * Gets the current value of this signal. The value is read in a way that
     * takes the current transaction into account and in the case of clustering
     * also changes that have been submitted to the cluster but not yet
     * confirmed.
     * <p>
     * If the signal implementation supports transactions, then reading the
     * value in a regular (i.e. {@link Type#STAGED}) transaction makes the
     * transaction depend on the value so that the transaction fails in case the
     * signal value is changed concurrently.
     * <p>
     * Reading the value inside an {@link #unboundEffect(EffectAction)} or
     * {@link #cached(Signal)} callback sets up that effect or cached signal to
     * depend on the signal.
     * <p>
     * This method must only be called within a reactive context such as an
     * effect, cached signal, an explicit {@link #untracked(ValueSupplier)}
     * block, or a {@link #runInTransaction(TransactionTask) transaction}.
     * Calling it outside such a context throws an
     * {@link IllegalStateException}. Use {@link #peek()} for one-time reads
     * that do not need dependency tracking.
     *
     * @return the signal value
     * @throws IllegalStateException
     *             if called outside a reactive context
     */
    T get();

    /**
     * Reads the value without setting up any dependencies. This method returns
     * the same value as {@link #get()} but without creating a dependency when
     * used inside a transaction, effect or cached signal.
     * <p>
     * Unlike {@link #get()}, this method can be called outside a reactive
     * context and is the recommended way to read a signal value for one-time
     * use, such as logging, assertions, or initializing non-reactive UI.
     *
     * @return the signal value
     */
    default T peek() {
        /*
         * Subclasses are encouraged to use an approach with less overhead than
         * what this very generic implementation can do.
         */
        return untracked(() -> get());
    }

    /**
     * Creates a simple computed signal based on a mapper function that is
     * passed the value of this signal. If the mapper function accesses other
     * signal values, then the computed signal will also depend on those
     * signals.
     *
     * @param <C>
     *            the computed signal type
     * @param mapper
     *            the mapper function to use, not <code>null</code>
     * @return the computed signal, not <code>null</code>
     */
    default <C extends @Nullable Object> Signal<C> map(
            SignalMapper<T, C> mapper) {
        return () -> mapper.map(get());
    }

    /*
     * These are a bunch of public access points to API that is originally
     * implemented in classes in the .impl package. These methods are unit
     * tested from the same class that tests the implementation class.
     */

    /**
     * Creates a signal effect that is owned by a given component. The effect is
     * active while the component is attached and inactive while it is detached.
     * <p>
     * Example of usage:
     *
     * <pre>
     * Signal.effect(myComponent, () -> {
     *     Notification.show("Signal value is " + someSignal.get());
     * });
     * </pre>
     * <p>
     * The effect runs once right away, also when the component is not attached
     * yet. While the component is attached, the effect runs again whenever a
     * signal it read has changed. While the component is detached, the effect
     * doesn't run. When the component is attached again, the effect runs if a
     * signal it read has changed in the meantime.
     * <p>
     * An effect created in a constructor therefore first runs before the
     * component is attached: {@link Component#getUI()} is empty, and an
     * exception thrown by that run goes to the uncaught exception handler of
     * the current thread instead of the session error handler. This method
     * still throws {@link MissingSignalUsageException} if the first run reads
     * no signal, even if it failed before reading one. It throws
     * {@link DeniedSignalUsageException} if the first run reads a signal where
     * that is not allowed. To use the UI in the effect, create the effect on
     * attach and close it on detach:
     *
     * <pre>
     * whenAttached(ui -&gt; Signal.effect(this,
     *         () -&gt; label.setText(ui.localeSignal().get().toString())));
     * </pre>
     * <p>
     * Otherwise, create the effect once in the component constructor. It then
     * becomes active and inactive as the owner component is attached and
     * detached.
     *
     * @param owner
     *            the owner component for which the effect is applied, must not
     *            be <code>null</code>
     * @param effectFunction
     *            the effect function to be executed when any dependency is
     *            changed, must not be <code>null</code>
     * @return a {@link Registration} that can be used to remove the effect
     *         function
     * @since 25.1.1
     */
    static Registration effect(Component owner, EffectAction effectFunction) {
        return ElementEffect.effect(owner.getElement(), effectFunction);
    }

    /**
     * Creates a signal effect that is owned by a given component. The effect is
     * active while the component is attached and inactive while it is detached.
     * The action receives an {@link EffectContext} providing information about
     * why the effect is running (initial render, effect owner's request, or
     * background change).
     * <p>
     * Example of usage:
     *
     * <pre>
     * Signal.effect(this, ctx -&gt; {
     *     span.getElement().setText("$" + price.get());
     *     if (ctx.isBackgroundChange()) {
     *         span.getElement().flashClass("highlight");
     *     }
     * });
     * </pre>
     * <p>
     * The effect runs once right away, also when the component is not attached
     * yet. While the component is attached, the effect runs again whenever a
     * signal it read has changed. While the component is detached, the effect
     * doesn't run. When the component is attached again, the effect runs if a
     * signal it read has changed in the meantime. Like the first run, that run
     * has {@link EffectContext#isInitialRun()} returning {@code true}.
     * <p>
     * An effect created in a constructor therefore first runs before the
     * component is attached: {@link Component#getUI()} is empty, and an
     * exception thrown by that run goes to the uncaught exception handler of
     * the current thread instead of the session error handler. This method
     * still throws {@link MissingSignalUsageException} if the first run reads
     * no signal, even if it failed before reading one. It throws
     * {@link DeniedSignalUsageException} if the first run reads a signal where
     * that is not allowed. To use the UI in the effect, create the effect on
     * attach and close it on detach:
     *
     * <pre>
     * whenAttached(ui -&gt; Signal.effect(this,
     *         () -&gt; label.setText(ui.localeSignal().get().toString())));
     * </pre>
     * <p>
     * Otherwise, create the effect once in the component constructor. It then
     * becomes active and inactive as the owner component is attached and
     * detached.
     *
     * @param owner
     *            the owner component for which the effect is applied, must not
     *            be <code>null</code>
     * @param effectFunction
     *            the context-aware effect function, must not be
     *            <code>null</code>
     * @return a {@link Registration} that can be used to remove the effect
     *         function
     * @since 25.1.1
     */
    static Registration effect(Component owner,
            ContextualEffectAction effectFunction) {
        return ElementEffect.effect(owner.getElement(), effectFunction);
    }

    /**
     * Creates an unbound signal effect with the given action. The action is run
     * when the effect is created and is subsequently run again whenever there's
     * a change to any signal value that was read during the last invocation.
     * <p>
     * An unbound effect executes without holding the session lock, similar to a
     * background thread. If the effect action needs to modify components or
     * other UI state, it must explicitly acquire the lock using
     * {@link com.vaadin.flow.component.UI#access(com.vaadin.flow.server.Command)}.
     * This applies even when creating the effect while already holding the
     * session lock, as the effect callbacks run independently and may execute
     * after the session has expired or been invalidated.
     * <p>
     * Consider using {@link #effect(Component, EffectAction)} instead to tie
     * the effect lifecycle to a component and automatically manage the session
     * lock.
     *
     * @param action
     *            the effect action to use, not <code>null</code>
     * @return a {@link Registration} that can be used to close the effect so
     *         that it no longer listens to signal changes, not
     *         <code>null</code>
     */
    static Registration unboundEffect(EffectAction action) {
        Effect effect = new Effect(Objects.requireNonNull(action));
        return effect::dispose;
    }

    /**
     * Creates a new computed signal with the given computation callback. A
     * computed signal behaves like a regular signal except that the value is
     * not directly set but instead computed from other signals. The value is
     * computed again every time the value is read. Use {@link #cached(Signal)}
     * to create a signal that computes a new value only if any of the dependent
     * signals might have changed.
     * <p>
     * A computed signal can also be defined directly as a lambda expression.
     * Using this method enables type inference in cases where the target type
     * isn't explicitly defined.
     * 
     * <pre>
     * // Type must be explicitly defined for a direct lambda expression
     * Signal&lt;Integer&gt; signal = () -&gt; stringSignal.get().length();
     * 
     * // Type can be inferred by wrapping in computed()
     * var signal = Signal.computed(() -&gt; stringSignal.get().length());
     * </pre>
     *
     * @param <T>
     *            the signal type
     * @param computation
     *            the computation callback, not <code>null</code>
     * @return the computed signal, not <code>null</code>
     */
    static <T extends @Nullable Object> Signal<T> computed(
            SignalComputation<T> computation) {
        return Objects.requireNonNull(computation)::compute;
    }

    /**
     * Creates a new cached signal based on the given inner signal. The inner
     * signal is typically a computed signal performing an expensive computation
     * based on other signal values. When getting the value of this signal, a
     * previously cached value will be used if available as long as that value
     * is still valid. The cached value remains valid until the value changes
     * for any of the inner signals.
     * <p>
     * If a {@link RuntimeException} is thrown when getting the value of the
     * inner signal, then that exception will be re-thrown when accessing the
     * value of this signal. An {@link Signal#unboundEffect(EffectAction)
     * effect} or outer cached signal that uses the value from a cached signal
     * will not be invalidated if the inner signal is invalidated but holds the
     * same value as before invalidation.
     * 
     * @param <T>
     *            the signal type
     * @param innerSignal
     *            the inner signal, not <code>null</code>
     * @return the cached signal not <code>null</code>
     */
    static <T extends @Nullable Object> Signal<T> cached(
            Signal<T> innerSignal) {
        return new CachedSignal<>(innerSignal);
    }

    /**
     * Creates a new computed signal containing the negation of the provided
     * boolean-valued signal.
     *
     * @param signal
     *            the boolean-valued signal to negate, not <code>null</code>
     * @return the negated signal, not <code>null</code>
     */
    static Signal<Boolean> not(Signal<Boolean> signal) {
        return Objects.requireNonNull(signal).map(value -> !value);
    }

    /**
     * Runs the provided supplier in a transaction. All signal operations
     * performed within the transaction will be staged and atomically committed
     * at the end of the transaction. The commit fails and doesn't apply any of
     * the commands if any of the commands fail. Reading a signal value within a
     * transaction will make the transaction depend on that value so that the
     * transaction fails if the signal value has been changed concurrently.
     * <p>
     * The value returned by the supplier will be available from the returned
     * operation instance. The result of the operation will be set based on
     * whether the transaction was successfully committed once the status is
     * confirmed.
     *
     * @see #runInTransaction(ValueSupplier)
     *
     * @param <T>
     *            the type returned by the supplier
     * @param transactionTask
     *            the supplier to run, not <code>null</code>
     * @return a transaction operation containing the supplier return value and
     *         the eventual result
     */
    static <T extends @Nullable Object> TransactionOperation<T> runInTransaction(
            ValueSupplier<T> transactionTask) {
        return Transaction.runInTransaction(transactionTask);
    }

    /**
     * Runs the provided runnable in a transaction. All signal operations
     * performed within the transaction will be staged and atomically committed
     * at the end of the transaction. The commit fails and doesn't apply any of
     * the commands if any of the commands fail. Reading a signal value within a
     * transaction will make the transaction depend on that value so that the
     * transaction fails if the signal value has been changed concurrently.
     * <p>
     * The result of the operation will be set based on whether the transaction
     * was successfully committed once the status is confirmed.
     *
     * @see Signal#runInTransaction(ValueSupplier)
     *
     * @param transactionTask
     *            the runnable to run, not <code>null</code>
     * @return a transaction operation containing the supplier return value and
     *         the eventual result
     */
    static TransactionOperation<Void> runInTransaction(
            TransactionTask transactionTask) {
        return Transaction.runInTransaction(transactionTask);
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
    static <T extends @Nullable Object> T runWithoutTransaction(
            ValueSupplier<T> task) {
        return Transaction.runWithoutTransaction(task);
    }

    /**
     * Runs the given task outside any transaction. The current transaction will
     * be restored after the task has been run.
     *
     * @param task
     *            the task to run, not <code>null</code>
     */
    static void runWithoutTransaction(TransactionTask task) {
        Transaction.runWithoutTransaction(task);
    }

    /**
     * Runs the given supplier without tracking dependencies for signals that
     * are read within the supplier. This has the same effect as {@link #peek()}
     * but is effective for an entire code block rather than just a single
     * invocation.
     *
     * @param <T>
     *            the supplier type
     * @param task
     *            the supplier task to run, not <code>null</code>
     * @return the value returned from the supplier
     */
    static <T extends @Nullable Object> T untracked(ValueSupplier<T> task) {
        /*
         * Note that there's no Runnable overload since the whole point of
         * untracked is to read values.
         */
        return UsageTracker.untracked(task);
    }
}
