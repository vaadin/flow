/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.trigger.internal;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.dom.Element;

/**
 * Minimal {@link Component} subclass with an explicit tag, for tests that need
 * a server-side component but no behaviour. {@code @Tag} can't be set
 * dynamically, so this class takes the tag as a constructor argument and builds
 * its root element directly.
 */
class TagComponent extends Component {

    TagComponent(String tag) {
        super(new Element(tag));
    }
}
