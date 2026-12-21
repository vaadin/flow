/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.local;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.fail;

class LocalSignalSerializationTest {

    private void assertSerializeAndDeserialize(Object obj) {
        try {
            serializeAndDeserialize(obj);
        } catch (Throwable e) {
            fail("Not Serializable: " + e.getClass().getName() + ": "
                    + e.getMessage());
        }
    }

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
    public <T> T serializeAndDeserialize(T instance) throws Throwable {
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
    void valueSignal_serializable() {
        ValueSignal<String> signal = new ValueSignal<>("");
        assertSerializeAndDeserialize(signal);

        signal.set("Test");
        assertSerializeAndDeserialize(signal);
    }

    @Test
    void listSignal_serializable() {
        ListSignal<String> signal = new ListSignal<>();
        assertSerializeAndDeserialize(signal);

        signal.insertFirst("Test");
        assertSerializeAndDeserialize(signal);
    }
}
