/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.util.Arrays;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.vaadin.flow.dom.Element;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HasOrderedComponentsTest {

    static class TestOrderedComponents implements HasOrderedComponents {

        @Override
        public Element getElement() {
            return null;
        }

        @Override
        public Stream<Component> getChildren() {
            return null;
        }

    }

    @Tag("div")
    static class TestComponentContianer extends Component
            implements HasOrderedComponents {

    }

    @Tag(Tag.A)
    static class Anchor extends Component {

    }

    private HasOrderedComponents components = Mockito
            .spy(TestOrderedComponents.class);

    private TestComponentContianer contianer = new TestComponentContianer();

    @Test
    void indexOf_componentIsChild_returnsIndexOfChild() {
        Component comp = Mockito.mock(Component.class);
        Mockito.when(components.getChildren())
                .thenReturn(Arrays.asList(Mockito.mock(Component.class), comp,
                        Mockito.mock(Component.class)).stream());

        assertEquals(1, components.indexOf(comp));

        contianer = new TestComponentContianer();
        comp = new Anchor();
        contianer.add(new Text(""), comp);
        assertEquals(1, contianer.indexOf(comp));
    }

    @Test
    void indexOf_componentIsNotChild_returnsNegative() {
        Component comp = Mockito.mock(Component.class);
        Mockito.when(components.getChildren())
                .thenReturn(Arrays.asList(Mockito.mock(Component.class),
                        Mockito.mock(Component.class)).stream());

        assertEquals(-1, components.indexOf(comp));
    }

    @Test
    void indexOf_componentIsNull_throws() {
        Mockito.when(components.getChildren()).thenReturn(Stream.empty());

        assertThrows(IllegalArgumentException.class,
                () -> components.indexOf(null));
    }

    @Test
    void getComponentCount_returnsChildrenSize() {
        Mockito.when(components.getChildren())
                .thenReturn(Arrays.asList(Mockito.mock(Component.class),
                        Mockito.mock(Component.class)).stream());
        assertEquals(2, components.getComponentCount());

        contianer = new TestComponentContianer();
        contianer.add(new Text(""), new Anchor());
        assertEquals(2, contianer.getComponentCount());
    }

    @Test
    void getComponentAt_returnsComponentAtIndex() {
        Component comp = Mockito.mock(Component.class);
        Mockito.when(components.getChildren())
                .thenReturn(Arrays.asList(Mockito.mock(Component.class), comp,
                        Mockito.mock(Component.class)).stream());

        assertSame(comp, components.getComponentAt(1));

        contianer = new TestComponentContianer();
        comp = new Anchor();
        contianer.add(new Text(""), comp);
        assertSame(comp, contianer.getComponentAt(1));
    }

    @Test
    void getComponentAt_negativeIndex_throws() {
        Mockito.when(components.getChildren())
                .thenReturn(Arrays.asList(Mockito.mock(Component.class),
                        Mockito.mock(Component.class)).stream());

        assertThrows(IllegalArgumentException.class,
                () -> components.getComponentAt(-1));
    }

    @Test
    void getComponentAt_indexIsGreaterThanSize_throws() {
        Mockito.when(components.getChildren())
                .thenReturn(Stream.of(Mockito.mock(Component.class)));

        assertThrows(IllegalArgumentException.class,
                () -> components.getComponentAt(2));
    }
}
