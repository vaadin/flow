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
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.POJONode;

import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.MissingSignalUsageException;
import com.vaadin.flow.signals.Node.Data;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.function.EffectAction;
import com.vaadin.flow.signals.impl.UsageTracker.Usage;
import com.vaadin.flow.signals.shared.AbstractSharedSignal;
import com.vaadin.flow.signals.shared.SharedNodeSignal;
import com.vaadin.flow.signals.shared.impl.SynchronousSignalTree;

/**
 * A signal that caches the value of an inner signal. The inner signal is
 * typically a computed signal performing an expensive computation that should
 * be run again only if any of its dependencies has changed.
 * <p>
 * If an exception is thrown when getting the value of the inner signal, then
 * that exception will be re-thrown when accessing the value of this signal. An
 * {@link Signal#unboundEffect(EffectAction) effect} or outer cached signal that
 * uses the value from a cached signal will not be invalidated if the
 * computation is run again but produces the same value as before. Exceptions
 * are compared by identity, so a new exception from the computation always
 * invalidates them.
 *
 * @param <T>
 *            the value type
 * @since 25.1
 */
public class CachedSignal<T extends @Nullable Object>
        extends AbstractSharedSignal<T> {

    /*
     * This state is never supposed to be synchronized across a cluster or to
     * Hilla clients.
     */
    private record CacheState(@Nullable Object value,
            @Nullable Exception exception, Usage dependencies,
            List<CachedSignal<?>> cachedDependencies,
            boolean withoutUsage) implements Serializable {
    }

    /*
     * A named class so that an outer cached signal can recognize which of its
     * dependencies are cached signals.
     */
    private static final class CachedUsage implements Usage {
        private final CachedSignal<?> owner;
        private final Usage superUsage;

        private CachedUsage(CachedSignal<?> owner, Usage superUsage) {
            this.owner = owner;
            this.superUsage = superUsage;
        }

        @Override
        public boolean hasChanges() {
            return superUsage.hasChanges();
        }

        @Override
        public Registration onNextChange(TransientListener listener) {
            return register(listener, false);
        }

        @Override
        public Registration onNextWrite(TransientListener listener) {
            return register(listener, true);
        }

        private Registration register(TransientListener listener,
                boolean anyWrite) {
            Registration uncount = owner.countActiveExternalListener();

            // avoid lambda to allow proper deserialization
            TransientListener usageListener = new TransientListener() {
                @Override
                public boolean invoke(boolean immediate) {
                    boolean listenToNext = listener.invoke(immediate);
                    if (!listenToNext) {
                        uncount.remove();
                    }
                    return listenToNext;
                }
            };

            Registration superCleanup = anyWrite
                    ? superUsage.onNextWrite(usageListener)
                    : superUsage.onNextChange(usageListener);

            return () -> {
                superCleanup.remove();
                uncount.remove();
            };
        }
    }

    private final Signal<T> inner;

    private int dependentCount = 0;
    private @Nullable Registration dependencyRegistration;

    /*
     * Identifies the latest attempt to (re)listen to the dependencies. Every
     * revalidation and every teardown of the last external listener bumps it
     * while holding the monitor. Because dependency listeners are
     * (un)registered without the monitor held -- to avoid an ABBA deadlock
     * between this signal's monitor and a dependency's SignalTree lock (see
     * #25166) -- several attempts can run concurrently; only the one whose
     * captured generation still matches is allowed to install its registration,
     * so the most recent attempt always wins and stale attempts remove their
     * registration instead of leaking it.
     */
    private long generation = 0;

    /*
     * Guards dependentCount, dependencyRegistration and generation. A leaf lock
     * so that the invariant "never hold it while calling into a signal tree" is
     * enforced (see LeafLock and #25166).
     */
    private final LeafLock lock = new LeafLock("CachedSignal");

    /**
     * Creates a new cached signal with the provided inner signal.
     *
     * @param inner
     *            a signal to wrap, not null
     */
    public CachedSignal(Signal<T> inner) {
        super(new SynchronousSignalTree(true), Id.ZERO, ANYTHING_GOES);
        this.inner = Objects.requireNonNull(inner);
    }

    /**
     * As long as nobody listens to changes to this cached signal, we can just
     * re-validate on demand every time the value is read. But when there's at
     * least one active listener, we need to actively listen to changes in our
     * dependencies.
     * <p>
     * Whenever a dependency changes, we run {@link #getValidState(Data)}. This
     * causes the inner signal to be read again. If that leads to a new value in
     * the tree, then the {@link Usage} from the super class will be triggered
     * which in notifies out external listeners.
     * <p>
     * We have just a single set of internal listeners on our dependencies even
     * if there are multiple external listeners so that the inner signal is read
     * only once. We keep track of how many active external listeners we have so
     * that our internal listener is active if and only if there's at least one
     * active external listener.
     */
    private void revalidateAndListen() {
        Registration staleRegistration;
        long myGeneration;
        try (var ignored = lock.lock()) {
            if (dependentCount == 0) {
                // Nobody is listening anymore; the un-count path owns teardown.
                return;
            }
            // This attempt becomes the latest one; any concurrent attempt that
            // captured an earlier generation discards its registration.
            myGeneration = ++generation;
            // Capture and clear listeners on old dependencies, but remove them
            // outside the monitor (see below).
            staleRegistration = dependencyRegistration;
            dependencyRegistration = null;
        }

        // Clear listeners on old dependencies. Removal acquires the
        // dependency's SignalTree lock, so it must run without the monitor held
        // to avoid an ABBA deadlock with a thread committing a change to a
        // dependency while holding that lock (see #25166).
        if (staleRegistration != null) {
            staleRegistration.remove();
        }

        // Read inner value to get new dependencies. Reading dependencies (and
        // possibly submitting the refreshed cache value) acquires tree locks,
        // so this must likewise run without the monitor held.
        CacheState state = getValidState(data(Transaction.getCurrent()));

        // avoid lambda to allow proper deserialization
        TransientListener usageListener = new TransientListener() {
            @Override
            public boolean invoke(boolean immediate) {
                revalidateAndListen();
                return false;
            }
        };
        /*
         * Listen to the new dependencies. When the computation read no signal,
         * the dependencies are the previous ones, and their usages compare with
         * values that may have changed already or may come back, so listen to
         * the next write instead. Registering also acquires the dependency tree
         * locks and thus runs without the monitor held.
         */
        Registration newRegistration = state.withoutUsage
                ? state.dependencies.onNextWrite(usageListener)
                : state.dependencies.onNextChange(usageListener);

        boolean superseded;
        try (var ignored = lock.lock()) {
            // Discard if nobody is listening anymore or a newer attempt
            // superseded this one. Removing the listener we just registered
            // avoids leaking it on the dependency trees.
            superseded = dependentCount == 0 || generation != myGeneration;
            if (!superseded) {
                dependencyRegistration = newRegistration;
            }
        }
        if (superseded) {
            newRegistration.remove();
        }
    }

    /**
     * Increase the number of active external listeners and start listening to
     * our dependencies if previously had no external listener.
     *
     * @return a callback to count back down again, not <code>null</code>
     */
    private Registration countActiveExternalListener() {
        boolean startListening;
        try (var ignored = lock.lock()) {
            startListening = dependentCount++ == 0;
        }
        // Avoid counting down multiple times
        AtomicBoolean removed = new AtomicBoolean();

        Registration uncount = () -> {
            if (!removed.getAndSet(true)) {
                /*
                 * Decrease the number of active external listeners and stop
                 * listening to our dependencies if there are no more external
                 * listeners. The registration is captured under the monitor but
                 * removed outside it, since removal acquires the dependency's
                 * SignalTree lock (see #25166).
                 */
                Registration toRemove = null;
                try (var ignored = lock.lock()) {
                    if (--dependentCount == 0) {
                        // Supersede any revalidation in flight so it discards
                        // its registration instead of installing it.
                        ++generation;
                        toRemove = dependencyRegistration;
                        dependencyRegistration = null;
                    }
                }
                if (toRemove != null) {
                    toRemove.remove();
                }
            }
        };

        // Start listening outside the monitor: revalidateAndListen acquires
        // dependency tree locks (see #25166).
        if (startListening) {
            try {
                revalidateAndListen();
            } catch (Exception e) {
                // Also an undeclared checked exception from the computation
                // Count down again so that the next listener starts listening
                uncount.remove();
                throw e;
            }
        }
        return uncount;
    }

    /**
     * {@inheritDoc}
     * <p>
     * The usage instance from the super implementation is wrapped to count how
     * many active external listeners there are. The external listener might
     * become inactive either by returning <code>false</code> or through
     * explicit unregistering, so both those sources are wrapped to accurately
     * keep track of when the listener is no longer active.
     * <p>
     * The provided data is ignored and the data is instead read again from the
     * transaction. Extracting the value may have stored a recomputed state in
     * this signal, and the usage must use that state rather than the state that
     * was current before extracting the value as its baseline.
     */
    @Override
    protected Usage createUsage(Transaction transaction, @Nullable Data data) {
        return new CachedUsage(this,
                super.createUsage(transaction, data(transaction)));
    }

    private CacheState getValidState(@Nullable Data data) {
        Set<CachedSignal<?>> refreshed = Collections
                .newSetFromMap(new IdentityHashMap<>());
        refreshed.add(this);
        return getValidState(data, refreshed);
    }

    private CacheState getValidState(@Nullable Data data,
            Set<CachedSignal<?>> refreshed) {
        CacheState state = readState(data);

        if (state == null || state.withoutUsage
                || state.dependencies.hasChanges()
                || refreshCachedDependencies(state, refreshed)) {
            @Nullable
            Object[] holder = new @Nullable Object[2];
            List<Usage> usages = new ArrayList<>();
            List<CachedSignal<?>> cachedDependencies = new ArrayList<>();
            UsageTracker.track(() -> {
                try {
                    holder[0] = inner.get();
                } catch (Exception e) {
                    // Also a checked exception that the inner signal throws
                    // without declaring it, so that it is cached as well
                    holder[1] = e;
                }
            }, usage -> {
                usages.add(usage);
                if (usage instanceof CachedUsage cachedUsage
                        && !cachedDependencies.contains(cachedUsage.owner)) {
                    cachedDependencies.add(cachedUsage.owner);
                }
            });
            Usage dependencies = UsageTracker.combine(usages);
            if (dependencies == UsageTracker.NO_USAGE) {
                /*
                 * Without a previous state there is nothing to depend on, so
                 * nothing is stored and readers do not register a usage: a
                 * computation that failed before reading any signal rethrows
                 * its exception. Otherwise the exception is stored together
                 * with the previous dependencies: they are the only signals
                 * whose change can make the computation read signals again.
                 * Their usages compare with old values, which can come back, so
                 * every read computes again until it succeeds, and a listener
                 * waits for the next write to them. While the computation keeps
                 * reading no signal, the stored state is kept, so that readers
                 * are not invalidated on every read. A new exception from the
                 * computation is still thrown to the reader, but not stored:
                 * each one is a change, so storing it would run listeners again
                 * on every read.
                 */
                if (state == null) {
                    if (holder[1] != null) {
                        throw CachedSignal.<RuntimeException> rethrow(
                                (Exception) holder[1]);
                    }
                    throw new MissingSignalUsageException(
                            "A computing inner signal must read at least one other signal value.");
                }
                if (state.withoutUsage) {
                    if (holder[1] != null) {
                        return new CacheState(null, (Exception) holder[1],
                                state.dependencies, state.cachedDependencies,
                                true);
                    }
                    return state;
                }
                Exception exception = holder[1] != null ? (Exception) holder[1]
                        : new MissingSignalUsageException(
                                "A computing inner signal must read at least one other signal value.");
                state = new CacheState(null, exception, state.dependencies,
                        state.cachedDependencies, true);
            } else {
                @Nullable
                Object value = holder[0];
                @Nullable
                Exception exception = (Exception) holder[1];

                state = new CacheState(value, exception, dependencies,
                        List.copyOf(cachedDependencies), false);
            }

            CacheState finalState = state;
            Effect.runInReadTriggeredUpdateContext(
                    () -> submit(new SignalCommand.SetCommand(Id.random(), id(),
                            new CachedPOJONode(finalState))));
        }

        return state;
    }

    /*
     * Without active listeners, a cached dependency is revalidated only when it
     * is read, so the value stored in its tree may be stale and
     * dependencies.hasChanges() misses a change that comes through it.
     * Revalidate cached dependencies in the order they were read, each at most
     * once per read, and stop at the first change so that dependencies that the
     * computation will no longer read are not revalidated. A dependency whose
     * computation reads no signal stores the exception as its state, so the
     * change reaches this computation like any other exception.
     */
    private static boolean refreshCachedDependencies(CacheState state,
            Set<CachedSignal<?>> refreshed) {
        for (CachedSignal<?> dependency : state.cachedDependencies) {
            if (refreshed.add(dependency)) {
                dependency.getValidState(
                        dependency.data(Transaction.getCurrent()), refreshed);
                if (state.dependencies.hasChanges()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static @Nullable CacheState readState(@Nullable Data data) {
        if (data == null) {
            return null;
        }

        JsonNode value = data.value();
        if (value == null) {
            return null;
        }

        return extractState(value);
    }

    private static CacheState extractState(JsonNode json) {
        CachedPOJONode pojoNode = (CachedPOJONode) json;
        return (CacheState) pojoNode.getPojo();
    }

    /*
     * Rethrows a cached exception as it was thrown, also when it is a checked
     * exception that the inner signal threw without declaring it.
     */
    @SuppressWarnings("unchecked")
    private static <E extends Exception> E rethrow(Exception exception)
            throws E {
        throw (E) exception;
    }

    private static class CachedPOJONode extends POJONode
            implements Serializable {

        public CachedPOJONode(Object v) {
            super(v);
        }
    }

    @Override
    protected @Nullable T extractValue(@Nullable Data data) {
        CacheState state = getValidState(data);

        if (state.exception != null) {
            throw CachedSignal.<RuntimeException> rethrow(state.exception);
        }

        @SuppressWarnings("unchecked")
        T value = (T) state.value;
        return value;
    }

    /**
     * {@inheritDoc}
     * <p>
     * A cached signal depends on whether it has a state. When it has one, the
     * exception is either the result of the computation or comes from a
     * dependency, and a later change of the state can fix it. Without a state,
     * the first computation read no signal, and there is nothing to depend on.
     * 
     * @since 25.4.1
     */
    @Override
    protected boolean dependsOnFailedRead(Transaction transaction) {
        return readState(data(transaction)) != null;
    }

    @Override
    protected @Nullable Object usageChangeValue(Data data) {
        JsonNode value = data.value();
        if (value == null) {
            return null;
        }
        /*
         * Compare the exception when there is one, since the value is null both
         * while throwing and when the computation returns null. Exceptions are
         * compared by identity, so each new exception is a change.
         */
        CacheState state = extractState(value);
        return state.exception != null ? state.exception : state.value;
    }

    @Override
    public T peekConfirmed() {
        throw new UnsupportedOperationException("Cannot peek a cached signal");
    }

    @Override
    public SharedNodeSignal asNode() {
        throw new UnsupportedOperationException(
                "Cannot use a cached signal as a node signal");
    }
}
