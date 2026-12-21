/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.ComponentTest.TestComponent;
import com.vaadin.flow.component.ComponentTest.TracksAttachDetach;
import com.vaadin.flow.dom.ElementFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompositeNestedTest {
    TestLayout layout;
    TestComponent componentInComposite;
    Composite<?> compositeOuter;
    Composite<?> compositeInner;

    public static class TestComposite extends Composite<Component>
            implements TracksAttachDetach {

        private Component content;

        private AtomicInteger attachEvents = new AtomicInteger();
        private AtomicInteger detachEvents = new AtomicInteger();

        public TestComposite(Component content) {
            this.content = content;
        }

        @Override
        protected Component initContent() {
            return content;
        }

        @Override
        public AtomicInteger getAttachEvents() {
            return attachEvents;
        }

        @Override
        public AtomicInteger getDetachEvents() {
            return detachEvents;
        }

    }

    public static class TestLayout extends TestComponent {

        public TestLayout() {
            super(ElementFactory.createDiv());
        }

        public void addComponent(Component... components) {
            for (Component component : components) {
                getElement().appendChild(component.getElement());
            }
        }

    }

    @BeforeEach
    void setup() {
        layout = new TestLayout();
        componentInComposite = new TestComponent(
                ElementFactory.createDiv("Inside composite"));
        compositeInner = new TestComposite(componentInComposite) {
            @Override
            public String toString() {
                return "compositeInner";
            }
        };
        compositeOuter = new TestComposite(compositeInner) {
            @Override
            public String toString() {
                return "compositeOuter";
            }
        };
        layout.addComponent(compositeOuter);
    }

    @Test
    void compositeOuterElement() {
        assertEquals(componentInComposite.getElement(),
                compositeOuter.getElement());
    }

    @Test
    void compositeInnerElement() {
        assertEquals(componentInComposite.getElement(),
                compositeInner.getElement());
    }

    @Test
    void getParentElement_compositeOuter() {
        assertEquals(layout.getElement(),
                compositeOuter.getElement().getParent());
    }

    @Test
    void getParentElement_compositeInner() {
        assertEquals(layout.getElement(),
                compositeInner.getElement().getParent());
    }

    @Test
    void layoutChildElements() {
        CompositeTest.assertElementChildren(layout.getElement(),
                componentInComposite.getElement());
    }

    @Test
    void getParent_compositeOuter() {
        assertEquals(layout, compositeOuter.getParent().get());
    }

    @Test
    void getParent_compositeInner() {
        assertEquals(compositeOuter, compositeInner.getParent().get());
    }

    @Test
    void getParent_componentInComposite() {
        assertEquals(compositeInner, componentInComposite.getParent().get());
    }

    @Test
    void getChildren_layout() {
        ComponentTest.assertChildren(layout, compositeOuter);
    }

    @Test
    void getChildren_compositeOuter() {
        ComponentTest.assertChildren(compositeOuter, compositeInner);
    }

    @Test
    void getChildren_compositeInner() {
        ComponentTest.assertChildren(compositeInner, componentInComposite);
    }

}
