/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.frontend;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.todo.DecoratorElement;

/**
 * Uses an add-on element whose TypeScript source relies on experimental
 * decorators, so that the dev bundle build has to transpile it.
 */
@Route("com.vaadin.flow.frontend.AddonDecoratorView")
public class AddonDecoratorView extends Div {

    public AddonDecoratorView() {
        add(new DecoratorElement());
    }
}
