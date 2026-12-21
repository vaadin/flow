/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.webcomponent;

import tools.jackson.databind.node.BaseJsonNode;

import com.vaadin.flow.component.WebComponentExporter;
import com.vaadin.flow.component.webcomponent.PropertyConfiguration;
import com.vaadin.flow.component.webcomponent.WebComponent;
import com.vaadin.flow.internal.JacksonUtils;

public class PropertyUpdateExporter
        extends WebComponentExporter<PropertyUpdateComponent> {

    private PropertyConfiguration<PropertyUpdateComponent, Integer> property;
    private PropertyConfiguration<PropertyUpdateComponent, BaseJsonNode> jsonProperty;

    public PropertyUpdateExporter() {
        super("property-update");

        property = addProperty("clicks", 0);
        jsonProperty = addProperty("clicksJson", JacksonUtils.nullNode());
    }

    @Override
    public void configureInstance(
            WebComponent<PropertyUpdateComponent> webComponent,
            PropertyUpdateComponent component) {
        component.addListener(number -> {
            webComponent.setProperty(property, number);
            webComponent.setProperty(jsonProperty, component.getNumberJson());
        });
    }
}
