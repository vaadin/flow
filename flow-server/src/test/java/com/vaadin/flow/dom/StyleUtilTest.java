/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.dom;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StyleUtilTest {
    private static final Map<String, String> stylepPropertyToAttribute = new java.util.HashMap<>();
    static {
        stylepPropertyToAttribute.put("width", "width");
        stylepPropertyToAttribute.put("borderRadius", "border-radius");
        stylepPropertyToAttribute.put("webkitBorderRadius",
                "-webkit-border-radius");
        stylepPropertyToAttribute.put("mozBorderRadius", "-moz-border-radius");
        stylepPropertyToAttribute.put("msUserSelect", "-ms-user-select");
        stylepPropertyToAttribute.put("oUserSelect", "-o-user-select");
    }

    @Test
    void attributeToProperty() {
        stylepPropertyToAttribute.entrySet().forEach((entry) -> {
            String property = entry.getKey();
            String attribute = entry.getValue();
            assertEquals(property,
                    StyleUtil.styleAttributeToProperty(attribute));

        });
    }

    @Test
    void propertyToAttribute() {
        stylepPropertyToAttribute.entrySet().forEach((entry) -> {
            String property = entry.getKey();
            String attribute = entry.getValue();
            assertEquals(attribute,
                    StyleUtil.stylePropertyToAttribute(property));

        });
    }

}
