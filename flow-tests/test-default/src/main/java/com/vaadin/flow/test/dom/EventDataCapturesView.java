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
package com.vaadin.flow.test.dom;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.Route;

@Route("event-data-captures")
public class EventDataCapturesView extends Div {

    @JsDefinition
    public interface EventJs extends JsSnippets {
        @JsExpression("return element.getAttribute($0);")
        DomEventData<String> attribute(String name);

        @JsExpression("return event.button === $0;")
        DomEventFilter isButton(int button);
    }

    private static final EventJs JS = JsSnippets.of(EventJs.class);

    private int primaryCount;
    private int secondaryCount;
    private int matchingCount;
    private int selfCount;

    public EventDataCapturesView() {
        Div dataResult = new Div();
        dataResult.setId("dataResult");
        Div filterResult = new Div();
        filterResult.setId("filterResult");

        DomEventData<String> label = JS.attribute("data-label");
        NativeButton dataButton = new NativeButton("Report event data");
        dataButton.setId("dataButton");
        dataButton.getElement().setAttribute("data-label", "captured label");
        dataButton.getElement()
                .addEventListener("click",
                        event -> dataResult.setText(event.getEventData(label)))
                .addEventData(label);

        // Two listeners using the same declared filter with different
        // captures, to show that their filters stay apart. A right click
        // fires no click event, so the listeners use mousedown.
        NativeButton filterButton = new NativeButton("Filtered by capture");
        filterButton.setId("filterButton");
        filterButton.getElement().addEventListener("mousedown", event -> {
            primaryCount++;
            showCounts(filterResult);
        }).setFilterExpression(JS.isButton(0));
        filterButton.getElement().addEventListener("mousedown", event -> {
            secondaryCount++;
            showCounts(filterResult);
        }).setFilterExpression(JS.isButton(2));

        add(dataButton, filterButton, dataResult, filterResult);
        addBuiltInSnippets();
    }

    private void addBuiltInSnippets() {
        Div keyResult = new Div();
        keyResult.setId("keyResult");
        Input keyField = new Input();
        keyField.setId("keyField");
        keyField.getElement().addEventListener("keydown",
                event -> keyResult.setText((keyResult.getText() + " "
                        + event.getEventData().get("event.key").asString())
                        .strip()))
                .addEventDataPath("event.key")
                .setFilterExpression(DomEventFilter.isKey("Enter", "Escape"));

        // The match inside the shadow root proves that the search walks the
        // composed path, and the attribute of the outer element that the
        // search must not reach shows when it goes past the listener's element
        Div rowResult = new Div();
        rowResult.setId("rowResult");
        Div outer = new Div();
        outer.getElement().setAttribute("data-row", "outside");
        Div rows = new Div();
        Div row = new Div(new Span("Row label"));
        row.getElement().setAttribute("data-row", "light-row");
        row.getChildren().findFirst().orElseThrow().setId("rowLabel");
        Div shadowHost = new Div();
        Element shadowRow = new Element("div");
        shadowRow.setAttribute("id", "shadowRow");
        shadowRow.setAttribute("data-row", "shadow-row");
        shadowRow.setText("Row in shadow root");
        shadowHost.getElement().attachShadow().appendChild(shadowRow);
        shadowHost.setId("shadowRowHost");
        Div noRow = new Div("Not in a row");
        noRow.setId("noRow");
        rows.add(row, shadowHost, noRow);
        outer.add(rows);
        DomEventData<String> rowId = DomEventData.closestAttribute("[data-row]",
                "data-row");
        rows.getElement()
                .addEventListener("click",
                        event -> rowResult.setText(
                                String.valueOf(event.getEventData(rowId))))
                .addEventData(rowId);

        Div targetResult = new Div();
        targetResult.setId("targetResult");
        Div matching = new Div();
        matching.setId("matching");
        NativeButton remove = new NativeButton();
        remove.addClassName("remove");
        Span removeLabel = new Span("Remove");
        removeLabel.setId("removeLabel");
        remove.add(removeLabel);
        Span other = new Span("Other");
        other.setId("other");
        matching.add(remove, other);
        matching.getElement().addEventListener("click", event -> {
            matchingCount++;
            showTargetCounts(targetResult);
        }).setFilterExpression(DomEventFilter.isTargetMatching(".remove"));

        Div self = new Div();
        self.setId("self");
        Element selfShadowChild = new Element("span");
        selfShadowChild.setAttribute("id", "selfShadowChild");
        selfShadowChild.setText("Child in shadow root");
        self.getElement().attachShadow().appendChild(selfShadowChild);
        self.getElement().addEventListener("click", event -> {
            selfCount++;
            showTargetCounts(targetResult);
        }).setFilterExpression(DomEventFilter.isTargetSelf());

        add(keyField, keyResult, outer, rowResult, matching, self,
                targetResult);
    }

    private void showTargetCounts(Div targetResult) {
        targetResult
                .setText("matching=" + matchingCount + " self=" + selfCount);
    }

    private void showCounts(Div filterResult) {
        filterResult.setText(
                "primary=" + primaryCount + " secondary=" + secondaryCount);
    }
}
