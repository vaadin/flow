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

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PropertyConfigurationImplTest {

    PropertyConfigurationImpl<MyComponent, Integer> intPropertyConf;

    @BeforeEach
    void init() {
        intPropertyConf = new PropertyConfigurationImpl<>(MyComponent.class,
                "int", Integer.class, 1);
    }

    @Test
    void onChange() {
        intPropertyConf.onChange(MyComponent::setInt);

        MyComponent myComponent = new MyComponent();

        intPropertyConf.getOnChangeHandler().accept(myComponent, 5);

        assertEquals(5, myComponent.value,
                "onChangeHandler should have been set and value " + "updated");
    }

    @Test
    void onChange_throwsIfCalledTwice() {
        assertThrows(IllegalStateException.class, () -> {
            intPropertyConf.onChange(MyComponent::setInt);
            intPropertyConf.onChange(MyComponent::setInt);
        });
    }

    @Test
    void readOnly() {
        intPropertyConf.readOnly();

        PropertyData<Integer> data = intPropertyConf.getPropertyData();

        // verify default value for completeness
        assertEquals(1, (int) data.getDefaultValue(), "default value is 1");

        assertTrue(data.isReadOnly(),
                "read-only flag should have been set to true");
    }

    @Tag("for-reasons")
    private static final class MyComponent extends Component {
        private int value;

        public void setInt(int newValue) {
            this.value = newValue;
        }
    }
}
