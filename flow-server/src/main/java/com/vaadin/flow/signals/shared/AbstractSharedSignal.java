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
package com.vaadin.flow.signals.shared;

import java.io.Serializable;
import java.util.Objects;
import java.util.concurrent.Executor;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.vaadin.flow.internal.UsageStatistics;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.signals.Id;
import com.vaadin.flow.signals.InvalidSignalValueTypeException;
import com.vaadin.flow.signals.Node;
import com.vaadin.flow.signals.Node.Data;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.SignalEnvironment;
import com.vaadin.flow.signals.function.CommandValidator;
import com.vaadin.flow.signals.impl.Transaction;
import com.vaadin.flow.signals.impl.TransientListener;
import com.vaadin.flow.signals.impl.UsageTracker;
import com.vaadin.flow.signals.impl.UsageTracker.Usage;
import com.vaadin.flow.signals.operations.InsertOperation;
import com.vaadin.flow.signals.operations.SignalOperation;
import com.vaadin.flow.signals.shared.impl.CommandResult;
import com.vaadin.flow.signals.shared.impl.SignalTree;
import com.vaadin.flow.signals.shared.impl.StagedTransaction;
import com.vaadin.flow.signals.shared.impl.TreeRevision;

/**
 * Base type for full-featured signals that are backed by a transactional signal
 * tree.
 * <p>
 * This signal may be synchronized across a cluster. In that case, changes to
 * the signal value are only confirmed asynchronously. The regular signal
 * {@link #get()} returns the assumed value based on local modifications whereas
 * {@link #peekConfirmed()} gives access to the confirmed value.
 *
 * @param <T>
 *            the signal value type
 * @since 25.1
 */
public abstract class AbstractSharedSignal<T extends @Nullable Object>
        implements Signal<T> {
    /**
     * Converts a command result into a specific value type.
     *
     * @param <T>
     *            the result value type
     */
    @FunctionalInterface
    protected interface ResultConverter<T extends @Nullable Object>
            extends Serializable {
        /**
         * Converts an accepted command result into a result value.
         *
         * @param accept
         *            the accepted command result, not <code>null</code>
         * @return the converted value, may be <code>null</code>
         */
        @Nullable
        T convert(CommandResult.Accept accept);
    }

    /**
     * Creates a child signal instance from a node ID.
     *
     * @param <I>
     *            the child signal type
     */
    @FunctionalInterface
    protected interface ChildSignalFactory<I extends AbstractSharedSignal<?>> {
        /**
         * Creates a child signal instance for the given node ID.
         *
         * @param childId
         *            the node ID for the child signal, not <code>null</code>
         * @return the child signal instance, not <code>null</code>
         */
        I create(Id childId);
    }

    /*
     * Subclasses that override createUsage(Transaction) keep having their
     * override called from get() so that it doesn't silently stop working.
     */
    private static final ClassValue<Boolean> OVERRIDES_LEGACY_CREATE_USAGE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> current = type; current != null
                    && current != AbstractSharedSignal.class; current = current
                            .getSuperclass()) {
                try {
                    current.getDeclaredMethod("createUsage", Transaction.class);
                    return true;
                } catch (NoSuchMethodException e) { // NOSONAR
                    // not declared on this level
                }
            }
            return false;
        }
    };

    private final SignalTree tree;
    private final Id id;
    private final CommandValidator validator;

    private static final ObjectMapper OBJECT_MAPPER;
    static {
        OBJECT_MAPPER = new ObjectMapper();
        UsageStatistics.markAsUsed("flow/shared-signal", null);
    }

    /**
     * Signal validator that accepts anything. This is defined as a constant to
     * enable using <code>==</code> to detect and optimize cases where no
     * validation is applied.
     */
    protected static final CommandValidator ANYTHING_GOES = CommandValidator.ACCEPT_ALL;

    /**
     * Creates a new signal instance with the given id and validator for the
     * given signal tree.
     *
     * @param tree
     *            the signal tree that contains the value for this signal, not
     *            <code>null</code>
     * @param id
     *            the id of the signal node within the signal tree, not
     *            <code>null</code>
     * @param validator
     *            the validator to check operations submitted to this singal,
     *            not <code>null</code>
     */
    protected AbstractSharedSignal(SignalTree tree, Id id,
            CommandValidator validator) {
        this.tree = Objects.requireNonNull(tree);
        this.validator = Objects.requireNonNull(validator);
        this.id = Objects.requireNonNull(id);
    }

    /**
     * Gets the data node for this signal in the given tree revision.
     *
     * @param revision
     *            the tree revision to read from, not <code>null</code>
     * @return the data node, or <code>null</code> if there is no node for this
     *         signal in the revision
     */
    protected @Nullable Data data(TreeRevision revision) {
        return revision.data(id()).orElse(null);
    }

    /**
     * Gets the data node for this signal in the given transaction.
     *
     * @param transaction
     *            the transaction to read from, not <code>null</code>
     * @return the data node, or <code>null</code> if there is no node for this
     *         signal in the transaction
     */
    protected @Nullable Data data(Transaction transaction) {
        return data(transaction.read(tree()));
    }

    @SuppressWarnings("NullAway")
    @Override
    public T get() {
        if (!UsageTracker.isGetAllowed()
                && !Transaction.inExplicitTransaction()) {
            throw new IllegalStateException(
                    "Signal.get() was called outside a reactive context. "
                            + "Use peek() to read the value without setting up "
                            + "dependency tracking, or use "
                            + "Signal.untracked(() -> signal.get()) to "
                            + "explicitly opt out.");
        }
        Transaction transaction = Transaction.getCurrent();
        Data data = data(transaction);

        if (transaction instanceof StagedTransaction && data != null) {
            /*
             * This could be optimized to avoid creating the command if
             * lastUpdate has already been set in the same transaction
             */
            submit(new SignalCommand.LastUpdateCondition(Id.random(), id(),
                    data.lastUpdate()));
        }

        /*
         * Extract value before registering since extracting sets up state that
         * is used by registerDepedency in the case of computed signals.
         */
        T value;
        try {
            value = extractValue(data);
        } catch (Exception e) {
            /*
             * The caller still depends on the value, e.g. for a value that
             * cannot be converted or a cached signal holding an exception, so
             * register the usage also in this case. This includes a checked
             * exception that application code throws without declaring it. A
             * failing registration, e.g. a tracker that denies reading signals,
             * must not hide the original exception. It is not attached to it
             * either: a cached signal throws the same stored instance on every
             * read, so the attached failures would pile up there and show up in
             * unrelated reads. It is only logged at debug level.
             */
            if (UsageTracker.isActive() && dependsOnFailedRead(transaction)) {
                try {
                    UsageTracker
                            .registerUsage(createUsageFor(transaction, data));
                } catch (Exception registrationFailure) {
                    // Not rethrown, the original exception is thrown below
                    getLogger().debug(
                            "Could not register the usage of a failed signal read",
                            registrationFailure);
                }
            }
            throw e;
        }
        if (UsageTracker.isActive()) {
            UsageTracker.registerUsage(createUsageFor(transaction, data));
        }
        return value;
    }

    private Usage createUsageFor(Transaction transaction, @Nullable Data data) {
        if (OVERRIDES_LEGACY_CREATE_USAGE.get(getClass()).booleanValue()) {
            // Deprecated method still called while subclasses override it
            return createUsage(transaction); // NOSONAR
        }
        return createUsage(transaction, data);
    }

    @SuppressWarnings("NullAway")
    @Override
    public T peek() {
        return extractValue(data(Transaction.getCurrent()));
    }

    /**
     * Reads the confirmed value without setting up any dependencies. The
     * confirmed value doesn't consider changes in the current transaction or
     * changes that have been submitted but not yet confirmed in a cluster.
     *
     * @return the confirmed signal value
     */
    @SuppressWarnings("NullAway")
    public T peekConfirmed() {
        return extractValue(data(tree().confirmed()));
    }

    /**
     * Gets the validator used by this signal instance.
     *
     * @return the used validator, not <code>null</code>
     */
    protected CommandValidator validator() {
        return validator;
    }

    /**
     * Merges the validator used by this signal with the given validator. This
     * chains the two validators so that both must accept any change but it
     * additionally avoids redundant chaining in case either validator is
     * {@link #ANYTHING_GOES}.
     *
     * @param validator
     *            the validator to merge, not <code>null</code>
     * @return a combined validator, not <code>null</code>
     */
    protected CommandValidator mergeValidators(CommandValidator validator) {
        CommandValidator own = validator();
        if (own == ANYTHING_GOES) {
            return validator;
        } else if (validator == ANYTHING_GOES) {
            return own;
        } else {
            return own.and(validator);
        }
    }

    /**
     * Extracts the value for this signal from the given signal data node.
     *
     * @param data
     *            the data node to extract the value from, or <code>null</code>
     *            if the node doesn't exist in the tree
     * @return the signal value
     */
    protected abstract @Nullable T extractValue(@Nullable Data data);

    /**
     * Gets a reference value that will be used to determine whether a
     * dependency based on previous usage should be invalidated. This is done by
     * getting one reference value when the dependency occurs and then comparing
     * that to the current value to determine if the value has changed.
     * <p>
     * The implementation should return an object that changes if and only if
     * the {@link #get()} of this signal changes.
     *
     * @param data
     *            the data node to read from, not <code>null</code>
     * @return a reference value to use for validity checks, may be
     *         <code>null</code>
     */
    protected abstract @Nullable Object usageChangeValue(Data data);

    /**
     * Checks whether a caller still depends on this signal after reading its
     * value has thrown an exception. In that case, the usage of this signal is
     * registered so that the caller is invalidated when the value changes, e.g.
     * when it can be read again.
     * <p>
     * The default implementation returns <code>true</code>. A signal that could
     * not produce any state has nothing to depend on and can return
     * <code>false</code>.
     *
     * @param transaction
     *            the transaction of the read, not <code>null</code>
     * @return <code>true</code> to register the usage of this signal,
     *         <code>false</code> to not register it
     * @since 25.4.1
     */
    protected boolean dependsOnFailedRead(Transaction transaction) {
        return true;
    }

    /**
     * Checks if the given command is valid according to this signal's
     * validator. Condition commands are always considered valid, transaction
     * commands are valid if all nested commands are valid, and other commands
     * are validated using the configured validator.
     *
     * @param command
     *            the command to validate, not <code>null</code>
     * @return <code>true</code> if the command is valid, <code>false</code>
     *         otherwise
     */
    boolean isValid(SignalCommand command) {
        if (command instanceof SignalCommand.ConditionCommand) {
            return true;
        } else if (command instanceof SignalCommand.TransactionCommand tx) {
            return tx.commands().stream().allMatch(this::isValid);
        } else {
            return validator().isValid(command);
        }
    }

    /**
     * Submits a command for this signal and updates the given operation using
     * the given result converter once the command result is confirmed. The
     * command is submitted through the current {@link Transaction} and it uses
     * {@link SignalEnvironment#getCurrentResultNotifier()} for delivering the
     * result update.
     *
     * @param <R>
     *            the result type
     * @param <O>
     *            the operation type
     * @param command
     *            the command to submit, not <code>null</code>
     * @param resultConverter
     *            a callback for creating an operation result value based on the
     *            command result, not <code>null</code>
     * @param operation
     *            the operation to update with the eventual result, not
     *            <code>null</code>
     * @return the provided operation, for chaining
     */
    protected <R, O extends SignalOperation<R>> O submit(SignalCommand command,
            ResultConverter<R> resultConverter, O operation) {
        // Remove is issued through the parent but targets the child
        assert command instanceof SignalCommand.RemoveCommand
                || id().equals(command.targetNodeId());

        if (!isValid(command)) {
            throw new UnsupportedOperationException();
        }

        Executor notifier = SignalEnvironment.getCurrentResultNotifier();

        Transaction.getCurrent().include(tree(), command, result -> {
            operation.result().completeAsync(() -> {
                if (result instanceof CommandResult.Accept accept) {
                    return new SignalOperation.Result<>(
                            resultConverter.convert(accept));
                } else if (result instanceof CommandResult.Reject reject) {
                    return new SignalOperation.Error<>(reject.reason());
                } else {
                    throw new RuntimeException(
                            "Unsupported result type: " + result);
                }
            }, notifier);
        });

        return operation;
    }

    /**
     * Submits a command for this signal and updates the given operation without
     * a value once the command result is confirmed. This is a shorthand for
     * {@link #submit(SignalCommand, ResultConverter, SignalOperation)} in the
     * case of operations that don't have a result value.
     *
     * @param <O>
     *            the operation type
     * @param command
     *            the command to submit, not <code>null</code>
     * @param operation
     *            the operation to update with the eventual result, not
     *            <code>null</code>
     * @return the provided operation, for chaining
     */
    protected <O extends SignalOperation<Void>> O submitVoidOperation(
            SignalCommand command, O operation) {
        return submit(command, success -> null, operation);
    }

    /**
     * Submits a command for this signal and creates and insert operation that
     * is updated once the command result is confirmed. This is a shorthand for
     * {@link #submit(SignalCommand, ResultConverter, SignalOperation)} in the
     * case of insert operations.
     *
     * @param <I>
     *            the insert operation type
     * @param command
     *            the command to submit, not <code>null</code>
     * @param childFactory
     *            callback used to create a signal instance in the insert
     *            operation, not <code>null</code>
     * @return the created insert operation, not <code>null</code>
     */
    protected <I extends AbstractSharedSignal<?>> InsertOperation<I> submitInsert(
            SignalCommand command, ChildSignalFactory<I> childFactory) {
        return submitVoidOperation(command, new InsertOperation<>(
                childFactory.create(command.commandId())));
    }

    /**
     * Submits a command for this signal and uses the provided result converter
     * to updates the created operation once the command result is confirmed.
     * This is a shorthand for
     * {@link #submit(SignalCommand, ResultConverter, SignalOperation)} in the
     * case of using the default operation type.
     *
     * @param <R>
     *            the operation result value
     * @param command
     *            the command to submit, not <code>null</code>
     * @param resultConverter
     *            a callback for creating an operation result value based on the
     *            command result, not <code>null</code>
     * @return the created operation instance, not <code>null</code>
     */
    protected <R> SignalOperation<R> submit(SignalCommand command,
            ResultConverter<R> resultConverter) {
        return submit(command, resultConverter, new SignalOperation<R>());
    }

    /**
     * Submits a command for this signal and updates the created operation
     * without a value once the command result is confirmed. This is a shorthand
     * for {@link #submit(SignalCommand, ResultConverter, SignalOperation)} in
     * the case of using the default operation type and no result value.
     *
     * @param command
     *            the command to submit, not <code>null</code>
     * @return the created operation instance, not <code>null</code>
     */
    protected SignalOperation<Void> submit(SignalCommand command) {
        return submitVoidOperation(command, new SignalOperation<Void>());
    }

    /**
     * Gets the unique id of this signal instance. The id will be the same for
     * other signal instances backed by the same data, e.g. in the case of using
     * {@link #asNode()} to create a signal of different type.
     *
     * @return the signal id, not null
     */
    public Id id() {
        return id;
    }

    /**
     * Gets the signal tree that stores the value for this signal.
     *
     * @return the signal tree, not <code>null</code>
     */
    protected SignalTree tree() {
        return tree;
    }

    /**
     * Creates a usage instance based on the current state of this signal.
     * <p>
     * This reads the data of this signal from the transaction and then
     * delegates to {@link #createUsage(Transaction, Data)}. {@link #get()}
     * calls {@link #createUsage(Transaction, Data)} directly with the data the
     * returned value was extracted from, so that a concurrent change between
     * reading the value and creating the usage is detected. For compatibility,
     * {@link #get()} still calls this method instead if a subclass overrides
     * it, but such a subclass doesn't get that concurrent change detected.
     *
     * @param transaction
     *            the transaction for which the usage occurs, not
     *            <code>null</code>
     * @return a usage instance, not <code>null</code>
     * @deprecated override {@link #createUsage(Transaction, Data)} instead,
     *             since that is the method used by {@link #get()}
     */
    @Deprecated(since = "25.5", forRemoval = true)
    protected Usage createUsage(Transaction transaction) {
        return createUsage(transaction, data(transaction));
    }

    /**
     * Creates a usage instance that detects changes compared to the given data
     * of this signal.
     * <p>
     * Unlike {@link #createUsage(Transaction)}, which reads the current data
     * itself, this method uses the provided data as the baseline for change
     * detection. {@link #get()} passes the same data that its return value was
     * extracted from, so that a change that is applied concurrently by another
     * thread after reading the value is reported as a change by the usage.
     *
     * @param transaction
     *            the transaction for which the usage occurs, not
     *            <code>null</code>
     * @param data
     *            the data of this signal to use as the baseline for change
     *            detection, or <code>null</code> if there is no node for this
     *            signal
     * @return a usage instance, not <code>null</code>
     */
    protected Usage createUsage(Transaction transaction, @Nullable Data data) {
        if (data == null) {
            // Node is removed so no usage to track
            return UsageTracker.NO_USAGE;
        }

        // Capture so that we can use it later
        Object originalValue = usageChangeValue(data);

        return new Usage() {
            @Override
            public boolean hasChanges() {
                Data currentData = data(Transaction.getCurrent());

                return currentData != null && !Objects.equals(originalValue,
                        usageChangeValue(currentData));
            }

            @Override
            public Registration onNextChange(TransientListener listener) {
                SignalTree tree = tree();

                /*
                 * Lock the tree to eliminate the risk that it processes a
                 * change after checking for previous changes but before adding
                 * a listener to the tree, since the listener would in that case
                 * miss that change
                 */
                tree.getLock().lock();
                try {
                    /*
                     * Run the listener right away if there's already a change.
                     */
                    if (hasChanges()) {
                        boolean listenToNext = listener.invoke(true);
                        /*
                         * If the listener is no longer interested in changes
                         * after an initial invocation, then return without
                         * adding a listener to the tree and thus without
                         * anything to clean up.
                         */
                        if (!listenToNext) {
                            return () -> {
                            };
                        }
                    }

                    // avoid lambda to allow proper deserialization
                    TransientListener transientListener = new TransientListener() {
                        @Override
                        public boolean invoke(boolean immediate) {
                            /*
                             * Only invoke the listener if the tree change is
                             * relevant in the context of this usage instance
                             */
                            if (hasChanges()) {
                                /*
                                 * Run listener and let it decide if we should
                                 * keep listening to the tree
                                 */
                                return listener.invoke(immediate);
                            } else {
                                /*
                                 * Keep listening to the tree since the listener
                                 * hasn't yet been invoked
                                 */
                                return true;
                            }
                        }
                    };
                    return tree.observeNextChange(id(), transientListener);
                } finally {
                    tree.getLock().unlock();
                }

            }

            @Override
            public Registration onNextWrite(TransientListener listener) {
                /*
                 * Every write to the node notifies the listener, without
                 * comparing with the value captured by this usage
                 */
                return tree().observeNextChange(id(), listener);
            }
        };
    }

    /**
     * Converts this signal into a node signal. This allows further conversion
     * into any specific signal type through the methods in
     * {@link SharedNodeSignal}. The converted signal is backed by the same
     * underlying data and uses the same validator as this signal.
     *
     * @return this signal as a node signal, not <code>null</code>
     */
    protected SharedNodeSignal asNode() {
        // This method is protected to avoid exposing in cases where it doesn't
        // make sense
        assert (!(this instanceof SharedNodeSignal));

        return new SharedNodeSignal(tree(), id(), validator());
    }

    /**
     * Helper to submit a clear command. This is a helper is re-defined as
     * public in the signal types where a clear operation makes sense.
     *
     * @return the created signal operation instance, not <code>null</code>
     */
    protected SignalOperation<Void> clear() {
        return submit(new SignalCommand.ClearCommand(Id.random(), id()));
    }

    /**
     * Helper to submit a remove command. This is a helper is re-defined as
     * public in the signal types where a remove operation makes sense.
     *
     * @param child
     *            the child signal to remove, not <code>null</code>
     *
     * @return the created signal operation instance, not <code>null</code>
     */
    protected SignalOperation<Void> remove(AbstractSharedSignal<?> child) {
        return submit(
                new SignalCommand.RemoveCommand(Id.random(), child.id(), id()));
    }

    /**
     * Helper to convert the given object to JSON using the global signal object
     * mapper.
     *
     * @see SignalEnvironment
     *
     * @param value
     *            the object to convert to JSON
     * @return the converted JSON node, not <code>null</code>
     */
    protected static JsonNode toJson(@Nullable Object value) {
        return OBJECT_MAPPER.valueToTree(value);
    }

    /**
     * Helper to convert the given object to JSON after verifying that the given
     * type can hold it. A value of any other type would be serialized as JSON
     * that cannot be deserialized back, which would make every subsequent read
     * through that type fail for everyone using the same tree. Signals that
     * declare the type their values are read as use this instead of
     * {@link #toJson(Object)}.
     *
     * @param valueType
     *            the type that the value is read back as, not <code>null</code>
     * @param value
     *            the object to convert to JSON
     * @return the converted JSON node, not <code>null</code>
     * @throws InvalidSignalValueTypeException
     *             if the value is not an instance of the given type
     * @since 25.3
     */
    protected static JsonNode toJson(JavaType valueType,
            @Nullable Object value) {
        if (value != null && !valueType.getRawClass().isInstance(value)) {
            throw new InvalidSignalValueTypeException(
                    "Cannot use a value of type " + value.getClass().getName()
                            + " with a signal that has the value type "
                            + valueType + ".");
        }
        return toJson(value);
    }

    /**
     * Helper to convert the given JSON to a Java instance of the given type
     * using the global signal object mapper.
     *
     * @see SignalEnvironment
     *
     * @param <T>
     *            the target type
     * @param value
     *            the JSON value to convert
     * @param targetType
     *            the target type, not <code>null</code>
     * @return the converted Java instance
     * @deprecated use {@link #fromJson(JsonNode, JavaType)} instead, which also
     *             retains the type arguments of a parameterized type such as
     *             <code>Set&lt;String&gt;</code>
     */
    @Deprecated(since = "25.3", forRemoval = true)
    protected static <T> @Nullable T fromJson(@Nullable JsonNode value,
            Class<T> targetType) {
        return fromJson(value, constructType(targetType));
    }

    /**
     * Helper to convert the given JSON to a Java instance of the given type
     * using the global signal object mapper. The type arguments of a
     * parameterized type such as <code>Set&lt;String&gt;</code> are retained.
     *
     * @see SignalEnvironment
     *
     * @param <T>
     *            the target type
     * @param value
     *            the JSON value to convert
     * @param targetType
     *            the target type, not <code>null</code>
     * @return the converted Java instance
     * @since 25.3
     */
    protected static <T> @Nullable T fromJson(@Nullable JsonNode value,
            JavaType targetType) {
        try {
            return OBJECT_MAPPER.treeToValue(value, targetType);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Resolves the given class into a type definition that can be used for
     * reading signal values.
     *
     * @param type
     *            the class to resolve, not <code>null</code>
     * @return the resolved type, not <code>null</code>
     * @since 25.3
     */
    protected static JavaType constructType(Class<?> type) {
        return OBJECT_MAPPER.constructType(Objects.requireNonNull(type));
    }

    /**
     * Resolves the given type reference into a type definition that can be used
     * for reading signal values. The type arguments of a parameterized type
     * such as <code>Set&lt;String&gt;</code> are retained.
     *
     * @param typeReference
     *            the type reference to resolve, not <code>null</code>
     * @return the resolved type, not <code>null</code>
     * @since 25.3
     */
    protected static JavaType constructType(TypeReference<?> typeReference) {
        return OBJECT_MAPPER
                .constructType(Objects.requireNonNull(typeReference));
    }

    /**
     * Helper to convert the value of the given node into Java object of the
     * given type.
     *
     * @param <T>
     *            the Java object type
     * @param node
     *            the signal node to read the value from, not <code>null</code>
     * @param valueType
     *            the type to convert to, not <code>null</code>
     * @return the converted Java instance
     * @deprecated use {@link #nodeValue(Node, JavaType)} instead, which also
     *             retains the type arguments of a parameterized type such as
     *             <code>Set&lt;String&gt;</code>
     */
    @Deprecated(since = "25.3", forRemoval = true)
    protected static <T> @Nullable T nodeValue(Node node, Class<T> valueType) {
        return nodeValue(node, constructType(valueType));
    }

    /**
     * Helper to convert the value of the given node into Java object of the
     * given type. The type arguments of a parameterized type such as
     * <code>Set&lt;String&gt;</code> are retained.
     *
     * @param <T>
     *            the Java object type
     * @param node
     *            the signal node to read the value from, not <code>null</code>
     * @param valueType
     *            the type to convert to, not <code>null</code>
     * @return the converted Java instance
     * @since 25.3
     */
    protected static <T> @Nullable T nodeValue(Node node, JavaType valueType) {
        assert node instanceof Data;

        return fromJson(((Data) node).value(), valueType);
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(AbstractSharedSignal.class);
    }
}
