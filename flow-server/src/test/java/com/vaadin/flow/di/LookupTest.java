/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.di;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LookupTest {

    @Test
    void of_nullServiceObject_throws() {
        assertThrows(NullPointerException.class, () -> {
            Lookup.of(null);
        });
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    @Test
    void of_serviceNotExtendingType_throws() {
        assertThrows(IllegalArgumentException.class, () -> {
            String service = "";
            Class type = List.class;
            Lookup.of(service, type);
        });
    }

    @Test
    void of_serviceIsFoundByProvidedTypes_serviceIsNotFoundByNotProvidedTypes() {
        ArrayList<String> service = new ArrayList<String>();
        Lookup lookup = Lookup.of(service, Collection.class);
        assertEquals(service, lookup.lookup(Collection.class));
        assertEquals(1, lookup.lookupAll(Collection.class).size());
        assertEquals(service,
                lookup.lookupAll(Collection.class).iterator().next());
        assertNull(lookup.lookup(List.class));
        assertEquals(0, lookup.lookupAll(List.class).size());
    }

    @Test
    void compose_bothLookupsHasService_resultingLookupReturnsServiceFromFirstLookup() {
        ArrayList<String> service = new ArrayList<String>();
        Lookup lookup1 = Lookup.of(service, Collection.class);
        Lookup lookup2 = Lookup.of(new LinkedList<String>(), Collection.class);

        Lookup compose = Lookup.compose(lookup1, lookup2);
        assertSame(service, compose.lookup(Collection.class));
    }

    @Test
    void compose_firstLookupHasNoService_resultingLookupReturnsServiceFromSecondLookup() {
        Lookup lookup1 = Lookup.of(new LinkedList<String>(), List.class);
        ArrayList<String> service = new ArrayList<String>();
        Lookup lookup2 = Lookup.of(service, Collection.class);

        Lookup compose = Lookup.compose(lookup1, lookup2);
        assertSame(service, compose.lookup(Collection.class));
    }

    @Test
    void compose_differentServicesForSameType_resultingLookupAllReturnsAllServices() {
        LinkedList<String> service1 = new LinkedList<String>();
        Lookup lookup1 = Lookup.of(service1, List.class);
        ArrayList<String> service2 = new ArrayList<String>();
        Lookup lookup2 = Lookup.of(service2, List.class, Collection.class);

        Lookup compose = Lookup.compose(lookup1, lookup2);
        @SuppressWarnings("rawtypes")
        Collection<List> lookupAll = compose.lookupAll(List.class);
        assertEquals(2, lookupAll.size());
        assertTrue(lookupAll.contains(service1));
        assertTrue(lookupAll.contains(service2));
    }
}
