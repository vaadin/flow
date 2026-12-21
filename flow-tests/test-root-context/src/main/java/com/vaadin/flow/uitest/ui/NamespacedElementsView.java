/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.NamespacedElementsView", layout = ViewTestLayout.class)
public class NamespacedElementsView extends AbstractDivView {

    @Override
    protected void onShow() {

        add(new Paragraph(
                "Testing svg and math elements (that needs to be instantiated with custom NS)"));

        var svg = new Element("svg");

        var rect = new Element("rect").setAttribute("x", "0")
                .setAttribute("y", "0").setAttribute("width", "100")
                .setAttribute("height", "100");
        var circle = new Element("circle").setAttribute("cx", "50")
                .setAttribute("cy", "50").setAttribute("r", "40")
                .setAttribute("fill", "white");
        svg.appendChild(rect, circle);

        /*
         * <math> <mfrac> <mn>1</mn> <mn>3</mn> </mfrac> </math>
         */
        var math = new Element("math");
        var mfrac = new Element("mfrac");
        math.appendChild(mfrac);
        var mn1 = new Element("mn");
        mn1.setText("1");
        var mn3 = new Element("mn");
        mn3.setText("3");
        mfrac.appendChild(mn1, mn3);

        getElement().appendChild(svg, math);

    }

}
