/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.test.whitelist;

import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.polymertemplate.Id;
import com.vaadin.flow.component.polymertemplate.PolymerTemplate;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.templatemodel.TemplateModel;

@Route("")
@Tag("simple-view")
@JsModule("./simple-view.js")
public class SimpleView extends PolymerTemplate<SimpleView.SimpleModel> {
    public interface SimpleModel extends TemplateModel {

    }

    public static final String CLICKED_MESSAGE = "Button clicked";

    @Id("button")
    NativeButton button;

    @Id("log")
    Input log;

    public SimpleView() {
        button.addClickListener(event -> log.setValue(CLICKED_MESSAGE));
    }

}
