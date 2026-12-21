/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.operations;

import java.io.Serializable;
import java.util.concurrent.CompletableFuture;

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.function.SerializableFunction;

/**
 * An operation triggered on a signal instance. The result will be populated
 * when the operation has been confirmed. The type of the result depends on the
 * operation type.
 *
 * @param <T>
 *            the result type
 * @since 25.1
 */
public class SignalOperation<T extends @Nullable Object>
        implements Serializable {
    /**
     * The result of a signal operation.
     *
     * @param <T>
     *            the result type in case the operation was successful
     */
    public sealed interface ResultOrError<T extends @Nullable Object>
            extends Serializable {
        /**
         * Checks whether this instance represents successfully applied signal
         * operation.
         *
         * @return <code>true</code> if the operation was successful,
         *         <code>false</code> if there was an error
         */
        boolean successful();
    }

    /**
     * A successful signal operation result.
     *
     * @param <T>
     *            the result type
     * @param value
     *            the result value
     */
    public record Result<T extends @Nullable Object>(
            @Nullable T value) implements ResultOrError<T> {
        @Override
        public boolean successful() {
            return true;
        }
    }

    /**
     * A failed signal operation result.
     *
     * @param <T>
     *            the inherited result type which is not used for errors
     * @param reason
     *            the error reason message
     */
    public record Error<T extends @Nullable Object>(
            String reason) implements ResultOrError<T> {
        @Override
        public boolean successful() {
            return false;
        }
    }

    private final CompletableFuture<ResultOrError<T>> result;

    /**
     * Creates a new signal operation that will get a result later.
     */
    public SignalOperation() {
        result = new CompletableFuture<>();
    }

    /**
     * Creates a new signal operation that already has a result.
     * 
     * @param resultOrError
     *            the result of the operation, not <code>null</code>
     */
    public SignalOperation(ResultOrError<T> resultOrError) {
        assert resultOrError != null;
        result = CompletableFuture.completedFuture(resultOrError);
    }

    /**
     * Gets the eventual operation result.
     *
     * @return a completable future with the operation result, not
     *         <code>null</code>
     */
    public CompletableFuture<ResultOrError<T>> result() {
        return result;
    }

    /**
     * Creates a new operation that transforms the result value using the given
     * mapper function. If this operation fails, the mapped operation will also
     * fail with the same error.
     *
     * @param <R>
     *            the mapped result type
     * @param mapper
     *            the function to transform the result value, not
     *            <code>null</code>
     * @return a new operation with the mapped result, not <code>null</code>
     */
    public <R> SignalOperation<R> map(SerializableFunction<T, R> mapper) {
        SignalOperation<R> mapped = new SignalOperation<>();
        forwardMappedResult(mapped, mapper);
        return mapped;
    }

    /**
     * Forwards the result of this operation to another operation after applying
     * the mapper function. If this operation fails, the target operation will
     * also fail with the same error.
     *
     * @param <R>
     *            the mapped result type
     * @param target
     *            the operation to forward the result to, not <code>null</code>
     * @param mapper
     *            the function to transform the result value, not
     *            <code>null</code>
     */
    protected <R> void forwardMappedResult(SignalOperation<R> target,
            SerializableFunction<T, R> mapper) {
        result.thenAccept(resultOrError -> {
            if (resultOrError.successful()) {
                @Nullable
                T value = ((Result<T>) resultOrError).value();
                @SuppressWarnings("NullAway")
                R mapped = mapper.apply(value);
                target.result().complete(new Result<>(mapped));
            } else {
                target.result().complete(
                        new Error<>(((Error<?>) resultOrError).reason()));
            }
        });
    }
}
