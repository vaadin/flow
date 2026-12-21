/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.viteapp.views.template;

import org.vaadin.example.addon.AddonLitComponent;
import org.vaadin.example.addon.AddonLitDecoratorComponent;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;

@Route(TemplateView.ROUTE)
public class TemplateView extends Div {

    public static final String ROUTE = "template";

    public TemplateView() {
        LitComponent litComponent = new LitComponent();
        add(litComponent);

        PolymerComponent polymerComponent = new PolymerComponent();
        add(polymerComponent);

        AddonLitComponent addonLitComponent = new AddonLitComponent();
        add(addonLitComponent);

        AddonLitDecoratorComponent addonLitDecoratorComponent = new AddonLitDecoratorComponent();
        add(addonLitDecoratorComponent);

        Input setLabelInput = new Input();
        add(setLabelInput);

        NativeButton setLabelButton = new NativeButton("Set labels");
        setLabelButton.addClickListener(e -> {
            String newLabel = setLabelInput.getValue();
            litComponent.setLabel(newLabel);
            polymerComponent.setLabel(newLabel);
            addonLitComponent.setLabel(newLabel);
            addonLitDecoratorComponent.setLabel(newLabel);
        });
        add(setLabelButton);

        // Add component by reflection to excercise fallback chunk
        try {
            Class<?> clazz = Class.forName(
                    "com.vaadin.viteapp.views.template.ReflectivelyReferencedComponent");
            add((Component) clazz.getDeclaredConstructor().newInstance());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
