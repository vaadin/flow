/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package org.vaadin.example.addon;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.dependency.JsModule;

@Tag(AddonLitDecoratorComponent.TAG)
@JsModule("./AddonLitDecoratorComponent.ts")
public class AddonLitDecoratorComponent extends Component {

    public static final String TAG = "addon-lit-decorator-component";

    /**
     * Updates the Lit reactive {@code label} property. The value round-trips
     * through Lit's reactive accessor, so the rendered text only changes when
     * the decorator-defined property works.
     */
    public void setLabel(String value) {
        getElement().setProperty("label", value);
    }
}
