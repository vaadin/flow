/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.NotSerializableException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class SharedSignalSerializationTest {

    /**
     * Performs actual serialization/deserialization
     *
     * @param <T>
     *            the type of the instance
     * @param instance
     *            the instance
     * @return the copy of the source object
     * @throws Throwable
     *             if something goes wrong.
     */
    @SuppressWarnings({ "UnusedReturnValue", "WeakerAccess" })
    <T> T serializeAndDeserialize(T instance) throws Throwable {
        ByteArrayOutputStream bs = new ByteArrayOutputStream();
        ObjectOutputStream out = new ObjectOutputStream(bs);
        out.writeObject(instance);
        byte[] data = bs.toByteArray();
        ObjectInputStream in = new ObjectInputStream(
                new ByteArrayInputStream(data));

        @SuppressWarnings("unchecked")
        T readObject = (T) in.readObject();

        return readObject;
    }

    @Test
    void sharedValueSignal_notSerializable() {
        SharedValueSignal<String> signal = new SharedValueSignal<>("");
        assertThrows(NotSerializableException.class,
                () -> serializeAndDeserialize(signal));
    }

    @Test
    void sharedListSignal_notSerializable() {
        SharedListSignal<String> signal = new SharedListSignal<>(String.class);
        assertThrows(NotSerializableException.class,
                () -> serializeAndDeserialize(signal));

    }

    @Test
    void sharedMapSignal_notSerializable() {
        SharedMapSignal<String> signal = new SharedMapSignal<>(String.class);
        assertThrows(NotSerializableException.class,
                () -> serializeAndDeserialize(signal));
    }

    @Test
    void sharedNodeSignal_notSerializable() {
        SharedNodeSignal signal = new SharedNodeSignal();
        assertThrows(NotSerializableException.class,
                () -> serializeAndDeserialize(signal));
    }

    @Test
    void sharedNumberSignal_notSerializable() {
        SharedNumberSignal signal = new SharedNumberSignal(0.0);
        assertThrows(NotSerializableException.class,
                () -> serializeAndDeserialize(signal));
    }
}
