/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.tailwindcsstest;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Main;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.Route;

@Route("com.vaadin.flow.tailwindcsstest.TailwindCssView")
public class TailwindCssView extends Div {

    public TailwindCssView() {
        addClassNames("font-sans", "box-border", "w-full", "h-full", "flex",
                "flex-col", "items-center", "justify-center", "p-8",
                "bg-gray-100", "text-center");

        var main = new Main();
        main.addClassNames("p-4", "px-6", "bg-white", "rounded-lg",
                "shadow-lg");

        var h1 = new H1();
        h1.add("Tailwind CSS does");

        var notSpanBuiltin = new Span(" not");
        notSpanBuiltin.addClassName("hidden");

        h1.add(notSpanBuiltin);
        h1.add(" work!");

        main.add(h1);

        // Test custom @theme directive
        var customThemeDiv = new Div();
        customThemeDiv.setText("Custom Theme Colors");
        customThemeDiv.addClassName("text-my-theme");
        customThemeDiv.setId("custom-theme-red");

        var customBlueDiv = new Div();
        customBlueDiv.setText("Custom Blue");
        customBlueDiv.addClassName("text-custom-blue");
        customBlueDiv.setId("custom-theme-blue");

        main.add(customThemeDiv, customBlueDiv);

        add(main);
    }
}
