/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.viteapp.views.empty;

import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.dependency.NpmPackage;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.ui.dependencies.ThemableTextField;

@Route("")
@JsModule("./jsonloader.js")
@JsModule("@vaadin/test-package-outside-npm/index.js")
@JsModule("@vaadin/test-package2-outside-npm/index.js")
@JsModule("./importdir.js")
@JsModule("./bad.ts")
@JsModule("./testfile.css.js")
@JsModule("./toplevelawait-main.js")
@NpmPackage(value = "@vaadin/vaadin-usage-statistics", version = "2.1.3")
@JsModule("./usage-statistics.js")
@CssImport(value = "./cssimport-textfield.css", themeFor = "faux-text-field")
@CssImport(value = "./cssimport.css")
public class MainView extends Div {

    public static final String LOAD_AND_SHOW_JSON = "loadAndShowJson";
    public static final String JSON_CONTAINER = "jsonContainer";
    public static final String PLANT = "plant";
    public static final String OUTSIDE = "outsideButton";
    public static final String OUTSIDE_RESULT = "outsideResult";

    @JsDefinition
    public interface MainJs extends JsInvokers {

        @JsExpression("const json = window.loadJson(json => $0.innerText=json);")
        void loadAndShowJson(Element container);

        @JsExpression(OUTSIDE_RESULT
                + ".innerText = window.packageOutsideNpm() + ' - ' + window.package2OutsideNpm();")
        void showOutsideResult();
    }

    public MainView() {
        Image img = new Image("themes/vite-basics/images/plant.png",
                "placeholder plant");
        img.setId(PLANT);
        img.setWidth("200px");
        add(img);

        add(new H2("This place intentionally left empty"));
        add(new Paragraph("It’s a place where you can grow your own UI 🤗"));

        NativeButton button = new NativeButton("Show/hide plant", e -> {
            img.setVisible(!img.isVisible());
        });
        add(button);

        Div jsonContainer = new Div();
        jsonContainer.setId(JSON_CONTAINER);
        NativeButton loadAndShowJson = new NativeButton("Load and show JSON",
                e -> {
                    getElement().executeJs(MainJs.class)
                            .loadAndShowJson(jsonContainer.getElement());
                });
        loadAndShowJson.setId(LOAD_AND_SHOW_JSON);
        add(button, loadAndShowJson, jsonContainer);
        setSizeFull();
        getStyle().set("text-align", "center");

        NativeButton checkOutsideJs = new NativeButton("Check outside JS",
                e -> {
                    getElement().executeJs(MainJs.class).showOutsideResult();
                });
        checkOutsideJs.setId(OUTSIDE);
        add(checkOutsideJs);
        Paragraph outsideStatus = new Paragraph();
        outsideStatus.setId(OUTSIDE_RESULT);
        add(outsideStatus);

        ThemableTextField textField = new ThemableTextField();
        textField.setId("themedfield");
        add(textField);
    }

}
