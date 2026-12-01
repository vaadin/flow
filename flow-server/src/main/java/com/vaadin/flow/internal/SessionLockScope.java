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
package com.vaadin.flow.internal;

import java.util.Map;
import java.util.function.Consumer;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinSession;

/**
 * Holds the lock of a session and restores the current instances when the lock
 * is released, for use with try-with-resources.
 * <p>
 * Code that sets the current UI for work it does with the session lock held
 * uses this so that no code runs with a current UI without holding the lock of
 * its session: the current instances that were in place before locking are
 * restored right after unlocking, also when unlocking fails. The locked session
 * is current until it is unlocked, as deadlock detection and the access tasks
 * that unlocking runs rely on it.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.5
 */
public final class SessionLockScope implements AutoCloseable {

    private final Runnable unlock;
    private final Map<Class<?>, CurrentInstance> instances;
    private Consumer<RuntimeException> unlockFailureHandler;

    private SessionLockScope(Runnable unlock,
            Map<Class<?>, CurrentInstance> instances) {
        this.unlock = unlock;
        this.instances = instances;
    }

    /**
     * Locks the given session and makes it the current session, remembering the
     * current instances so that {@link #close()} can restore them.
     *
     * @param session
     *            the session to lock, not <code>null</code>
     * @return the scope that unlocks the session when closed, not
     *         <code>null</code>
     */
    public static SessionLockScope lock(VaadinSession session) {
        Map<Class<?>, CurrentInstance> instances = CurrentInstance
                .getInstances();
        session.lock();
        VaadinSession.setCurrent(session);
        return new SessionLockScope(session::unlock, instances);
    }

    /**
     * Acquires the lock needed for accessing the state of the given UI and
     * makes the session and the UI current until the scope is closed. With
     * {@link VaadinSession#isUILockingEnabled() UI locking}, only the lock of
     * the UI is acquired, otherwise, or if the UI is <code>null</code> or not
     * attached to the session, the session lock is acquired, see
     * {@link VaadinSession#lockForUI(VaadinSession, UI)}.
     *
     * @param session
     *            the session of the UI, not <code>null</code>
     * @param ui
     *            the UI to lock and make current, or <code>null</code> to lock
     *            the session without a current UI
     * @return the scope that releases the lock when closed, not
     *         <code>null</code>
     */
    public static SessionLockScope lockForUI(VaadinSession session, UI ui) {
        Map<Class<?>, CurrentInstance> instances = CurrentInstance
                .getInstances();
        Runnable unlock = VaadinSession.lockForUI(session, ui);
        VaadinSession.setCurrent(session);
        UI.setCurrent(ui);
        return new SessionLockScope(unlock, instances);
    }

    /**
     * Locks the given session and makes it and the given UI current until the
     * scope is closed.
     *
     * @param session
     *            the session to lock, not <code>null</code>
     * @param ui
     *            the UI to make current, or <code>null</code> to have no
     *            current UI while the session is locked
     * @return the scope that unlocks the session when closed, not
     *         <code>null</code>
     */
    public static SessionLockScope lock(VaadinSession session, UI ui) {
        SessionLockScope scope = lock(session);
        UI.setCurrent(ui);
        return scope;
    }

    /**
     * Sets a handler for an exception thrown when {@link #close()} unlocks the
     * session. The handler gets the exception instead of it being thrown from
     * {@link #close()}, for code that can only log such a failure, e.g. because
     * the session error handler would need the lock.
     *
     * @param unlockFailureHandler
     *            the handler for an exception thrown by unlocking the session,
     *            not <code>null</code>
     * @return this scope, for chaining
     */
    public SessionLockScope onUnlockFailure(
            Consumer<RuntimeException> unlockFailureHandler) {
        this.unlockFailureHandler = unlockFailureHandler;
        return this;
    }

    /**
     * Unlocks the session and then makes the instances that were current before
     * locking the only current instances, also when unlocking fails. An
     * exception thrown by unlocking is passed to the handler set with
     * {@link #onUnlockFailure(Consumer)}, or thrown if there is none.
     */
    @Override
    public void close() {
        try {
            unlock.run();
        } catch (RuntimeException e) {
            if (unlockFailureHandler == null) {
                throw e;
            }
            unlockFailureHandler.accept(e);
        } finally {
            CurrentInstance.clearAll();
            CurrentInstance.restoreInstances(instances);
        }
    }
}
