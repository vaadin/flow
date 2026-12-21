/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.function;

import java.io.Serializable;

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.signals.local.ValueSignal;

/**
 * Creates a new outer value by merging a new inner value with the old outer
 * value. Used with the {@link ValueSignal#updater(ValueMerger)} helper method
 * to create write callbacks for immutable value patterns.
 * <p>
 * This interface is used with immutable value patterns where changing the inner
 * value requires creating a new outer value instance.
 * <p>
 * Example usage with a record:
 *
 * <pre>
 * record Todo(String task, boolean done) {
 *     Todo withTask(String task) {
 *         return new Todo(task, this.done);
 *     }
 *
 *     Todo withDone(boolean done) {
 *         return new Todo(this.task, done);
 *     }
 * }
 *
 * ValueSignal&lt;Todo&gt; todoSignal = new ValueSignal&lt;&gt;(
 *         new Todo("Buy groceries", false));
 * textField.bindValue(todoSignal.map(Todo::task),
 *         todoSignal.updater(Todo::withTask));
 * checkbox.bindValue(todoSignal.map(Todo::done),
 *         todoSignal.updater(Todo::withDone));
 * </pre>
 *
 * @param <O>
 *            the outer (parent) signal value type
 * @param <I>
 *            the inner (mapped) signal value type
 * @see ValueSignal#updater(ValueMerger)
 * @since 25.1
 */
@FunctionalInterface
public interface ValueMerger<O extends @Nullable Object, I extends @Nullable Object>
        extends Serializable {
    /**
     * Creates a new outer value by merging the new inner value with the old
     * outer value.
     *
     * @param outerValue
     *            the current outer signal value
     * @param newInnerValue
     *            the new inner value to merge
     * @return the new outer value
     */
    O merge(O outerValue, I newInnerValue);
}
