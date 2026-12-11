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
package com.vaadin.flow.signals.local;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.impl.TransientListener;
import com.vaadin.flow.signals.impl.UsageTracker;
import com.vaadin.flow.signals.impl.UsageTracker.Usage;

/**
 * Base class for local signals providing shared listener notification, usage
 * tracking, and value access logic.
 *
 * @param <T>
 *            the signal value type
 * @since 25.1
 */
public abstract class AbstractLocalSignal<T extends @Nullable Object>
        implements Signal<T> {

    private final List<TransientListener> listeners = new ArrayList<>();
    private final ReentrantLock lock = new ReentrantLock();
    private int version;
    private T signalValue;
    private transient @Nullable VaadinSession ownerSession;

    /**
     * Creates a new signal with the given initial value.
     *
     * @param initialValue
     *            the initial value
     */
    protected AbstractLocalSignal(T initialValue) {
        this.signalValue = initialValue;
    }

    /**
     * Hook for subclasses to perform precondition checks before accessing the
     * value. Called while holding the lock. The base implementation verifies
     * that the signal is not accessed from a different session than the one
     * that first used it.
     */
    protected void checkPreconditions() {
        VaadinSession currentSession = VaadinSession.getCurrent();
        if (currentSession == null) {
            return;
        }
        if (ownerSession == null) {
            ownerSession = currentSession;
        } else if (ownerSession != currentSession) {
            throw new IllegalStateException("This " + getClass().getSimpleName()
                    + " instance was created in one VaadinSession but"
                    + " is being accessed from another. This typically"
                    + " happens when a local signal is stored in a"
                    + " static field or an application-scoped bean."
                    + " Use SharedValueSignal or SharedListSignal"
                    + " instead for state that is shared across"
                    + " sessions.");
        }
    }

    @Override
    public T get() {
        if (!UsageTracker.isGetAllowed()) {
            throw new IllegalStateException(
                    "Signal.get() was called outside a reactive context. "
                            + "Use peek() to read the value without setting up "
                            + "dependency tracking, or use "
                            + "Signal.untracked(() -> signal.get()) to "
                            + "explicitly opt out.");
        }
        lock.lock();
        try {
            checkPreconditions();
            if (UsageTracker.isActive()) {
                UsageTracker.registerUsage(createUsage());
            }
            return signalValue;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public T peek() {
        lock.lock();
        try {
            checkPreconditions();
            return signalValue;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Acquires the lock. Must be followed by {@link #unlock()} in a finally
     * block.
     */
    protected void lock() {
        lock.lock();
    }

    /**
     * Releases the lock.
     */
    protected void unlock() {
        lock.unlock();
    }

    /**
     * Attempts to acquire the lock without blocking.
     *
     * @return true if the lock was acquired, false otherwise
     */
    protected boolean tryLock() {
        return lock.tryLock();
    }

    /**
     * Asserts that the current thread holds the lock.
     */
    protected void assertLockHeld() {
        assert lock.isHeldByCurrentThread();
    }

    /**
     * Gets the current signal value. Must be called while holding the lock.
     *
     * @return the current value
     */
    protected T getSignalValue() {
        assertLockHeld();
        return signalValue;
    }

    /**
     * Gets the current signal value without checking that the lock is held.
     * Only use when the caller ensures thread-safety through other means.
     *
     * @return the current value
     */
    protected T getSignalValueUnsafe() {
        return signalValue;
    }

    /**
     * Sets the signal value and notifies all registered listeners. Must be
     * called while holding the lock.
     *
     * @param value
     *            the new value
     */
    protected void setSignalValue(T value) {
        assertLockHeld();
        this.signalValue = value;
        version++;
        List<TransientListener> copy = List.copyOf(listeners);
        listeners.clear();
        for (var listener : copy) {
            if (listener.invoke(false)) {
                listeners.add(listener);
            }
        }
    }

    /**
     * Creates a Usage object for tracking changes from the current version.
     * Must be called while holding the lock.
     *
     * @return a Usage object for change detection
     */
    private Usage createUsage() {
        assertLockHeld();
        int originalVersion = version;
        return new Usage() {
            @Override
            public boolean hasChanges() {
                lock.lock();
                try {
                    return version != originalVersion;
                } finally {
                    lock.unlock();
                }
            }

            @Override
            public Registration onNextChange(TransientListener listener) {
                lock.lock();
                try {
                    if (hasChanges()) {
                        if (!listener.invoke(true)) {
                            return () -> {
                            };
                        }
                    }
                    listeners.add(listener);
                    return () -> {
                        lock.lock();
                        try {
                            listeners.remove(listener);
                        } finally {
                            lock.unlock();
                        }
                    };
                } finally {
                    lock.unlock();
                }
            }

            @Override
            public Registration onNextWrite(TransientListener listener) {
                lock.lock();
                try {
                    // Every set notifies the listeners, so just add it
                    listeners.add(listener);
                    return () -> {
                        lock.lock();
                        try {
                            listeners.remove(listener);
                        } finally {
                            lock.unlock();
                        }
                    };
                } finally {
                    lock.unlock();
                }
            }
        };
    }

    /**
     * Returns the lock for testing purposes.
     *
     * @return the lock
     */
    ReentrantLock getLock() {
        return lock;
    }
}
