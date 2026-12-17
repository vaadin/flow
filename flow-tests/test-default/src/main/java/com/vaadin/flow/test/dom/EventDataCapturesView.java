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
import com.vaadin.flow.dom.DomEvent;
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
        Div buttonResult = new Div();
        buttonResult.setId("buttonResult");
        NativeButton builtInButton = new NativeButton(
                "Built-in button filters");
        builtInButton.setId("builtInButton");
        builtInButton.getElement()
                .addEventListener("mousedown",
                        event -> append(buttonResult, "primary"))
                .setFilterExpression(DomEventFilter.isPrimaryButton());
        builtInButton.getElement()
                .addEventListener("mousedown",
                        event -> append(buttonResult, "secondary"))
                .setFilterExpression(DomEventFilter.isButton(2));
        add(builtInButton, buttonResult);

        Div keyResult = new Div();
        keyResult.setId("keyResult");
        // The key "a" has the code "KeyA", so a key filter that read the code
        // would drop it
        Input keyField = new Input();
        keyField.setId("keyField");
        keyField.getElement()
                .addEventListener("keydown",
                        event -> append(keyResult,
                                "key:" + event.getEventData().get("event.key")
                                        .asString()))
                .addEventDataPath("event.key")
                .setFilterExpression(DomEventFilter.isKey("Enter", "a"));
        keyField.getElement()
                .addEventListener("keydown",
                        event -> append(keyResult,
                                "code:" + event.getEventData().get("event.code")
                                        .asString()))
                .addEventDataPath("event.code")
                .setFilterExpression(DomEventFilter.isCode("KeyB", "Digit1"));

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
        // A .remove ancestor above the listener's element must not make every
        // click inside it pass
        Div matchingOuter = new Div(matching);
        matchingOuter.addClassName("remove");
        // The results name the target that passed, so a filter that passes a
        // wrong event never shows the expected text, not even for a moment
        matching.getElement()
                .addEventListener("click",
                        event -> appendTarget(targetResult, "matching", event))
                .addEventDataPath("event.target.id").setFilterExpression(
                        DomEventFilter.isTargetMatching(".remove"));

        Div self = new Div();
        self.setId("self");
        Element selfShadowChild = new Element("span");
        selfShadowChild.setAttribute("id", "selfShadowChild");
        selfShadowChild.setText("Child in shadow root");
        self.getElement().attachShadow().appendChild(selfShadowChild);
        self.getElement()
                .addEventListener("click",
                        event -> appendTarget(targetResult, "self", event))
                .addEventDataPath("event.target.id")
                .setFilterExpression(DomEventFilter.isTargetSelf());

        Div fieldResult = new Div();
        fieldResult.setId("fieldResult");
        Div fields = new Div();
        fields.setId("fields");
        Input input = new Input();
        input.setId("fieldInput");
        Div editable = new Div("Editable");
        editable.setId("fieldEditable");
        editable.getElement().setAttribute("contenteditable", "true");
        Div fieldShadowHost = new Div();
        fieldShadowHost.setId("fieldShadowHost");
        fieldShadowHost.getElement().attachShadow()
                .appendChild(new Element("input"));
        Span notAField = new Span("Not a field");
        notAField.setId("notAField");
        fields.add(input, editable, fieldShadowHost, notAField);
        fields.getElement()
                .addEventListener("keydown",
                        event -> appendTarget(fieldResult, "outside", event))
                .addEventDataPath("event.target.id")
                .setFilterExpression(DomEventFilter.isOutsideEditableField());

        Div pasteResult = new Div();
        pasteResult.setId("pasteResult");
        Div pasteTarget = new Div("Paste here");
        pasteTarget.setId("pasteTarget");
        DomEventData<String> plain = DomEventData.clipboardData("text/plain");
        DomEventData<String> html = DomEventData.clipboardData("text/html");
        pasteTarget.getElement()
                .addEventListener("paste",
                        event -> pasteResult.setText(event.getEventData(plain)
                                + "|" + event.getEventData(html)))
                .addEventData(plain).addEventData(html);

        add(keyField, keyResult, outer, rowResult, matchingOuter, self,
                targetResult, fields, fieldResult, pasteTarget, pasteResult);
    }

    private void appendTarget(Div result, String listener, DomEvent event) {
        append(result, listener + ":"
                + event.getEventData().get("event.target.id").asString());
    }

    private void append(Div result, String text) {
        result.setText((result.getText() + " " + text).strip());
    }

    private void showCounts(Div filterResult) {
        filterResult.setText(
                "primary=" + primaryCount + " secondary=" + secondaryCount);
    }
}
