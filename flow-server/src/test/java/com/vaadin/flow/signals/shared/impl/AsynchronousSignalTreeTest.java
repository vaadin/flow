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
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.StringNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.SignalsUnitTest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.TestUtil;
import com.vaadin.flow.signals.function.CommandValidator;
import com.vaadin.flow.signals.shared.SharedNumberSignal;
import com.vaadin.flow.signals.shared.impl.CommandResult.Accept;
import com.vaadin.flow.signals.shared.impl.CommandResult.Reject;
import com.vaadin.flow.signals.shared.impl.SignalTree.Type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class AsynchronousSignalTreeTest extends SignalsUnitTest {

    public static class AsyncTestTree extends AsynchronousSignalTree {
        public List<List<SignalCommand>> submitted = new ArrayList<>();

        public @Nullable Throwable nextSubmitFailure;

        @Override
        protected void submit(List<SignalCommand> commands) {
            Throwable failure = nextSubmitFailure;
            if (failure != null) {
                nextSubmitFailure = null;
                sneakyThrow(failure);
            }
            submitted.add(commands);
        }

        public void confirmSubmitted() {
            var oldSubmitted = submitted;
            submitted = new ArrayList<>();

            oldSubmitted.forEach(this::confirm);
        }
    }

    /*
     * Application code can throw a checked exception that it doesn't declare,
     * e.g. through Lombok's @SneakyThrows or from Kotlin
     */
    static Stream<Throwable> applicationFailures() {
        return Stream.of(new IllegalStateException(),
                new Exception("Undeclared checked exception"),
                new AssertionError());
    }

    @SuppressWarnings("unchecked")
    static <E extends Throwable> void sneakyThrow(Throwable throwable)
            throws E {
        throw (E) throwable;
    }

    static class TestSharedNumberSignal extends SharedNumberSignal {
        TestSharedNumberSignal(SignalTree tree, Id id,
                CommandValidator validator) {
            super(tree, id, validator);
        }
    }

    @Test
    void newInstance_type_asynchronous() {
        AsyncTestTree tree = new AsyncTestTree();

        assertEquals(Type.ASYNCHRONOUS, tree.type());
    }

    @Test
    void applyChange_happyPath_submittedThenConfirmed() {
        AsyncTestTree tree = new AsyncTestTree();

        AtomicReference<CommandResult> result = new AtomicReference<>();

        SignalCommand command = TestUtil.writeRootValueCommand();
        tree.commitSingleCommand(command, result::set);

        assertNull(result.get());
        assertNull(TestUtil.readConfirmedRootValue(tree));
        assertNotNull(TestUtil.readSubmittedRootValue(tree));
        assertEquals(List.of(List.of(command)), tree.submitted);

        tree.confirmSubmitted();

        assertInstanceOf(Accept.class, result.get());
        assertNotNull(TestUtil.readConfirmedRootValue(tree));
        assertNotNull(TestUtil.readSubmittedRootValue(tree));
    }

    @Test
    void applyChange_invalidCommand_submittedThenConfirmed() {
        AsyncTestTree tree = new AsyncTestTree();

        AtomicReference<CommandResult> result = new AtomicReference<>();

        SignalCommand command = TestUtil.failingCommand();
        tree.commitSingleCommand(command, result::set);

        /*
         * It might seem weird that an obviously invalid command wouldn't be
         * rejected right away but there is a theoretical possibility that a
         * concurrent command changes the circumstances so that the command
         * would be accepted.
         */
        assertNull(result.get());
        assertEquals(List.of(List.of(command)), tree.submitted);

        tree.confirmSubmitted();

        assertInstanceOf(Reject.class, result.get());
    }

    @Test
    void confirm_externalCommand_applied() {
        AsyncTestTree tree = new AsyncTestTree();

        tree.confirm(List.of(TestUtil.writeRootValueCommand()));

        assertNotNull(TestUtil.readConfirmedRootValue(tree));
        assertNotNull(TestUtil.readSubmittedRootValue(tree));
    }

    @Test
    void confirm_overwritingSubmitted_submittedWins() {
        AsyncTestTree tree = new AsyncTestTree();

        tree.commitSingleCommand(TestUtil.writeRootValueCommand("Submitted"));

        tree.confirm(List.of(TestUtil.writeRootValueCommand("Confirmed")));

        assertEquals(new StringNode("Submitted"),
                TestUtil.readSubmittedRootValue(tree));
        assertEquals(new StringNode("Confirmed"),
                TestUtil.readConfirmedRootValue(tree));

        tree.confirmSubmitted();

        assertEquals(new StringNode("Submitted"),
                TestUtil.readSubmittedRootValue(tree));
        assertEquals(new StringNode("Submitted"),
                TestUtil.readConfirmedRootValue(tree));
    }

    @Test
    void applyChange_whileWaitingForConfirmation_submittedAsNextBatch() {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand first = TestUtil.writeRootValueCommand("first");
        SignalCommand second = TestUtil.writeRootValueCommand("second");
        SignalCommand third = TestUtil.writeRootValueCommand("third");

        tree.commitSingleCommand(first);
        tree.commitSingleCommand(second);
        tree.commitSingleCommand(third);

        assertEquals(List.of(List.of(first)), tree.submitted);

        tree.confirmSubmitted();

        assertEquals(List.of(List.of(second, third)), tree.submitted);
        assertEquals(new StringNode("first"),
                TestUtil.readConfirmedRootValue(tree));

        tree.confirmSubmitted();

        assertEquals(List.of(), tree.submitted);
        assertEquals(new StringNode("third"),
                TestUtil.readConfirmedRootValue(tree));
    }

    @Test
    void confirm_batchConfirmedInParts_nextBatchWaitsForLastPart() {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand second = TestUtil.writeRootValueCommand("second");
        SignalCommand third = TestUtil.writeRootValueCommand("third");
        SignalCommand fourth = TestUtil.writeRootValueCommand("fourth");

        tree.commitSingleCommand(TestUtil.writeRootValueCommand("first"));
        tree.commitSingleCommand(second);
        tree.commitSingleCommand(third);
        tree.confirmSubmitted();
        assertEquals(List.of(List.of(second, third)), tree.submitted);
        tree.submitted.clear();

        tree.commitSingleCommand(fourth);
        tree.confirm(List.of(second));

        assertEquals(List.of(), tree.submitted);
        assertEquals(new StringNode("second"),
                TestUtil.readConfirmedRootValue(tree));

        tree.confirm(List.of(third));

        assertEquals(List.of(List.of(fourth)), tree.submitted);
        assertEquals(new StringNode("third"),
                TestUtil.readConfirmedRootValue(tree));
    }

    @ParameterizedTest
    @MethodSource("applicationFailures")
    void confirm_resultHandlerThrows_nextBatchSubmitted(Throwable failure) {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand second = TestUtil.writeRootValueCommand("second");
        SignalCommand third = TestUtil.writeRootValueCommand("third");
        Exception submitFailure = new IllegalStateException("submit");

        tree.commitSingleCommand(TestUtil.writeRootValueCommand("first"),
                result -> sneakyThrow(failure));
        tree.commitSingleCommand(second, result -> sneakyThrow(failure));

        assertSame(failure,
                assertThrows(Throwable.class, tree::confirmSubmitted));
        assertEquals(List.of(List.of(second)), tree.submitted);

        // Submitting the next batch fails as well
        tree.commitSingleCommand(third);
        tree.nextSubmitFailure = submitFailure;

        Throwable thrown = assertThrows(Throwable.class,
                tree::confirmSubmitted);
        assertSame(failure, thrown);
        assertEquals(List.of(submitFailure), List.of(thrown.getSuppressed()));

        // Retried on the next confirmation, even of an external change
        tree.confirm(List.of(TestUtil.writeRootValueCommand("external")));

        assertEquals(List.of(List.of(third)), tree.submitted);
    }

    @Test
    void confirm_resultHandlerCommits_onlyOneBatchSubmitted() {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand second = TestUtil.writeRootValueCommand("second");
        SignalCommand third = TestUtil.writeRootValueCommand("third");

        tree.commitSingleCommand(TestUtil.writeRootValueCommand("first"),
                result -> {
                    tree.commitSingleCommand(second);
                    tree.commitSingleCommand(third);
                });
        tree.confirmSubmitted();

        assertEquals(List.of(List.of(second)), tree.submitted);

        tree.confirmSubmitted();

        assertEquals(List.of(List.of(third)), tree.submitted);
    }

    @Test
    void applyChange_observerCommits_submittedInApplyOrder() {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand first = TestUtil.writeRootValueCommand("first");
        SignalCommand second = TestUtil.writeRootValueCommand("second");

        tree.observeNextChange(Id.ZERO, immediate -> {
            tree.commitSingleCommand(second);
            return false;
        });
        tree.commitSingleCommand(first);

        /*
         * Observers run only after the tree lock is released, so the change
         * from the observer is applied after the first batch was submitted
         */
        assertEquals(List.of(List.of(first)), tree.submitted);

        tree.confirmSubmitted();

        assertEquals(List.of(List.of(second)), tree.submitted);

        tree.confirmSubmitted();

        assertEquals(new StringNode("second"),
                TestUtil.readConfirmedRootValue(tree));
    }

    @ParameterizedTest
    @MethodSource("applicationFailures")
    void submit_throws_batchSubmittedWithNextChange(Throwable failure) {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand first = TestUtil.writeRootValueCommand("first");
        SignalCommand second = TestUtil.writeRootValueCommand("second");
        SignalCommand third = TestUtil.writeRootValueCommand("third");
        SignalCommand fourth = TestUtil.writeRootValueCommand("fourth");

        // Submitted when applying a change
        tree.nextSubmitFailure = failure;
        assertSame(failure, assertThrows(Throwable.class,
                () -> tree.commitSingleCommand(first)));
        tree.commitSingleCommand(second);

        assertEquals(List.of(List.of(first, second)), tree.submitted);

        // Submitted when the previous batch is confirmed
        tree.commitSingleCommand(third);
        tree.nextSubmitFailure = failure;
        assertSame(failure,
                assertThrows(Throwable.class, tree::confirmSubmitted));
        tree.commitSingleCommand(fourth);

        assertEquals(List.of(List.of(third, fourth)), tree.submitted);
    }

    @ParameterizedTest
    @MethodSource("applicationFailures")
    void applyChange_observerThrows_changeSubmitted(Throwable failure) {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand first = TestUtil.writeRootValueCommand("first");

        tree.observeNextChange(Id.ZERO, immediate -> {
            sneakyThrow(failure);
            return false;
        });

        assertSame(failure, assertThrows(Throwable.class,
                () -> tree.commitSingleCommand(first)));
        assertEquals(List.of(List.of(first)), tree.submitted);
    }

    @Test
    void submit_confirmsThenThrows_batchNotSubmittedAgain() {
        List<List<SignalCommand>> submitted = new ArrayList<>();
        AsynchronousSignalTree tree = new AsynchronousSignalTree() {
            @Override
            protected void submit(List<SignalCommand> commands) {
                submitted.add(commands);
                if (submitted.size() == 1) {
                    confirm(commands);
                    throw new IllegalStateException();
                }
            }
        };
        SignalCommand first = TestUtil.writeRootValueCommand("first");
        SignalCommand second = TestUtil.writeRootValueCommand("second");

        assertThrows(IllegalStateException.class,
                () -> tree.commitSingleCommand(first));
        assertEquals(new StringNode("first"),
                TestUtil.readConfirmedRootValue(tree));

        tree.commitSingleCommand(second);

        assertEquals(List.of(List.of(first), List.of(second)), submitted);
    }

    @Test
    void confirm_externalCommandWhileWaiting_queuedCommandsNotSubmitted() {
        AsyncTestTree tree = new AsyncTestTree();
        SignalCommand first = TestUtil.writeRootValueCommand("first");
        SignalCommand second = TestUtil.writeRootValueCommand("second");

        tree.commitSingleCommand(first);
        tree.commitSingleCommand(second);
        tree.confirm(List.of(TestUtil.writeRootValueCommand("external")));

        assertEquals(List.of(List.of(first)), tree.submitted);

        tree.confirmSubmitted();

        assertEquals(List.of(List.of(second)), tree.submitted);
    }

    @Test
    void subscribeToProcessed_noChanges_doesNotReceive() {
        AsyncTestTree tree = new AsyncTestTree();
        AtomicReference<Map.Entry<SignalCommand, CommandResult>> resultContainer = new AtomicReference<>();

        tree.subscribeToProcessed((event, result) -> resultContainer
                .set(Map.entry(event, result)));

        assertNull(resultContainer.get());
    }

    @Test
    void subscribeToProcessed_changesConfirmed_receives() {
        AsyncTestTree tree = new AsyncTestTree();
        AtomicReference<Map.@Nullable Entry<SignalCommand, CommandResult>> resultContainer = new AtomicReference<>();

        tree.subscribeToProcessed((event, result) -> resultContainer
                .set(Map.entry(event, result)));

        SignalCommand command = TestUtil.writeRootValueCommand("submitted");
        tree.commitSingleCommand(command);

        assertNull(resultContainer.get());

        // Directly confirm another command:
        tree.confirm(List.of(TestUtil.writeRootValueCommand("confirmed")));

        var confirmedResult = resultContainer.get();
        assertNotNull(confirmedResult);
        assertEquals(new StringNode("confirmed"),
                ((SignalCommand.SetCommand) confirmedResult.getKey()).value());

        tree.confirmSubmitted();
        var submittedResult = resultContainer.get();
        assertNotNull(submittedResult);
        assertEquals(new StringNode("submitted"),
                ((SignalCommand.SetCommand) submittedResult.getKey()).value());

        resultContainer.set(null);

        // No new things to confirm, no events to publish:
        tree.confirmSubmitted();
        assertNull(resultContainer.get());
    }

    @Test
    void subscribeToProcessed_failingCommandConfirmed_receives() {
        AsyncTestTree tree = new AsyncTestTree();
        AtomicReference<Map.Entry<SignalCommand, CommandResult>> resultContainer = new AtomicReference<>();

        tree.subscribeToProcessed((event, result) -> resultContainer
                .set(Map.entry(event, result)));

        SignalCommand command = TestUtil.failingCommand();
        tree.commitSingleCommand(command);

        assertNull(resultContainer.get());

        tree.confirmSubmitted();

        assertEquals(command, resultContainer.get().getKey());
    }

    @Test
    void backgroundConfirm_effectRecoversAfterRunPendingAccessTasks()
            throws InterruptedException {
        AsyncTestTree tree = new AsyncTestTree();

        TestSharedNumberSignal signal = new TestSharedNumberSignal(tree,
                Id.ZERO, CommandValidator.ACCEPT_ALL);
        signal.set(100.0);

        Element element = new Element("input");
        UI.getCurrentOrThrow().getElement().appendChild(element);
        element.bindAttribute("max", signal.map(Object::toString));
        assertEquals("100.0", element.getAttribute("max"));

        signal.set(150.5);
        assertEquals("150.5", element.getAttribute("max"));
        tree.confirmSubmitted();
        tree.confirmSubmitted();

        // Confirm an external change on a background thread where
        // UI.getCurrent() is null, causing the effect's re-validation to be
        // dispatched via ui.access().
        Thread bgThread = new Thread(() -> tree
                .confirm(List.of(new SignalCommand.SetCommand(Id.random(),
                        Id.ZERO, new DoubleNode(120.0)))));
        bgThread.start();
        bgThread.join();
        assertFalse(
                VaadinSession.getCurrent().getPendingAccessQueue().isEmpty());

        // Drain the pending access queue so the deferred effect runs.
        VaadinService.getCurrent()
                .runPendingAccessTasks(VaadinSession.getCurrent());

        // After draining, the effect has recovered its observer.
        signal.set(200.0);
        assertEquals("200.0", element.getAttribute("max"));
    }
}
