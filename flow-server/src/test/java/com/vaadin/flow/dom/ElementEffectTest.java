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
package com.vaadin.flow.dom;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasComponents;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.ComponentTracker;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.server.ErrorEvent;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.MockVaadinSession;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.DeniedSignalUsageException;
import com.vaadin.flow.signals.MissingSignalUsageException;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.function.EffectAction;
import com.vaadin.flow.signals.local.ListSignal;
import com.vaadin.flow.signals.local.ValueSignal;
import com.vaadin.flow.signals.shared.SharedListSignal;
import com.vaadin.flow.signals.shared.SharedValueSignal;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ElementEffectTest {

    private static TestService service;

    /**
     * Custom executor that queues tasks and executes them synchronously when
     * flushed. This eliminates race conditions in tests by keeping all
     * execution on the main test thread.
     */
    private static class FlushableExecutor implements Executor {
        private final List<Runnable> pendingTasks = new ArrayList<>();

        @Override
        public void execute(Runnable command) {
            pendingTasks.add(command);
        }

        /**
         * Executes all pending tasks synchronously on the calling thread.
         * Continues flushing until no more tasks are queued (handles cascading
         * task submissions).
         */
        public void flush() {
            while (!pendingTasks.isEmpty()) {
                List<Runnable> tasks = new ArrayList<>(pendingTasks);
                pendingTasks.clear();
                tasks.forEach(Runnable::run);
            }
        }
    }

    /**
     * Test service that uses FlushableExecutor instead of a background thread
     * pool for deterministic test execution.
     */
    private static class TestService extends MockVaadinServletService {
        private FlushableExecutor executor;

        @Override
        protected Executor createDefaultExecutor() {
            executor = new FlushableExecutor();
            return executor;
        }

        /**
         * Flushes all pending async tasks. This executes tasks queued in the
         * executor and then processes any UI access tasks that were queued as a
         * result.
         */
        public void flushExecutorAndAccessTasks(VaadinSession session) {
            // Flush executor tasks (effect dispatcher)
            executor.flush();

            // Process UI access tasks that were queued by the executor
            session.lock();
            try {
                runPendingAccessTasks(session);
            } finally {
                session.unlock();
            }
        }
    }

    @BeforeAll
    static void init() {
        service = new TestService();
    }

    @AfterAll
    static void clean() {
        CurrentInstance.clearAll();
        service.destroy();
    }

    @Test
    void effect_triggeredWithOwnerUILocked_effectRunSynchronously() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();

        AtomicReference<Thread> currentThread = new AtomicReference<>();
        AtomicReference<UI> currentUI = new AtomicReference<>();

        ValueSignal<Void> dependency = new ValueSignal<>(null);
        Signal.effect(ui, () -> {
            dependency.get();
            currentThread.set(Thread.currentThread());
            currentUI.set(UI.getCurrent());
        });

        assertSame(Thread.currentThread(), currentThread.get());
        assertSame(ui, currentUI.get());
    }

    @Test
    void contextAwareEffect_receivesEffectContext() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();

        ValueSignal<String> signal = new ValueSignal<>("hello");
        List<Boolean> initialRuns = new ArrayList<>();

        Signal.effect(ui, ctx -> {
            signal.get();
            initialRuns.add(ctx.isInitialRun());
        });

        assertEquals(1, initialRuns.size());
        assertTrue(initialRuns.get(0), "First execution should be initial run");

        signal.set("world");

        assertEquals(2, initialRuns.size());
        assertFalse(initialRuns.get(1),
                "Subsequent execution should not be initial run");
    }

    @Test
    void contextAwareEffect_detectsBackgroundChange() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();

        ValueSignal<String> signal = new ValueSignal<>("hello");
        List<Boolean> backgroundChanges = new ArrayList<>();

        Signal.effect(ui, ctx -> {
            signal.get();
            backgroundChanges.add(ctx.isBackgroundChange());
        });

        assertEquals(1, backgroundChanges.size());
        assertFalse(backgroundChanges.get(0),
                "Initial run should not be a background change");

        // Change signal with same UI current (simulates user request)
        signal.set("from request");

        assertEquals(2, backgroundChanges.size());
        assertFalse(backgroundChanges.get(1),
                "Change with same UI should not be a background change");

        // Clearing only VaadinRequest while the same UI is still current
        // is NOT a background change: the effect's owner UI matches
        CurrentInstance.set(VaadinRequest.class, null);

        signal.set("from same ui without request");

        assertEquals(3, backgroundChanges.size());
        assertFalse(backgroundChanges.get(2),
                "Change from same UI should not be a background change "
                        + "even without VaadinRequest");
    }

    @Test
    void bindText_returnsSignalBinding() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();
        Element span = new Element("span");
        ui.getElement().appendChild(span);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        SignalBinding<String> binding = span.bindText(signal);

        assertNotNull(binding);
    }

    @Test
    void signalBinding_onChange_receivesBindingContext() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();
        Element span = new Element("span");
        ui.getElement().appendChild(span);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<BindingContext<String>> contexts = new ArrayList<>();

        // onChange is registered after bind, executed once immediately
        span.bindText(signal).onChange(contexts::add);

        assertEquals(1, contexts.size());

        // Trigger a subsequent update
        signal.set("updated");

        assertEquals(2, contexts.size());
        BindingContext<String> ctx = contexts.get(1);
        assertFalse(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("updated", ctx.getNewValue());
        assertSame(span, ctx.getElement());

        // Trigger another update and verify context tracks correctly
        signal.set("final");

        assertEquals(3, contexts.size());
        BindingContext<String> ctx2 = contexts.get(2);
        assertFalse(ctx2.isInitialRun());
        assertEquals("updated", ctx2.getOldValue());
        assertEquals("final", ctx2.getNewValue());
        assertSame(span, ctx2.getElement());
    }

    @Test
    void signalBinding_onChange_bindThenAttach() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();
        Element span = new Element("span");

        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<BindingContext<String>> contexts = new ArrayList<>();

        // Bind before attaching to UI: the effect runs immediately as a probe,
        // setting the initial text. The onChange callback fire for the initial
        // run.
        span.bindText(signal).onChange(contexts::add);
        assertEquals(1, contexts.size(), "onChange should fire once initially");
        BindingContext<String> ctx = contexts.get(0);
        assertTrue(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("initial", ctx.getNewValue());

        // Attach with no signal change: no re-run, no onChange callback
        ui.getElement().appendChild(span);
        assertEquals(1, contexts.size(),
                "onChange should not fire on attach when nothing changed since probe");

        // Trigger an update after attach
        signal.set("updated");

        assertEquals(2, contexts.size());
        ctx = contexts.get(1);
        assertFalse(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("updated", ctx.getNewValue());
    }

    @Test
    void signalBinding_onChange_bindThenChangeAndAttach() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();
        Element span = new Element("span");

        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<BindingContext<String>> contexts = new ArrayList<>();

        span.bindText(signal).onChange(contexts::add);
        assertEquals(1, contexts.size(),
                "onChange should fire once immediately");

        // Trigger an update after attach
        signal.set("updated");

        // Attach with signal change: run onChange callback with
        // isInitialRun=true
        ui.getElement().appendChild(span);

        assertEquals(2, contexts.size(),
                "onChange should fire on attach when changed since probe");
        assertEquals(2, contexts.size());
        BindingContext<String> ctx = contexts.get(1);
        assertTrue(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("updated", ctx.getNewValue());
    }

    @Test
    void signalBinding_onChange_calledImmediatelyInitially() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();
        Element span = new Element("span");
        ui.getElement().appendChild(span);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<BindingContext<String>> contexts = new ArrayList<>();

        // Bind before attaching to UI
        // The onChange callback fire immediately for the initial run
        var signalBinding = span.bindText(signal).onChange(contexts::add);
        assertEquals(1, contexts.size(), "onChange should fire once initially");
        BindingContext<String> ctx = contexts.get(0);
        assertTrue(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("initial", ctx.getNewValue());

        // The second onChange callback fire immediately for the initial run
        signalBinding.onChange(contexts::add);
        assertEquals(2, contexts.size(),
                "another onChange should fire once initially");
        ctx = contexts.get(1);
        assertTrue(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("initial", ctx.getNewValue());

        // Trigger an update
        signal.set("updated");

        // two onChange callbacks should fire for the update
        assertEquals(4, contexts.size());
        ctx = contexts.get(2);
        assertFalse(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("updated", ctx.getNewValue());
        ctx = contexts.get(3);
        assertFalse(ctx.isInitialRun());
        assertEquals("initial", ctx.getOldValue());
        assertEquals("updated", ctx.getNewValue());

        // The new onChange callback doesn't fire immediately for the
        // non-initial run
        signalBinding.onChange(contexts::add);
        assertEquals(4, contexts.size());
    }

    @Test
    void bindingContext_getComponent_returnsNearestComponent() {
        CurrentInstance.clearAll();
        MockUI ui = new MockUI();

        ValueSignal<String> signal = new ValueSignal<>("test");
        AtomicReference<Component> componentRef = new AtomicReference<>();

        // Bind directly on the UI's element so it has a component mapping
        ui.getElement().bindText(signal).onChange(ctx -> {
            componentRef.set(ctx.getComponent());
        });

        signal.set("changed");

        assertNotNull(componentRef.get());
        assertSame(ui, componentRef.get());
    }

    @Test
    void effect_triggeredWithNoUILocked_effectRunAsynchronously() {
        CurrentInstance.clearAll();
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);
        session.unlock();

        UI.setCurrent(null);

        AtomicReference<UI> currentUI = new AtomicReference<>();

        ValueSignal<Void> dependency = new ValueSignal<>(null);
        Signal.effect(ui, () -> {
            dependency.get();
            currentUI.set(UI.getCurrent());
        });

        // Flush executor and UI access tasks to run pending tasks
        // synchronously
        service.flushExecutorAndAccessTasks(session);

        assertSame(ui, currentUI.get(),
                "Effect should run with correct UI context");
    }

    @Test
    void effect_triggeredWithOtherUILocked_effectRunAsynchronously() {
        CurrentInstance.clearAll();
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);
        session.unlock();

        VaadinSession.setCurrent(null);
        UI.setCurrent(null);

        // Create otherUi with the same service to avoid creating a second
        // executor
        var otherSession = new MockVaadinSession(service);
        otherSession.lock();
        MockUI otherUi = new MockUI(otherSession);
        otherSession.unlock();
        UI.setCurrent(otherUi);

        AtomicReference<UI> currentUI = new AtomicReference<>();

        ValueSignal<Void> dependency = new ValueSignal<>(null);
        Signal.effect(ui, () -> {
            dependency.get();
            currentUI.set(UI.getCurrent());
        });

        // Flush executor and UI access tasks to run pending tasks
        // synchronously
        service.flushExecutorAndAccessTasks(session);

        assertSame(ui, currentUI.get(),
                "Effect should run with correct UI context");
    }

    @Test
    void effect_triggeredWithOwnerUICurrentButSessionUnlocked_effectRunWithLock() {
        // The UI stays current after the session lock is released, e.g.
        // when custom code sets the current UI without locking
        CurrentInstance.clearAll();
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();
        VaadinSession.setCurrent(session);
        var ui = new MockUI(session);

        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<Boolean> lockedDuringRun = new ArrayList<>();
        List<Boolean> backgroundChanges = new ArrayList<>();
        Signal.effect(ui, ctx -> {
            signal.get();
            lockedDuringRun.add(session.hasLock());
            backgroundChanges.add(ctx.isBackgroundChange());
        });
        session.unlock();
        assertSame(ui, UI.getCurrent());

        signal.set("changed");
        assertEquals(List.of(true), lockedDuringRun,
                "Effect must not run inline without the session lock");

        service.flushExecutorAndAccessTasks(session);

        assertEquals(List.of(true, true), lockedDuringRun,
                "Effect should run once more with the session lock held");
        assertEquals(List.of(false, true), backgroundChanges,
                "Change made without the session lock is a background change");
    }

    @Test
    void effect_sharedSignalUpdatedOutsideSessionTransaction_reRunsWithFreshValue() {
        // Reproduces issue #24399: while a UIDL request holds the session
        // lock, the session's repeatable-read transaction has cached the
        // current signal value. A concurrent write to that signal — done
        // outside the session transaction, simulating another session or
        // a background message handler — must trigger the effect to
        // re-run with the fresh value, not the stale value cached in the
        // session transaction.
        CurrentInstance.clearAll();
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();
        VaadinSession.setCurrent(session);
        var ui = new MockUI(session);

        SharedValueSignal<String> signal = new SharedValueSignal<>("initial");
        List<String> observed = new ArrayList<>();
        Signal.effect(ui, () -> observed.add(signal.get()));

        // Initial run executes inline (UI.getCurrent() == ui) and reads
        // through the session-scoped write-through transaction, priming
        // its repeatable-read cache with "initial".
        assertEquals(List.of("initial"), observed,
                "Effect should run once initially");

        // Clear UI thread-local so the effect dispatcher takes the
        // async path and routes the re-run through ui.access(), which
        // enqueues a FutureAccess while the session lock is held.
        UI.setCurrent(null);

        // Update the signal outside the session's repeatable-read
        // transaction (runWithoutTransaction routes the write through
        // ROOT). The tree's submitted snapshot becomes "external"
        // while the session transaction still caches "initial".
        Signal.runWithoutTransaction(() -> signal.set("external"));

        // Flush the effect dispatcher (queued in TestService's
        // FlushableExecutor) and then run pending access tasks —
        // simulating session unlock at the end of a UIDL request.
        service.flushExecutorAndAccessTasks(session);

        assertEquals(List.of("initial", "external"), observed,
                "Effect re-run must observe the fresh signal value, not the "
                        + "stale value cached in the session transaction");
    }

    @Test
    void effect_throwExceptionWhenRunningDirectly_delegatedToErrorHandler() {
        CurrentInstance.clearAll();
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);

        var events = new ArrayList<ErrorEvent>();
        session.setErrorHandler(events::add);

        ValueSignal<Void> dependency = new ValueSignal<>(null);
        Signal.effect(ui, () -> {
            dependency.get();
            throw new RuntimeException("Expected exception");
        });

        assertEquals(1, events.size());

        Throwable throwable = events.get(0).getThrowable();
        assertEquals(RuntimeException.class, throwable.getClass());
    }

    @Test
    void effect_throwExceptionWhenRunningAsynchronously_delegatedToErrorHandler() {
        CurrentInstance.clearAll();
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);

        var events = new ArrayList<ErrorEvent>();
        session.setErrorHandler(events::add);

        UI.setCurrent(null);
        session.unlock();

        ValueSignal<Void> dependency = new ValueSignal<>(null);
        Signal.effect(ui, () -> {
            dependency.get();
            throw new RuntimeException("Expected exception");
        });

        // Flush executor and UI access tasks to run pending tasks
        // synchronously
        service.flushExecutorAndAccessTasks(session);

        assertEquals(1, events.size(), "Error handler should have been called");

        Throwable throwable = events.get(0).getThrowable();
        assertEquals(RuntimeException.class, throwable.getClass());
    }

    @Test
    void effect_sneakyThrowCheckedException_delegatedToErrorHandler() {
        CurrentInstance.clearAll();
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);

        var events = new ArrayList<ErrorEvent>();
        session.setErrorHandler(events::add);

        var expected = new Exception("Expected checked exception");

        ValueSignal<Void> dependency = new ValueSignal<>(null);
        Signal.effect(ui, () -> {
            dependency.get();
            throw sneakyThrow(expected);
        });

        assertEquals(1, events.size(), "Error handler should have been called");
        assertSame(expected, events.get(0).getThrowable());
    }

    @Test
    void effect_notAttached_sneakyThrowCheckedException_rethrownUnwrapped() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();

        var expected = new Exception("Expected checked exception");

        // There is no session error handler to use for the probe run that
        // happens while the element is detached, so the exception ends up in
        // the uncaught exception handler of the current thread
        var uncaught = new ArrayList<Throwable>();
        Thread thread = Thread.currentThread();
        Thread.UncaughtExceptionHandler originalHandler = thread
                .getUncaughtExceptionHandler();
        thread.setUncaughtExceptionHandler((t, throwable) -> {
            uncaught.add(throwable);
        });
        try {
            ValueSignal<Void> dependency = new ValueSignal<>(null);
            new ElementEffect(component.getElement(), () -> {
                dependency.get();
                throw sneakyThrow(expected);
            });
        } finally {
            thread.setUncaughtExceptionHandler(originalHandler);
        }

        assertEquals(1, uncaught.size(),
                "Uncaught exception handler should have been called");
        assertSame(expected, uncaught.get(0),
                "The exception should be passed on as-is, without wrapping");
    }

    /**
     * Throws the given exception without declaring it, mimicking what e.g.
     * Kotlin or Lombok's {@code @SneakyThrows} does.
     */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneakyThrow(
            Exception exception) throws T {
        throw (T) exception;
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void effect_notAttached_noSignalRead_reportedOnAttachWithCreationSiteInDevelopmentMode(
            boolean developmentMode) throws Exception {
        CurrentInstance.clearAll();
        withComponentTrackerEnabled(developmentMode, () -> {
            TestComponent component = new TestComponent();
            createEffect(component, () -> {
                // no signal read
            });
            TestComponent sibling = new TestComponent();
            AtomicInteger siblingAttachCount = new AtomicInteger();
            sibling.addAttachListener(
                    event -> siblingAttachCount.incrementAndGet());
            TestComponent parent = new TestComponent();
            parent.getElement().appendChild(component.getElement(),
                    sibling.getElement());

            VaadinService.setCurrent(service);
            var session = new MockVaadinSession(service);
            session.lock();
            var ui = new MockUI(session);
            var events = new ArrayList<ErrorEvent>();
            session.setErrorHandler(events::add);
            ui.add(parent);

            assertEquals(1, siblingAttachCount.get(),
                    "The rest of the tree should still be attached");
            assertEquals(1, events.size(),
                    "Error handler should have been called");
            Throwable exception = events.get(0).getThrowable();
            assertEquals(MissingSignalUsageException.class,
                    exception.getClass());
            if (developmentMode) {
                assertEquals(1, exception.getSuppressed().length);
                assertCreatedInCreateEffect(exception.getSuppressed()[0]);
            } else {
                assertEquals(0, exception.getSuppressed().length);
            }
        });
    }

    @Test
    void effect_notAttached_attachedWithoutCurrentUI_runsDuringAttachAndLaterInUI() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        AtomicReference<UI> currentUI = new AtomicReference<>();
        Signal.effect(component, () -> {
            signal.get();
            count.incrementAndGet();
            currentUI.set(UI.getCurrent());
        });

        VaadinService.setCurrent(service);
        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);
        // Attaching e.g. inside VaadinSession.access(), which doesn't set
        // the current UI
        UI.setCurrent(null);
        ui.add(component);

        assertEquals(1, count.get(),
                "Effect should run while the component is attached");
        assertSame(ui, currentUI.get(),
                "First run should have the UI as the current UI");
        assertNull(UI.getCurrent(),
                "Current UI should be restored after the first run");

        // A later change from outside the UI runs the effect in the UI
        session.unlock();
        signal.set("changed");
        assertEquals(1, count.get(),
                "Effect should not run on the thread that changed the signal");

        service.flushExecutorAndAccessTasks(session);
        assertEquals(2, count.get());
        assertSame(ui, currentUI.get(),
                "Effect should run with correct UI context");
    }

    @Test
    void effect_notAttached_changedFromOtherThreadDuringFirstRun_runsAgainInUI() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<String> values = new ArrayList<>();
        Signal.effect(component, () -> {
            values.add(signal.get());
            if (values.size() == 1) {
                Thread thread = new Thread(() -> signal.set("changed"));
                thread.start();
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                // Dispatch the change while the first run is still going on
                service.executor.flush();
            }
        });

        VaadinService.setCurrent(service);
        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);
        UI.setCurrent(null);
        ui.add(component);
        session.unlock();

        service.flushExecutorAndAccessTasks(session);
        assertEquals(List.of("initial", "changed"), values);

        signal.set("later");
        service.flushExecutorAndAccessTasks(session);
        assertEquals(List.of("initial", "changed", "later"), values,
                "Effect should keep reacting to changes");
    }

    @Test
    void effect_notAttached_throwsOnAttach_creationSiteAddedToReportedError()
            throws Exception {
        CurrentInstance.clearAll();
        withComponentTrackerEnabled(true, () -> {
            TestComponent component = new TestComponent();
            ValueSignal<Void> dependency = new ValueSignal<>(null);
            createEffect(component, () -> {
                dependency.get();
                throw new RuntimeException("Expected exception");
            });

            VaadinService.setCurrent(service);
            var session = new MockVaadinSession(service);
            session.lock();
            var ui = new MockUI(session);
            var events = new ArrayList<ErrorEvent>();
            session.setErrorHandler(events::add);
            ui.add(component);

            assertEquals(1, events.size(),
                    "Error handler should have been called");
            Throwable[] suppressed = events.get(0).getThrowable()
                    .getSuppressed();
            assertEquals(1, suppressed.length);
            assertCreatedInCreateEffect(suppressed[0]);
        });
    }

    private static void withComponentTrackerEnabled(boolean enabled,
            Runnable action) throws Exception {
        Field disabledField = ComponentTracker.class
                .getDeclaredField("disabled");
        disabledField.setAccessible(true);
        Object previousDisabled = disabledField.get(null);
        disabledField.set(null, !enabled);
        try {
            action.run();
        } finally {
            disabledField.set(null, previousDisabled);
        }
    }

    // Creates the effect in its own method, so that the creation site can be
    // told apart from the attach site, which is not inside this method
    private static void createEffect(Component owner, EffectAction action) {
        Signal.effect(owner, action);
    }

    private static void assertCreatedInCreateEffect(Throwable creationSite) {
        assertTrue(
                Arrays.stream(creationSite.getStackTrace())
                        .anyMatch(element -> element.getMethodName()
                                .equals("createEffect")),
                "Creation site should point at the code that created the effect");
    }

    @Test
    void effect_componentAttachedAndDetached_effectEnabledAndDisabled() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        Registration registration = Signal.effect(component, () -> {
            signal.get();
            count.incrementAndGet();
        });

        assertEquals(0, count.get(),
                "Effect should not be run before component is attached");

        signal.set("test");
        assertEquals(0, count.get(),
                "Effect should not be run while detached even after signal value change");

        MockUI ui = new MockUI();
        ui.add(component);

        assertEquals(1, count.get(), "Effect should be run on attach");

        signal.set("test2");
        assertEquals(2, count.get(),
                "Effect should be run when signal value is changed");

        ui.remove(component);

        signal.set("test3");
        assertEquals(2, count.get(), "Effect should not be run after detach");

        ui.add(component);
        assertEquals(3, count.get(),
                "Effect should re-run on reattach because signal changed while detached");

        registration.remove();
        signal.set("test4");
        assertEquals(3, count.get(), "Effect should not be run after remove");
    }

    @Test
    void effect_notAttached_firstRunDetachesOwner_effectDisabled() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        Signal.effect(component, () -> {
            signal.get();
            if (count.incrementAndGet() == 1) {
                component.removeFromParent();
            }
        });

        TestComponent parent = new TestComponent();
        parent.getElement().appendChild(component.getElement());
        MockUI ui = new MockUI();
        ui.add(parent);
        assertEquals(1, count.get(), "Effect should be run on attach");
        assertFalse(component.isAttached());

        signal.set("changed");
        assertEquals(1, count.get(),
                "Effect should not be run while its owner is detached");

        ui.add(component);
        assertEquals(2, count.get(),
                "Effect should re-run on reattach because signal changed while detached");
    }

    @Test
    void effect_notAttached_firstRunReattachesOwner_effectRunsOncePerChange() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        MockUI ui = new MockUI();
        Signal.effect(component, () -> {
            signal.get();
            if (count.incrementAndGet() == 1) {
                ui.remove(component);
                ui.add(component);
            }
        });

        ui.add(component);
        assertEquals(1, count.get(), "Effect should run once on attach");

        signal.set("changed");
        assertEquals(2, count.get(), "Effect should run once per change");

        ui.remove(component);
        signal.set("detached");
        assertEquals(2, count.get(), "Effect should not be run after detach");
    }

    @Test
    void effect_notAttached_firstRunRemovesEffect_attachCompletes() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        Registration[] registration = new Registration[1];
        registration[0] = Signal.effect(component, () -> {
            signal.get();
            count.incrementAndGet();
            registration[0].remove();
        });

        MockUI ui = new MockUI();
        ui.add(component);
        assertEquals(1, count.get(), "Effect should be run on attach");
        assertTrue(component.isAttached());

        signal.set("changed");
        assertEquals(1, count.get(), "Effect should not be run after remove");
    }

    @Test
    void effect_notAttached_noSignalRead_reportedAgainOnReattach() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        Signal.effect(component, () -> {
            // no signal read
        });

        VaadinService.setCurrent(service);
        var session = new MockVaadinSession(service);
        session.lock();
        var ui = new MockUI(session);
        var events = new ArrayList<ErrorEvent>();
        session.setErrorHandler(events::add);
        ui.add(component);
        assertEquals(1, events.size());

        ui.remove(component);
        ui.add(component);

        assertEquals(2, events.size(),
                "First run should be retried on the next attach");
        assertEquals(MissingSignalUsageException.class,
                events.get(1).getThrowable().getClass());
    }

    @Test
    void effect_reattachedViaMoveToNewUI_detachDoesNotThrow() {
        // Reproduces #24973: UIInternals.moveToNewUI (used for
        // @PreserveOnRefresh) re-attaches an element via
        // StateNode.removeFromTree(false) followed by appendChild. This fires
        // the attach listener again without a detach event in between.
        // ElementEffect must not accumulate multiple detach listeners sharing
        // the single detachRegistration field, otherwise the next real detach
        // throws a NullPointerException.
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        Signal.effect(component, () -> {
            signal.get();
            count.incrementAndGet();
        });

        MockUI ui = new MockUI();
        ui.add(component);

        // Simulate UIInternals.moveToNewUI: reset the node without firing
        // detach listeners, then re-attach the element to a new UI.
        MockUI newUi = new MockUI();
        component.getElement().getNode().removeFromTree(false);
        newUi.getElement().appendChild(component.getElement());

        // An ordinary detach must not throw. Before the fix this raised a
        // NullPointerException from a second, stale ElementEffect detach
        // listener dereferencing the already-nulled registration.
        assertDoesNotThrow(() -> component.getElement().removeFromParent());

        // The effect keeps working after the move: it is disabled while
        // detached and re-enabled (and re-run because the signal changed) on a
        // fresh attach.
        signal.set("while detached");
        int countAfterDetach = count.get();
        newUi.getElement().appendChild(component.getElement());
        signal.set("after reattach");
        assertTrue(count.get() > countAfterDetach,
                "Effect should still run after re-attach following a move");
    }

    @Test
    void effect_reattachWithoutChanges_effectNotReRun() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        Signal.effect(component, () -> {
            signal.get();
            count.incrementAndGet();
        });

        MockUI ui = new MockUI();
        ui.add(component);
        assertEquals(1, count.get(), "Effect should be run on attach");

        ui.remove(component);
        ui.add(component);
        assertEquals(1, count.get(),
                "Effect should not re-run on reattach when nothing changed");

        signal.set("changed");
        assertEquals(2, count.get(),
                "Effect should still respond to changes after reattach");
    }

    @Test
    void effect_reattachWithChanges_effectReRunWithInitialRun() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<Boolean> initialRuns = new ArrayList<>();
        Signal.effect(component, ctx -> {
            signal.get();
            initialRuns.add(ctx.isInitialRun());
        });

        MockUI ui = new MockUI();
        ui.add(component);
        assertEquals(List.of(true), initialRuns);

        signal.set("update");
        assertEquals(List.of(true, false), initialRuns);

        ui.remove(component);
        signal.set("changed while detached");
        ui.add(component);
        assertEquals(List.of(true, false, true), initialRuns,
                "Reattach with changes should run with isInitialRun=true");
    }

    @Test
    void effect_reattachWithoutChanges_nextChangeNotInitialRun() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        List<Boolean> initialRuns = new ArrayList<>();
        Signal.effect(component, ctx -> {
            signal.get();
            initialRuns.add(ctx.isInitialRun());
        });

        MockUI ui = new MockUI();
        ui.add(component);
        assertEquals(List.of(true), initialRuns);

        ui.remove(component);
        ui.add(component);
        assertEquals(List.of(true), initialRuns,
                "No re-run on reattach without changes");

        signal.set("changed after reattach");
        assertEquals(List.of(true, false), initialRuns,
                "Normal change after reattach should not be initial run");
    }

    @Test
    void elementEffect_signalValueChanges_componentUpdated() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");

        MockUI ui = new MockUI();
        ui.add(component);

        Registration registration = new ElementEffect(component.getElement(),
                () -> component.setValue(signal.get()))::close;

        assertEquals("initial", component.getValue(),
                "Initial value should be set");

        // Change signal value
        signal.set("new value");

        assertEquals("new value", component.getValue(),
                "Component should be updated with new value");

        // Change signal value again
        signal.set("another value");

        assertEquals("another value", component.getValue(),
                "Component should be updated with another value");

        registration.remove();

        // Change signal value after registration is removed
        signal.set("final value");

        assertEquals("another value", component.getValue(),
                "Component should not be updated after registration is removed");
    }

    @Test
    void bindChildren_nullArguments_throws() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        TestLayout parentComponent = new TestLayout();
        new MockUI();

        assertThrows(NullPointerException.class,
                () -> parentComponent.bindChildren(null, valueSignal -> null));
        assertThrows(NullPointerException.class,
                () -> parentComponent.bindChildren(taskList, null));
    }

    @Test
    void bindChildren_emptySharedListSignal_emptyParent() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);
        parentComponent.bindChildren(taskList,
                valueSignal -> new TestComponent(valueSignal.peek()));
        assertEquals(0, parentComponent.getComponentCount());
    }

    @Test
    void bindChildren_emptySharedListSignalWithNotInitiallyEmptyParent_throw() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        TestLayout parentComponent = new TestLayout();
        var initialComponent = new TestComponent("initial");

        parentComponent.add(initialComponent);

        new MockUI().add(parentComponent);
        assertThrows(IllegalStateException.class, () -> {
            parentComponent.bindChildren(taskList, valueSignal -> {
                fail("Should not call element factory");
                return null;
            });
        });
        assertEquals(1, parentComponent.getComponentCount());
    }

    @Test
    void bindChildren_listSignalWithItem_parentUpdated() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");

        TestLayout parentComponent = new TestLayout();
        var expectedComponent = new TestComponent();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(taskList, valueSignal -> {
            expectedComponent.setValue(valueSignal.peek());
            return expectedComponent;
        });
        assertEquals(1, parentComponent.getComponentCount());
        assertEquals(expectedComponent,
                parentComponent.getChildren().findFirst().orElse(null));
        assertEquals("first", expectedComponent.getValue());

        assertEquals(1, expectedComponent.attachCounter);
        assertEquals(0, expectedComponent.detachCounter);
    }

    @Test
    void bindChildren_addItem_parentUpdated() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(taskList,
                valueSignal -> new TestComponent(valueSignal.peek()));

        assertEquals(1, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("first",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());

        taskList.insertLast("last");

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();

        assertEquals(2, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("last", children.get(1).getValue());

        assertEquals(1, children.get(0).attachCounter);
        assertEquals(0, children.get(0).detachCounter);
        assertEquals(1, children.get(1).attachCounter);
        assertEquals(0, children.get(1).detachCounter);
    }

    @Test
    void bindChildren_removeItem_parentUpdated() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("middle");
        taskList.insertLast("last");
        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(taskList,
                valueSignal -> new TestComponent(valueSignal.peek()));

        assertEquals(3, parentComponent.getComponentCount(),
                "Parent component children count is wrong");

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();

        taskList.remove(taskList.peek().get(0));

        assertEquals(2, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("middle",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());
        assertEquals("last",
                ((TestComponent) parentComponent.getChildren().toList().get(1))
                        .getValue());

        assertEquals(1, children.get(0).attachCounter);
        assertEquals(1, children.get(0).detachCounter);
        assertEquals(1, children.get(1).attachCounter);
        assertEquals(0, children.get(1).detachCounter);
        assertEquals(1, children.get(2).attachCounter);
        assertEquals(0, children.get(2).detachCounter);
    }

    @Test
    void bindChildren_moveItem_parentUpdated() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("middle");
        taskList.insertLast("last");
        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(taskList,
                valueSignal -> new TestComponent(valueSignal.peek()));

        assertEquals(3, parentComponent.getComponentCount(),
                "Parent component children count is wrong");

        // move last to first
        taskList.moveTo(taskList.peek().get(2), 0);

        assertEquals(3, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("last",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());

        // move it back to last
        taskList.moveTo(taskList.peek().get(0), 2);
        assertEquals("last",
                ((TestComponent) parentComponent.getChildren().toList().get(2))
                        .getValue());

        // move last between first and middle
        taskList.moveTo(taskList.peek().get(2), 1);
        assertEquals("last",
                ((TestComponent) parentComponent.getChildren().toList().get(1))
                        .getValue());
    }

    @Test
    void bindChildren_moveLastToFirst_verifyElementAttachDetachCount() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("middle");
        taskList.insertLast("last");

        TestLayout parentComponent = prepareTestLayout(taskList);

        // move last to first
        taskList.moveTo(taskList.peek().get(2), 0);

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();

        assertEquals(1, children.get(0).attachCounter);
        assertEquals(1, children.get(0).detachCounter);
        assertEquals(0, children.get(1).attachCounter);
        assertEquals(0, children.get(1).detachCounter);
        assertEquals(0, children.get(2).attachCounter);
        assertEquals(0, children.get(2).detachCounter);
    }

    @Test
    void bindChildren_moveFirstToLast_verifyElementAttachDetachCount() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("middle");
        taskList.insertLast("last");

        TestLayout parentComponent = prepareTestLayout(taskList);

        // move first to last
        taskList.moveTo(taskList.peek().get(0), 2);

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();

        assertEquals(0, children.get(0).attachCounter);
        assertEquals(0, children.get(0).detachCounter);
        assertEquals(0, children.get(1).attachCounter);
        assertEquals(0, children.get(1).detachCounter);
        assertEquals(1, children.get(2).attachCounter);
        assertEquals(1, children.get(2).detachCounter);
    }

    @Test
    void bindChildren_moveLastBetweenFirstAndSecond_verifyElementAttachDetachCount() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("middle");
        taskList.insertLast("last");

        TestLayout parentComponent = prepareTestLayout(taskList);

        // move last between first and middle
        taskList.moveTo(taskList.peek().get(2), 1);

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();

        assertEquals(0, children.get(0).attachCounter);
        assertEquals(0, children.get(0).detachCounter);
        assertEquals(0, children.get(1).attachCounter);
        assertEquals(0, children.get(1).detachCounter);
        assertEquals(1, children.get(2).attachCounter);
        assertEquals(1, children.get(2).detachCounter);
    }

    @Test
    void bindChildren_addToParentComponentAndAddItem_throw() {
        // When adding children directly to parent, exception will be thrown
        // from the effect on next related Signal change.
        CurrentInstance.clearAll();
        LinkedList<ErrorEvent> events = mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        TestLayout parentComponent = new TestLayout();

        ui.add(parentComponent);

        ElementEffect.bindChildren(parentComponent.getElement(), taskList,
                valueSignal -> new TestComponent(valueSignal.peek())
                        .getElement());

        var expectedComponent = new TestComponent("added directly");
        // doing wrong
        parentComponent.add(expectedComponent);

        // causes the effect to run and exception being thrown
        taskList.insertLast("last");

        ErrorEvent event = events.pollFirst();

        assertNotNull(event);
        assertEquals(IllegalStateException.class,
                event.getThrowable().getClass());
        // no changes in the element
        assertEquals(2, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("first",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());
        assertEquals("added directly",
                ((TestComponent) parentComponent.getChildren().toList().get(1))
                        .getValue());
    }

    @Test
    void bindChildren_directParentComponentChanges_sameChildrenSizeBeforeAfter_throw() {
        // When adding children directly to parent, exception will be thrown
        // from the effect on next related Signal change.
        CurrentInstance.clearAll();
        LinkedList<ErrorEvent> events = mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertLast("first");
        taskList.insertLast("middle");
        TestLayout parentComponent = new TestLayout();

        ui.add(parentComponent);

        ElementEffect.bindChildren(parentComponent.getElement(), taskList,
                valueSignal -> new TestComponent(valueSignal.peek())
                        .getElement());

        var directlyAddedComponent1 = new TestComponent("added directly 1");
        var directlyAddedComponent2 = new TestComponent("added directly 2");

        // doing wrong
        parentComponent.removeAll();
        parentComponent.add(directlyAddedComponent1);
        parentComponent.add(directlyAddedComponent2);
        // notice that size is still same as original

        // causes the effect to run and exception being thrown
        taskList.insertLast("last");

        ErrorEvent event = events.pollFirst();

        assertNotNull(event);
        assertEquals(IllegalStateException.class,
                event.getThrowable().getClass());

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();
        // Changes are still applied as exception is thrown in the end of
        // the effect. Algorithm moves wrongly added elements after signal
        // list.
        assertEquals(5, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("first", children.get(0).getValue());
        assertEquals("middle", children.get(1).getValue());
        assertEquals("last", children.get(2).getValue());
        assertEquals("added directly 1", children.get(3).getValue());
        assertEquals("added directly 2", children.get(4).getValue());
    }

    @Test
    void bindChildren_directParentComponentChangeByFactory_throw() {
        // When adding children directly to parent, exception will be thrown
        // from the effect on next related Signal change.
        CurrentInstance.clearAll();
        LinkedList<ErrorEvent> events = mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertLast("first");
        taskList.insertLast("middle");
        TestLayout parentComponent = new TestLayout();

        ui.add(parentComponent);

        parentComponent.bindChildren(taskList, valueSignal -> {
            String value = valueSignal.peek();
            var component = new TestComponent(value);
            if ("middle".equals(value)) {
                // doing wrong
                parentComponent.add(new TestComponent("added directly"));
            }
            return component;
        });

        // causes the effect to run and exception being thrown
        taskList.insertLast("last");

        ErrorEvent event = events.pollFirst();

        assertNotNull(event);
        assertEquals(IllegalStateException.class,
                event.getThrowable().getClass());
        assertEquals(
                "Parent element must have children matching the list signal. Unexpected child at index 2: <div></div>, expected: none",
                event.getThrowable().getMessage());

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();
        // Exception is thrown only in final validation in the end
        assertEquals(3, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("first", children.get(0).getValue());
        assertEquals("middle", children.get(1).getValue());
        assertEquals("added directly", children.get(2).getValue());
    }

    @Test
    void bindChildren_directParentComponentChangeByCustomAttach_throw() {
        // When adding children directly to parent, exception will be thrown
        // from the effect on next related Signal change.
        CurrentInstance.clearAll();
        LinkedList<ErrorEvent> events = mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertLast("first");
        taskList.insertLast("middle");
        TestLayout parentComponent = new TestLayout();

        ui.add(parentComponent);

        parentComponent.bindChildren(taskList, valueSignal -> {
            String value = valueSignal.peek();
            var component = new TestComponent(value);
            if ("middle".equals(value)) {
                component.addAttachListener(event -> {
                    // doing wrong
                    parentComponent.add(new TestComponent("added directly"));
                    event.unregisterListener();
                });
            }
            return component;
        });

        ErrorEvent event = events.pollFirst();

        assertNotNull(event);
        assertEquals(IllegalStateException.class,
                event.getThrowable().getClass());
        assertEquals(
                "Parent element must have children matching the list signal. Unexpected child at index 2: <div></div>, expected: none",
                event.getThrowable().getMessage());

        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();
        // Exception is thrown only in final validation in the end
        assertEquals(3, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("first", children.get(0).getValue());
        assertEquals("middle", children.get(1).getValue());
        assertEquals("added directly", children.get(2).getValue());
    }

    @Test
    void bindChildren_directParentComponentChildOrderChanges_throw() {
        // When adding children directly to parent, exception will be thrown
        // from the effect on next related Signal change.
        // Exception is thrown only in final validation in the end when change
        // can't be detected by just checking size.
        CurrentInstance.clearAll();
        LinkedList<ErrorEvent> events = mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertLast("first");
        taskList.insertLast("middle");
        taskList.insertLast("last");
        TestLayout parentComponent = new TestLayout();

        ui.add(parentComponent);

        parentComponent.bindChildren(taskList, valueSignal -> {
            String value = valueSignal.peek();
            var component = new TestComponent(value);
            component.getElement().setText(value);
            if ("last".equals(value)) {
                // doing wrong, change order of first two children
                parentComponent.getElement().insertChild(0,
                        parentComponent.getElement().getChild(1));
            }
            return component;
        });

        ErrorEvent event = events.pollFirst();

        assertNotNull(event);
        assertEquals(IllegalStateException.class,
                event.getThrowable().getClass());
        List<TestComponent> children = parentComponent.getChildren()
                .map(TestComponent.class::cast).toList();

        assertEquals(
                "Parent element must have children matching the list signal. Unexpected child at index 0: <div>middle</div>, expected: <div>first</div>",
                event.getThrowable().getMessage());
        assertEquals(3, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("middle", children.get(0).getValue());
        assertEquals("first", children.get(1).getValue());
        assertEquals("last", children.get(2).getValue());
    }

    @Test
    void bindChildren_runInTransaction_effectRunOnce() {
        CurrentInstance.clearAll();
        var expectedMockedElements = new ArrayList<Element>();

        SharedListSignal<String> taskList = new SharedListSignal<>(
                String.class);
        TestLayout parentComponent = new TestLayout(expectedMockedElements);
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(taskList, valueSignal -> {
            var component = new TestComponent(valueSignal.peek(),
                    parentComponent.getElement(), null);
            expectedMockedElements.add(component.getElement());
            return component;
        });

        clearInvocations(expectedMockedElements.toArray());
        clearInvocations(parentComponent.getElement());
        var op = Signal.runInTransaction(() -> {
            taskList.insertFirst("first");
            taskList.insertLast("last");

            taskList.insertLast("middle");
            taskList.moveTo(taskList.get().get(2), SharedListSignal.ListPosition
                    .between(taskList.get().get(0), taskList.get().get(1)));

            taskList.remove(taskList.get().get(0));
        });

        // Wait for async confirmation to complete
        try {
            op.result().get(5, TimeUnit.SECONDS);
        } catch (InterruptedException | ExecutionException
                | TimeoutException e) {
            // Ignore - we only need to wait for the confirmation
        }

        // getChildren() should be called twice per bindChildren effect call
        verify(parentComponent.getElement(), times(2)).getChildren();

        assertEquals(2, parentComponent.getComponentCount(),
                "Parent component children count is wrong");
        assertEquals("middle",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());
        assertEquals("last",
                ((TestComponent) parentComponent.getChildren().toList().get(1))
                        .getValue());
    }

    @Test
    void bindChildren_withNullFromChildFactory_throws() {
        CurrentInstance.clearAll();
        LinkedList<ErrorEvent> events = mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        TestLayout parentComponent = new TestLayout();

        ui.add(parentComponent);

        parentComponent.bindChildren(taskList, valueSignal -> null);

        ErrorEvent event = events.pollFirst();

        assertNotNull(event);
        assertEquals(IllegalStateException.class,
                event.getThrowable().getClass());
        assertEquals(
                "HasComponentsOfType.bindChildren childFactory must not return null",
                event.getThrowable().getMessage());
    }

    @Test
    void bindChildren_signalGetInsideCallback_throws() {
        CurrentInstance.clearAll();
        mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        TestLayout parentComponent = new TestLayout();
        ui.add(parentComponent);

        DeniedSignalUsageException ex = assertThrows(
                DeniedSignalUsageException.class,
                () -> parentComponent.bindChildren(taskList,
                        valueSignal -> new TestComponent(valueSignal.get())));
        assertTrue(ex.getMessage().contains("bindChildren"));
    }

    @Test
    void bindChildren_registrationRemove_effectRemoved() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("second");

        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        Registration registration = ElementEffect.bindChildren(
                parentComponent.getElement(), taskList,
                valueSignal -> new TestComponent(valueSignal.peek())
                        .getElement());

        assertEquals(2, parentComponent.getComponentCount(),
                "Parent should have initial children");
        assertEquals("first",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());
        assertEquals("second",
                ((TestComponent) parentComponent.getChildren().toList().get(1))
                        .getValue());

        // Remove the registration
        registration.remove();

        // Modify the list signal after removing registration
        taskList.insertLast("third");

        // Parent should not be updated after registration is removed
        assertEquals(2, parentComponent.getComponentCount(),
                "Parent should still have only 2 children");
        assertEquals("first",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());
        assertEquals("second",
                ((TestComponent) parentComponent.getChildren().toList().get(1))
                        .getValue());
    }

    @Test
    void bindChildren_withLocalValueSignalList_parentUpdated() {
        CurrentInstance.clearAll();
        ValueSignal<String> first = new ValueSignal<>("first");
        ValueSignal<String> second = new ValueSignal<>("second");

        ValueSignal<List<ValueSignal<String>>> listSignal = new ValueSignal<>(
                new ArrayList<>(List.of(first)));

        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(listSignal,
                valueSignal -> new TestComponent(valueSignal.peek()));

        assertEquals(1, parentComponent.getComponentCount());
        assertEquals("first",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());

        // Add second item
        listSignal.set(new ArrayList<>(List.of(first, second)));

        assertEquals(2, parentComponent.getComponentCount());
        assertEquals("first",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());
        assertEquals("second",
                ((TestComponent) parentComponent.getChildren().toList().get(1))
                        .getValue());

        // Remove first item
        listSignal.set(new ArrayList<>(List.of(second)));

        assertEquals(1, parentComponent.getComponentCount());
        assertEquals("second",
                ((TestComponent) parentComponent.getChildren().toList().get(0))
                        .getValue());

        // Clear list
        listSignal.set(new ArrayList<>());

        assertEquals(0, parentComponent.getComponentCount());
    }

    @Test
    void bindChildren_parentWithSlottedChild_succeeds() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        // Add a slotted child before binding
        Element slotted = new Element("span");
        slotted.setAttribute("slot", "title");
        parentComponent.getElement().appendChild(slotted);

        // Should not throw
        parentComponent.bindChildren(taskList,
                valueSignal -> new TestComponent(valueSignal.peek()));
        assertEquals(0, parentComponent.getComponentCount());
    }

    @Test
    void bindChildren_parentWithDefaultSlotChild_throws() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        TestLayout parentComponent = new TestLayout();
        parentComponent.add(new TestComponent("default"));
        new MockUI().add(parentComponent);

        assertThrows(IllegalStateException.class, () -> {
            parentComponent.bindChildren(taskList, valueSignal -> {
                fail("Should not call element factory");
                return null;
            });
        });
    }

    @Test
    void bindChildren_addSlottedChildAfterBinding_signalUpdatePreservesIt() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        ElementEffect.bindChildren(parentComponent.getElement(), taskList,
                valueSignal -> new TestComponent(valueSignal.peek())
                        .getElement());

        assertEquals(1, parentComponent.getComponentCount());

        // Add a slotted child via Element API
        Element slotted = new Element("span");
        slotted.setAttribute("slot", "title");
        parentComponent.getElement().appendChild(slotted);

        // Total children includes slotted
        assertEquals(2, parentComponent.getElement().getChildCount());

        // Add another signal item - slotted child should be preserved
        taskList.insertLast("second");

        // signal children + slotted child
        Element parent = parentComponent.getElement();
        assertEquals(3, parent.getChildCount());
        // Verify DOM indices: "first" at 0, "second" at 1, slotted at 2
        assertEquals("first", parent.getChild(0).getComponent()
                .map(c -> ((TestComponent) c).getValue()).orElse(null));
        assertEquals("second", parent.getChild(1).getComponent()
                .map(c -> ((TestComponent) c).getValue()).orElse(null));
        assertEquals("title", parent.getChild(2).getAttribute("slot"));
    }

    @Test
    void bindChildren_factoryReturnsSlottedElement_throws() {
        CurrentInstance.clearAll();
        LinkedList<ErrorEvent> events = mockLockedSessionWithErrorHandler();
        UI ui = UI.getCurrent();

        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        TestLayout parentComponent = new TestLayout();
        ui.add(parentComponent);

        ElementEffect.bindChildren(parentComponent.getElement(), taskList,
                valueSignal -> {
                    Element el = new Element("div");
                    el.setAttribute("slot", "title");
                    return el;
                });

        ErrorEvent event = events.pollFirst();
        assertNotNull(event);
        assertEquals(IllegalStateException.class,
                event.getThrowable().getClass());
        assertEquals(
                "Children created by the bindChildren factory must not have a slot attribute set",
                event.getThrowable().getMessage());
    }

    @Test
    void bindChildren_moveItemsWithSlottedChildPresent_correctOrder() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("middle");
        taskList.insertLast("last");

        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(taskList,
                valueSignal -> new TestComponent(valueSignal.peek()));

        // Add a slotted child via Element API
        Element slotted = new Element("span");
        slotted.setAttribute("slot", "header");
        parentComponent.getElement().appendChild(slotted);

        // Move last to first
        taskList.moveTo(taskList.peek().get(2), 0);

        // Verify DOM indices: "last" at 0, "first" at 1, "middle" at 2,
        // slotted at 3
        Element parent = parentComponent.getElement();
        assertEquals(4, parent.getChildCount());
        assertEquals("last", parent.getChild(0).getComponent()
                .map(c -> ((TestComponent) c).getValue()).orElse(null));
        assertEquals("first", parent.getChild(1).getComponent()
                .map(c -> ((TestComponent) c).getValue()).orElse(null));
        assertEquals("middle", parent.getChild(2).getComponent()
                .map(c -> ((TestComponent) c).getValue()).orElse(null));
        assertEquals("header", parent.getChild(3).getAttribute("slot"));
    }

    @Test
    void bindChildren_removeItemsWithSlottedChildPresent_slottedUnaffected() {
        CurrentInstance.clearAll();
        ListSignal<String> taskList = new ListSignal<>();
        taskList.insertFirst("first");
        taskList.insertLast("second");

        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(taskList,
                valueSignal -> new TestComponent(valueSignal.peek()));

        // Add a slotted child
        Element slotted = new Element("span");
        slotted.setAttribute("slot", "footer");
        parentComponent.getElement().appendChild(slotted);

        assertEquals(3, parentComponent.getElement().getChildCount());

        // Remove an item from the signal list
        taskList.remove(taskList.peek().get(0));

        // Verify DOM indices: "second" at 0, slotted at 1
        Element parent = parentComponent.getElement();
        assertEquals(2, parent.getChildCount());
        assertEquals("second", parent.getChild(0).getComponent()
                .map(c -> ((TestComponent) c).getValue()).orElse(null));
        assertEquals("footer", parent.getChild(1).getAttribute("slot"));
    }

    @Test
    void effect_reattachWithoutChanges_readSameSignalMultipleTimes_effectRunOnlyOnce() {
        CurrentInstance.clearAll();
        TestComponent component = new TestComponent();
        ValueSignal<String> signal = new ValueSignal<>("initial");
        AtomicInteger count = new AtomicInteger();
        ArrayList<String> invocations = new ArrayList<>();
        Signal.effect(component, () -> {
            count.incrementAndGet();
            invocations.add(signal.get());
            signal.get();
            signal.get();
        });

        MockUI ui = new MockUI();
        ui.add(component);
        assertEquals(1, count.get());
        assertEquals(List.of("initial"), invocations);

        // Detach and reattach without changes (passivate/activate path)
        ui.remove(component);
        ui.add(component);
        assertEquals(1, count.get(), "No re-run on reattach without changes");

        // Change signal - should trigger the effect exactly once,
        // even though the effect reads the same signal three times
        signal.set("update");
        assertEquals(2, count.get(),
                "Effect should run exactly once after reattach despite multiple reads of the same signal");
        assertEquals(List.of("initial", "update"), invocations);

        signal.set("again");
        assertEquals(3, count.get(),
                "Effect should run exactly once on subsequent change");
        assertEquals(List.of("initial", "update", "again"), invocations);
    }

    private TestLayout prepareTestLayout(ListSignal<String> listSignal) {
        TestLayout parentComponent = new TestLayout();
        new MockUI().add(parentComponent);

        parentComponent.bindChildren(listSignal,
                valueSignal -> new TestComponent(valueSignal.peek()));

        parentComponent.getChildren().map(TestComponent.class::cast)
                .forEach(TestComponent::resetCounters);

        return parentComponent;
    }

    private LinkedList<ErrorEvent> mockLockedSessionWithErrorHandler() {
        VaadinService.setCurrent(service);

        var session = new MockVaadinSession(service);
        session.lock();

        var ui = new MockUI(session);
        var events = new LinkedList<ErrorEvent>();
        session.setErrorHandler(events::add);

        return events;
    }

    @Tag("div")
    private static class TestComponent extends Component {
        String value;
        int attachCounter;
        int detachCounter;

        /**
         * Constructor of TestComponent without any mock elements.
         */
        public TestComponent() {
            super(new Element("div"));
            getElement().addAttachListener(event -> attachCounter++);
            getElement().addDetachListener(event -> detachCounter++);
        }

        /**
         * Constructor of TestComponent with mocked element and optional parent
         * element mock and children. Works together with Mockito.spy().
         *
         * @param expectedParentElementMock
         *            Mocked parent element for return value of getParentNode()
         *            when parent is set. <code>null</code> fall back to default
         *            behaviour.
         * @param expectedMockedChildren
         *            List of expected mocked children that replaces elements
         *            created internally by Element API getChild(int).
         *            <code>null</code> fall back to default behaviour.
         */
        public TestComponent(Element expectedParentElementMock,
                List<Element> expectedMockedChildren) {
            super(spy(new Element("div") {
                @Override
                public Node getParentNode() {
                    Node actualParent = super.getParentNode();
                    if (actualParent != null
                            && expectedParentElementMock != null) {
                        return expectedParentElementMock;
                    }
                    return super.getParentNode();
                }

                @Override
                public Element getChild(int index) {
                    if (expectedMockedChildren != null) {
                        return expectedMockedChildren.get(index);
                    }
                    return super.getChild(index);
                }

            }));
        }

        /**
         * Constructor of TestComponent without any mock elements.
         *
         * @param initialValue
         *            initial value
         */
        public TestComponent(String initialValue) {
            this();
            setValue(initialValue);
        }

        /**
         * Constructor of TestComponent with mocked element and optional parent
         * element mock and children. Works together with Mockito.spy().
         *
         * @param initialValue
         *            initial value
         * @param expectedParentElementMock
         *            Mocked parent element for return value of getParentNode()
         *            when parent is set. <code>null</code> fall back to default
         *            behaviour.
         * @param expectedMockedChildren
         *            List of expected mocked children that replaces elements
         *            created internally by Element API getChild(int).
         *            <code>null</code> fall back to default behaviour.
         */
        public TestComponent(String initialValue,
                Element expectedParentElementMock,
                List<Element> expectedMockedChildren) {
            this(expectedParentElementMock, expectedMockedChildren);
            setValue(initialValue);
        }

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }

        void resetCounters() {
            attachCounter = 0;
            detachCounter = 0;
        }
    }

    /**
     * Test layout component with optional support for Mockito.spy(element).
     */
    @Tag("div")
    private static class TestLayout extends TestComponent
            implements HasComponents {

        /**
         * Construct test layout component without any mocked elements.
         */
        public TestLayout() {
            super();
        }

        /**
         * Construct test layout component with mocked element with
         * Mockito.spy().
         *
         * @param expectedMockedChildren
         *            List of expected mocked children that replaces elements
         *            created internally by Element API. <code>null</code> fall
         *            back to default behaviour.
         */
        public TestLayout(List<Element> expectedMockedChildren) {
            super(null, expectedMockedChildren);
        }
    }
}
