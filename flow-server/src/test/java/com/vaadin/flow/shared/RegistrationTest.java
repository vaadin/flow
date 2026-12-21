/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.shared;

import java.util.ArrayList;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.server.Command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegistrationTest {
    @Test
    void once_onlyCalledOnce() {
        AtomicBoolean invoked = new AtomicBoolean();
        Command action = () -> {
            boolean calledPreviously = invoked.getAndSet(true);

            assertFalse(calledPreviously,
                    "Command should not invoked previously");
        };

        Registration registration = Registration.once(action);

        assertFalse(invoked.get(), "Command should not yet be invoked");

        registration.remove();

        assertTrue(invoked.get(), "Command should be invoked");

        // Action will throw if invoked again
        registration.remove();
    }

    @Test
    void combine_removesAll() {
        AtomicBoolean firstRemoved = new AtomicBoolean();
        AtomicBoolean secondRemoved = new AtomicBoolean();

        Registration registration = Registration.combine(
                () -> firstRemoved.set(true), () -> secondRemoved.set(true));

        assertFalse(firstRemoved.get(), "Should not be removed yet");
        assertFalse(secondRemoved.get(), "Should not be removed yet");

        registration.remove();

        assertTrue(firstRemoved.get(), "Should be removed now");
        assertTrue(secondRemoved.get(), "Should be removed now");
    }

    @Test
    void addAndRemove_addsAndRemoves() {
        Collection<Object> collection = new ArrayList<>();
        Object o1 = new Object();
        Object o2 = new Object();

        Registration r1 = Registration.addAndRemove(collection, o1);
        assertEquals(1, collection.size());
        assertTrue(collection.contains(o1));

        Registration r2 = Registration.addAndRemove(collection, o2);
        assertEquals(2, collection.size());
        assertTrue(collection.contains(o2));

        r1.remove();
        assertEquals(1, collection.size());
        assertFalse(collection.contains(o1));

        r2.remove();
        assertTrue(collection.isEmpty());
    }
}
