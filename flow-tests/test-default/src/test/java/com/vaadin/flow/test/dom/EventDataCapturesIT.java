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

import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;

import com.vaadin.flow.component.html.testbench.DivElement;
import com.vaadin.flow.component.html.testbench.SpanElement;
import com.vaadin.flow.test.AbstractDefaultIT;
import com.vaadin.flow.test.TestFor;
import com.vaadin.testbench.BrowserTest;

@TestFor(EventDataCapturesView.class)
public class EventDataCapturesIT extends AbstractDefaultIT {

    @BrowserTest
    public void declaredEventDataIsReadThroughTheSnippet() {
        open();

        findElement(By.id("dataButton")).click();

        waitUntil(driver -> "captured label"
                .equals(findElement(By.id("dataResult")).getText()));
    }

    @BrowserTest
    public void declaredFilterOnlyMatchesItsOwnListener() {
        open();
        WebElement button = findElement(By.id("filterButton"));

        // Only the listener whose capture matches the button fires. Actions
        // fire mousedown, unlike click(), which only fires a click event
        new Actions(getDriver()).click(button).perform();
        waitUntil(driver -> "primary=1 secondary=0"
                .equals(findElement(By.id("filterResult")).getText()));

        new Actions(getDriver()).contextClick(button).perform();
        waitUntil(driver -> "primary=1 secondary=1"
                .equals(findElement(By.id("filterResult")).getText()));
    }

    @BrowserTest
    public void builtInKeyAndCodeFiltersPassEachGivenValue() {
        open();

        findElement(By.id("keyField")).sendKeys("a", Keys.ENTER, "b", "c", "1");

        waitUntil(driver -> "key:a key:Enter code:KeyB code:Digit1"
                .equals(findElement(By.id("keyResult")).getText()));
    }

    @BrowserTest
    public void builtInClosestAttributeSearchesUpToTheListenersElement() {
        open();

        findElement(By.id("rowLabel")).click();
        waitUntil(driver -> "light-row"
                .equals(findElement(By.id("rowResult")).getText()));

        $(DivElement.class).id("shadowRowHost").$(DivElement.class)
                .id("shadowRow").click();
        waitUntil(driver -> "shadow-row"
                .equals(findElement(By.id("rowResult")).getText()));

        findElement(By.id("noRow")).click();
        waitUntil(driver -> "null"
                .equals(findElement(By.id("rowResult")).getText()));
    }

    @BrowserTest
    public void builtInTargetFiltersPassOnlyMatchingTargets() {
        open();

        // Neither passes: the only .remove around it is outside the listener's
        // element, and a child in the shadow root is not the element itself
        // even though the event is retargeted to it
        findElement(By.id("other")).click();
        $(DivElement.class).id("self").$(SpanElement.class)
                .id("selfShadowChild").click();
        // An ancestor of the target matches
        findElement(By.id("removeLabel")).click();
        waitUntil(driver -> "matching:removeLabel"
                .equals(findElement(By.id("targetResult")).getText()));

        executeScript("arguments[0].click()", findElement(By.id("self")));
        waitUntil(driver -> "matching:removeLabel self:self"
                .equals(findElement(By.id("targetResult")).getText()));
    }

    @BrowserTest
    public void builtInOutsideEditableFieldFilterSkipsFields() {
        open();
        String keydown = """
                arguments[0].dispatchEvent(new KeyboardEvent('keydown',
                        {key: 'x', bubbles: true, composed: true}));""";

        executeScript(keydown, findElement(By.id("fieldInput")));
        executeScript(keydown, findElement(By.id("fieldEditable")));
        executeScript(keydown,
                $(DivElement.class).id("fieldShadowHost").$("input").first());
        executeScript(keydown, findElement(By.id("notAField")));

        waitUntil(driver -> "outside:notAField"
                .equals(findElement(By.id("fieldResult")).getText()));
    }

    @BrowserTest
    public void builtInClipboardDataSendsTheRequestedType() {
        open();

        executeScript("""
                const data = new DataTransfer();
                data.setData('text/plain', 'pasted text');
                arguments[0].dispatchEvent(new ClipboardEvent('paste',
                        {clipboardData: data, bubbles: true}));""",
                findElement(By.id("pasteTarget")));

        waitUntil(driver -> "pasted text|null"
                .equals(findElement(By.id("pasteResult")).getText()));
    }

    @BrowserTest
    public void builtInButtonFiltersPassOnlyTheirButton() {
        open();
        WebElement button = findElement(By.id("builtInButton"));

        new Actions(getDriver()).click(button).perform();
        waitUntil(driver -> "primary"
                .equals(findElement(By.id("buttonResult")).getText()));

        new Actions(getDriver()).contextClick(button).perform();
        waitUntil(driver -> "primary secondary"
                .equals(findElement(By.id("buttonResult")).getText()));
    }
}
