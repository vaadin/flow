/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.data.provider;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.shared.Registration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * @author Vaadin Ltd
 * @since 1.0
 *
 */
class AbstractDataProviderTest {

    private static class TestDataProvider
            extends AbstractDataProvider<Object, Object> {

        @Override
        public Stream<Object> fetch(Query<Object, Object> t) {
            return null;
        }

        @Override
        public int size(Query<Object, Object> t) {
            return 0;
        }

        @Override
        public boolean isInMemory() {
            return false;
        }
    }

    @Test
    void refreshAll_notifyListeners() {
        TestDataProvider dataProvider = new TestDataProvider();
        AtomicReference<DataChangeEvent<Object>> event = new AtomicReference<>();
        dataProvider.addDataProviderListener(ev -> {
            assertNull(event.get());
            event.set(ev);
        });
        dataProvider.refreshAll();
        assertNotNull(event.get());
        assertEquals(dataProvider, event.get().getSource());
    }

    @Test
    void removeListener_listenerIsNotNotified() {
        TestDataProvider dataProvider = new TestDataProvider();
        AtomicReference<DataChangeEvent<Object>> event = new AtomicReference<>();
        Registration registration = dataProvider
                .addDataProviderListener(event::set);
        registration.remove();
        dataProvider.refreshAll();
        assertNull(event.get());
    }

    @Test
    void eventUnregisterListener_insideListener() {
        TestDataProvider provider = new TestDataProvider();
        AtomicBoolean eventIsFired = new AtomicBoolean();
        provider.addListener(DataChangeEvent.class, event -> {
            eventIsFired.set(true);
            event.unregisterListener();
        });

        AtomicBoolean anotherListener = new AtomicBoolean();
        provider.addListener(DataChangeEvent.class, event -> {
            anotherListener.set(true);
        });

        provider.fireEvent(new DataChangeEvent<>(provider));
        assertTrue(eventIsFired.get());
        assertTrue(anotherListener.get());

        eventIsFired.set(false);
        anotherListener.set(false);
        provider.fireEvent(new DataChangeEvent<>(provider));
        assertFalse(eventIsFired.get());
        assertTrue(anotherListener.get());
    }

    @Test
    void eventUnregisterListener_outsideListener() {
        TestDataProvider provider = new TestDataProvider();
        AtomicReference<DataChangeEvent> savedEvent = new AtomicReference();
        provider.addListener(DataChangeEvent.class, event -> {
            savedEvent.set(event);
        });

        provider.fireEvent(new DataChangeEvent<>(provider));
        assertThrows(IllegalStateException.class,
                () -> savedEvent.get().unregisterListener());
    }

    @Test
    void eventUnregisterListener_insideListener_listenerThrows_listenerIsUnregistered() {
        TestDataProvider provider = new TestDataProvider();
        AtomicBoolean eventIsFired = new AtomicBoolean();
        provider.addListener(DataChangeEvent.class, event -> {
            eventIsFired.set(true);
            event.unregisterListener();
            throw new NullPointerException();
        });

        try {
            provider.fireEvent(new DataChangeEvent<>(provider));
            fail();
        } catch (NullPointerException ignore) {
            eventIsFired.set(false);
            provider.fireEvent(new DataChangeEvent<>(provider));
            assertFalse(eventIsFired.get());
        }
    }

}
