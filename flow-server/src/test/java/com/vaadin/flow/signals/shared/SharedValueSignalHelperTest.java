/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.signals.SignalTestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SharedValueSignalHelperTest extends SignalTestBase {

    record ImmutablePerson(String name, int age) {
        ImmutablePerson withName(String name) {
            return new ImmutablePerson(name, this.age);
        }

        ImmutablePerson withAge(int age) {
            return new ImmutablePerson(this.name, age);
        }
    }

    @Test
    @SuppressWarnings("NullAway")
    void updater_nullUpdater_throwsNullPointerException() {
        SharedValueSignal<ImmutablePerson> signal = new SharedValueSignal<>(
                new ImmutablePerson("Alice", 30));
        assertThrows(NullPointerException.class, () -> signal.updater(null));
    }

    @Test
    void updater_returnsCallback() {
        SharedValueSignal<ImmutablePerson> signal = new SharedValueSignal<>(
                new ImmutablePerson("Alice", 30));
        SerializableConsumer<String> callback = signal
                .updater(ImmutablePerson::withName);
        assertNotNull(callback);
    }

    @Test
    void updater_callbackUpdatesSignal() {
        SharedValueSignal<ImmutablePerson> signal = new SharedValueSignal<>(
                new ImmutablePerson("Alice", 30));
        SerializableConsumer<String> callback = signal
                .updater(ImmutablePerson::withName);

        callback.accept("Bob");

        assertEquals("Bob", signal.peek().name());
        assertEquals(30, signal.peek().age());
    }

    @Test
    void updater_multipleCallbackInvocations_updatesSignalEachTime() {
        SharedValueSignal<ImmutablePerson> signal = new SharedValueSignal<>(
                new ImmutablePerson("Alice", 30));
        SerializableConsumer<String> callback = signal
                .updater(ImmutablePerson::withName);

        callback.accept("Bob");
        assertEquals("Bob", signal.peek().name());

        callback.accept("Charlie");
        assertEquals("Charlie", signal.peek().name());

        callback.accept("Diana");
        assertEquals("Diana", signal.peek().name());
    }

    @Test
    void updater_preservesOtherFields() {
        SharedValueSignal<ImmutablePerson> signal = new SharedValueSignal<>(
                new ImmutablePerson("Alice", 30));
        SerializableConsumer<String> nameCallback = signal
                .updater(ImmutablePerson::withName);

        nameCallback.accept("Bob");

        assertEquals("Bob", signal.peek().name());
        assertEquals(30, signal.peek().age());
    }

    @Test
    void updater_withNullValue_works() {
        SharedValueSignal<ImmutablePerson> signal = new SharedValueSignal<>(
                new ImmutablePerson("Alice", 30));
        SerializableConsumer<String> callback = signal
                .updater(ImmutablePerson::withName);

        callback.accept(null);

        assertEquals(null, signal.peek().name());
        assertEquals(30, signal.peek().age());
    }

    @Test
    void updater_multipleDifferentUpdaters_canBeCreated() {
        SharedValueSignal<ImmutablePerson> signal = new SharedValueSignal<>(
                new ImmutablePerson("Alice", 30));
        SerializableConsumer<String> nameCallback = signal
                .updater(ImmutablePerson::withName);
        SerializableConsumer<Integer> ageCallback = signal
                .updater(ImmutablePerson::withAge);

        nameCallback.accept("Bob");
        assertEquals("Bob", signal.peek().name());
        assertEquals(30, signal.peek().age());

        ageCallback.accept(35);
        assertEquals("Bob", signal.peek().name());
        assertEquals(35, signal.peek().age());
    }
}
