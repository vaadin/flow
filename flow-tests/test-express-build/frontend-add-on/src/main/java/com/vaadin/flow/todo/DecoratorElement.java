/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.todo;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.dependency.JsModule;

/**
 * An add-on element whose frontend source is TypeScript using experimental
 * decorators, which the bundle build has to transpile.
 */
@Tag(DecoratorElement.TAG)
@JsModule("./DecoratorElement.ts")
public class DecoratorElement extends Component {

    public static final String TAG = "decorator-element";
}
