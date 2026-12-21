/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SignalEnvironmentTest extends SignalTestBase {

    @Test
    void registerAndUnregister_environmentIsUsedUntilUnregistered() {
        Thread testThread = Thread.currentThread();
        AtomicInteger count = new AtomicInteger();

        SignalEnvironment environment = new SignalEnvironment() {
            @Override
            public boolean isActive() {
                return Thread.currentThread() == testThread;
            }

            @Override
            public Executor getResultNotifier() {
                count.incrementAndGet();
                return Runnable::run;
            }

            @Override
            public Executor getEffectDispatcher() {
                return Runnable::run;
            }
        };

        SignalEnvironment.getCurrentResultNotifier();
        assertEquals(0, count.get());

        Runnable unregister = SignalEnvironment.register(environment);
        try {
            SignalEnvironment.getCurrentResultNotifier();
            assertEquals(1, count.get());
        } finally {
            unregister.run();
        }

        SignalEnvironment.getCurrentResultNotifier();
        assertEquals(1, count.get());
    }

    @Test
    void isActive_environmentUsedOnlyWhenActive() {
        ThreadLocal<Boolean> active = new ThreadLocal<Boolean>();
        AtomicInteger count = new AtomicInteger();

        SignalEnvironment environment = new SignalEnvironment() {
            @Override
            public boolean isActive() {
                return active.get() == Boolean.TRUE;
            }

            @Override
            public Executor getResultNotifier() {
                count.incrementAndGet();
                return Runnable::run;
            }

            @Override
            public Executor getEffectDispatcher() {
                return Runnable::run;
            }
        };

        Runnable unregister = SignalEnvironment.register(environment);
        try {
            SignalEnvironment.getCurrentResultNotifier();
            assertEquals(0, count.get());

            active.set(Boolean.TRUE);
            SignalEnvironment.getCurrentResultNotifier();
            assertEquals(1, count.get());
        } finally {
            unregister.run();
        }
    }

    @Test
    void resultNotifier_noNotifier_runsImmediately() {
        AtomicInteger count = new AtomicInteger();

        SignalEnvironment.getCurrentResultNotifier()
                .execute(() -> count.incrementAndGet());

        assertEquals(1, count.get());
    }

    @Test
    void resultNotifier_notifierDefined_runsThroughDefinedNotifier() {
        AtomicInteger count = new AtomicInteger();

        TestExecutor notifier = useTestResultNotifier();

        SignalEnvironment.getCurrentResultNotifier()
                .execute(() -> count.incrementAndGet());
        assertEquals(0, count.get());

        notifier.runPendingTasks();
        assertEquals(1, count.get());
    }

    @Test
    void effectDispatcher_noDispathcer_runsImmediately() {
        AtomicInteger count = new AtomicInteger();

        SignalEnvironment.getDefaultEffectDispatcher()
                .execute(() -> count.incrementAndGet());

        assertEquals(1, count.get());
    }

    @Test
    void effectDispatcher_setWhenDispatching_runThroughDispatcher() {
        AtomicInteger count = new AtomicInteger();

        TestExecutor testDispatcher = useTestEffectDispatcher();

        SignalEnvironment.getDefaultEffectDispatcher()
                .execute(() -> count.incrementAndGet());
        assertEquals(0, count.get());

        testDispatcher.runPendingTasks();
        assertEquals(1, count.get());
    }
}
