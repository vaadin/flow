/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.vaadin.flow.function.SerializableBiPredicate;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.signals.Signal;

/**
 * Node feature for binding {@link Signal}s to various properties of a node.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
@NullMarked
public class SignalBindingFeature extends ServerSideFeature {

    public static final String TEXT = "text";
    public static final String CLASSES = "classes/";
    public static final String CLASS_GROUP = "classes/*";
    public static final String ENABLED = "enabled";
    public static final String VALUE = "value";
    public static final String THEMES = "themes/";
    public static final String THEME_GROUP = "themes/*";
    public static final String HTML_CONTENT = "htmlContent";
    public static final String CHILDREN = "children";

    private @Nullable Map<String, SignalBinding> values;

    private record SignalBinding(Signal<?> signal,
            @Nullable SerializableConsumer<?> writeCallback)
            implements
                Serializable {
    }

    /**
     * Creates a SignalBindingFeature for the given node.
     *
     * @param node
     *            the node which supports the feature
     */
    public SignalBindingFeature(StateNode node) {
        super(node);
    }

    /**
     * Sets a binding for the given key.
     *
     * @param key
     *            the key
     * @param signal
     *            the signal
     */
    public void setBinding(String key, Signal<?> signal) {
        setBinding(key, signal, null);
    }

    /**
     * Sets a binding for the given key with a write callback.
     *
     * @param key
     *            the key
     * @param signal
     *            the signal
     * @param writeCallback
     *            the callback to propagate value changes back, or
     *            <code>null</code> for a read-only binding
     */
    public void setBinding(String key, Signal<?> signal,
            @Nullable SerializableConsumer<?> writeCallback) {
        if (values == null) {
            values = new HashMap<>();
        }
        values.put(key, new SignalBinding(signal, writeCallback));
    }

    /**
     * Checks whether there is a binding for the given key.
     * 
     * @param key
     *            the key
     * @return true if there is a binding for the given key, false otherwise
     */
    public boolean hasBinding(String key) {
        if (values == null) {
            return false;
        }
        SignalBinding binding = values.get(key);
        return binding != null;
    }

    /**
     * Checks whether there is any binding with a key starting with the given
     * prefix.
     *
     * @param keyPrefix
     *            the key prefix
     * @return true if there is any binding with a key starting with the given
     *         prefix, false otherwise
     */
    public boolean hasAnyBinding(String keyPrefix) {
        if (values == null) {
            return false;
        }
        return values.keySet().stream()
                .anyMatch(key -> key.startsWith(keyPrefix));
    }

    /**
     * Gets the write callback for the given key.
     *
     * @param key
     *            the key
     * @param <T>
     *            the type of the consumer value
     * @return the write callback for the given key, or null if no callback is
     *         set
     */
    @SuppressWarnings("unchecked")
    public <T> @Nullable SerializableConsumer<T> getWriteCallback(String key) {
        if (values == null) {
            return null;
        }
        SignalBinding binding = values.get(key);
        return binding != null ? (SerializableConsumer<T>) binding.writeCallback
                : null;
    }

    /**
     * Gets the signal bound to the given key.
     *
     * @param key
     *            the key
     * @param <T>
     *            the type of the signal value
     * @return the signal bound to the given key, or null if no signal is bound
     */
    @SuppressWarnings("unchecked")
    public <T extends @Nullable Object> @Nullable Signal<T> getSignal(
            String key) {
        if (values == null) {
            return null;
        }
        SignalBinding binding = values.get(key);
        return binding != null ? (Signal<T>) binding.signal : null;
    }

    /**
     * Updates the signal value by invoking the write callback for the given
     * key. The callback is expected to update the signal value, and this method
     * will check whether the signal value was updated to the expected new
     * value. If the signal value differs from the expected new value after the
     * callback, the revert callback will be invoked with the current signal
     * value to revert the change.
     * 
     * @param key
     *            the key for which to update the signal value
     * @param oldValue
     *            the old value before the update, used for comparison in case
     *            of revert
     * @param newValue
     *            the expected new value to be set by the write callback
     * @param valueEquals
     *            a predicate to compare signal values for equality
     * @param revertCallback
     *            a callback to revert the component value to the updated
     *            signal's value if the signal value does not match the expected
     *            new value after invoking the write callback
     * @return true if the signal value was updated to the expected new value,
     *         false if a revert was performed
     * @param <T>
     *            the type of the signal value
     */
    @SuppressWarnings("unchecked")
    public <T extends @Nullable Object> boolean updateSignalByWriteCallback(
            String key, T oldValue, T newValue,
            SerializableBiPredicate<T, T> valueEquals,
            SerializableConsumer<T> revertCallback) {
        if (values == null) {
            throw new IllegalStateException(
                    "No signal bindings registered for key: " + key);
        }
        SignalBinding binding = values.get(key);
        if (binding == null || binding.writeCallback == null) {
            // Read-only binding: revert and throw
            revertCallback.accept(oldValue);
            throw new IllegalStateException(
                    "Cannot set value on a read-only signal binding. "
                            + "Provide a write callback to enable two-way binding.");
        }
        ((SerializableConsumer<T>) binding.writeCallback).accept(newValue);
        // Re-consult the signal after the callback
        T signalValue = ((Signal<T>) binding.signal).peek();
        if (!valueEquals.test(signalValue, newValue)) {
            // Signal value differs, revert
            revertCallback.accept(signalValue);
            // no need to fire event, signal change triggered that
            return false;
        }
        return true;
    }

}
