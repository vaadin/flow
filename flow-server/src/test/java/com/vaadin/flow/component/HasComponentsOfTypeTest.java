/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class HasComponentsOfTypeTest {

    @Tag("breadcrumb-item")
    static class Item extends Component {
        Item(String id) {
            setId(id);
        }
    }

    @Tag("breadcrumb-trail")
    static class Trail extends Component implements HasComponentsOfType<Item> {
    }

    @Test
    void typedContainer_addGetIndexOf() {
        Trail trail = new Trail();
        Item a = new Item("a");
        Item b = new Item("b");

        // Compile-time check: add only accepts Item or subtypes.
        trail.add(a, b);

        assertEquals(2, trail.getComponentCount());
        // getComponentAt returns T (Item) without needing a cast at the call
        // site, which is the main point of the typed interface.
        Item first = trail.getComponentAt(0);
        assertSame(a, first);
        assertEquals(1, trail.indexOf(b));
    }

    @Test
    void typedContainer_addCollection_appendsInOrder() {
        Trail trail = new Trail();
        Item a = new Item("a");
        Item b = new Item("b");

        trail.add(List.of(a, b));

        assertEquals(2, trail.getComponentCount());
        assertSame(a, trail.getComponentAt(0));
        assertSame(b, trail.getComponentAt(1));
    }

    @Test
    void typedContainer_removeCollection_detachesGivenItems() {
        Trail trail = new Trail();
        Item a = new Item("a");
        Item b = new Item("b");
        Item c = new Item("c");
        trail.add(a, b, c);

        trail.remove(List.of(a, c));

        assertEquals(1, trail.getComponentCount());
        assertSame(b, trail.getComponentAt(0));
    }
}
