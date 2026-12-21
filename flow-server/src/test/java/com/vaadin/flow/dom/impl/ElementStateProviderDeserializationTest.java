/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.dom.impl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasComponents;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.dom.Element;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Muammer Yucel
 * @since 2.2.
 * @see https://github.com/vaadin/flow/issues/7190
 */
class ElementStateProviderDeserializationTest {

    @Test
    void shouldRemoveChildComponentFromDeserializedParent() throws Exception {

        TestParentComponent parent = (TestParentComponent) deserialize(
                serialize(new TestParentComponent(new TestChildComponent())));

        Component child = parent.getChildren().findFirst()
                .orElseThrow(IllegalStateException::new);

        parent.remove(child);

        assertEquals(0, parent.getChildren().count(),
                "Child component should have been removed.");
    }

    private byte[] serialize(Object object) throws IOException {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(object);
            oos.flush();
            return baos.toByteArray();
        }
    }

    private Object deserialize(byte[] bytes)
            throws IOException, ClassNotFoundException {
        try (ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
                ObjectInputStream ois = new ObjectInputStream(bais)) {
            return ois.readObject();
        }
    }

    private static class TestParentComponent extends Component
            implements HasComponents {

        private static final long serialVersionUID = 1L;

        public TestParentComponent(Component... components) {
            super(new Element(Tag.DIV));
            add(components);
        }
    }

    private static class TestChildComponent extends Component {

        private static final long serialVersionUID = 1L;

        public TestChildComponent() {
            super(new Element(Tag.DIV));
        }
    }
}
