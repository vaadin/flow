/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

@DomEvent(value = "dom-event", allowInert = true)
public class MappedToDomEventWithAllowInert extends ComponentEvent<Component> {

    public MappedToDomEventWithAllowInert(Component source,
            boolean fromClient) {
        super(source, fromClient);
    }

}
