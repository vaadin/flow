/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.webcomponent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.internal.JacksonUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebComponentBindingTest {

    private MyComponent component;
    private WebComponentBinding binding;

    @BeforeEach
    void setUp() {
        component = new MyComponent();
        binding = new WebComponentBinding<>(component);
        PropertyConfigurationImpl<MyComponent, Integer> integerProperty = new PropertyConfigurationImpl<>(
                MyComponent.class, "int", Integer.class, 0);
        integerProperty.onChange(MyComponent::setInt);
        PropertyConfigurationImpl<MyComponent, ObjectNode> jsonProperty = new PropertyConfigurationImpl<>(
                MyComponent.class, "json", ObjectNode.class, null);
        jsonProperty.onChange(MyComponent::setJson);
        binding.bindProperty(integerProperty, false);
        binding.bindProperty(jsonProperty, false);
    }

    @Test
    void getComponent() {
        assertEquals(component, binding.getComponent());
    }

    @Test
    void getPropertyType() {
        assertEquals(Integer.class, binding.getPropertyType("int"));
        assertEquals(ObjectNode.class, binding.getPropertyType("json"));

        assertNull(binding.getPropertyType("not-a-property"));
    }

    @Test
    void hasProperty() {
        assertTrue(binding.hasProperty("int"));
        assertTrue(binding.hasProperty("json"));

        assertFalse(binding.hasProperty("not-a-property"));
    }

    @Test
    void updateValue() {
        binding.updateProperty("int", 5);
        assertEquals(5, component.integer);

        ObjectNode obj = JacksonUtils.createObjectNode();
        obj.put("String", "Value");

        binding.updateProperty("json", obj);
        assertEquals("{\"String\":\"Value\"}", component.jsonValue.toString());
    }

    @Test
    void updateValueJackson() {
        binding.updateProperty("int", 5);
        assertEquals(5, component.integer);

        ObjectNode obj = JacksonUtils.createObjectNode();
        obj.put("String", "Value");

        binding.updateProperty("json", obj);
        assertEquals("{\"String\":\"Value\"}", component.jsonValue.toString());
    }

    @Tag("tag")
    private static class MyComponent extends Component {
        int integer;
        JsonNode jsonValue;

        public void setInt(int v) {
            integer = v;
        }

        public void setJson(JsonNode v) {
            jsonValue = v;
        }
    }
}
