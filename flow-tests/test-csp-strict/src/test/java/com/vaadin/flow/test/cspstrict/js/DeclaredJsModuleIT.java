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
package com.vaadin.flow.test.cspstrict.js;

import org.junit.jupiter.api.Assertions;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;

import com.vaadin.flow.component.html.testbench.NativeButtonElement;
import com.vaadin.flow.test.cspstrict.AbstractCspStrictIT;
import com.vaadin.testbench.BrowserTest;

public class DeclaredJsModuleIT extends AbstractCspStrictIT {

    @Override
    protected String getTestPath() {
        return "/declared-js-module";
    }

    @BrowserTest
    public void callOfAModule_runsBeforeTheCallThatFollowsWhenTheViewIsShown() {
        open();

        waitUntil(driver -> "connected on attach"
                .equals(executeScript("return document.body.dataset.status")));
        assertNoCspViolations();
    }

    @BrowserTest
    public void callOfAModule_runsBeforeTheCallThatFollowsLater() {
        open();

        $(NativeButtonElement.class).id("connect").click();

        waitUntil(ExpectedConditions.attributeToBe(By.id("later"),
                "data-status", "connected later"));
        assertNoCspViolations();
    }

    @BrowserTest
    public void initializerCallingAModule_runsBeforeTheCallsOfItsElement() {
        open();

        $(NativeButtonElement.class).id("connect-initializer").click();

        waitUntil(ExpectedConditions.attributeToBe(By.id("initialized"),
                "data-status", "connected by initializer"));
        assertNoCspViolations();
    }

    @BrowserTest
    public void callOfAnUnregisteredModule_loadsItOnceAndWarns() {
        open();
        executeScript("window.unregisteredWarnings = [];"
                + " const warn = console.warn;"
                + " console.warn = (...args) => {"
                + " window.unregisteredWarnings.push(args.join(' '));"
                + " warn(...args); };");
        NativeButtonElement connect = $(NativeButtonElement.class)
                .id("connect-unregistered");

        // The call loads the module, so the call after it runs first and
        // finds no connector yet
        connect.click();
        waitUntil(ExpectedConditions.attributeToBe(By.id("unregistered"),
                "data-status", "initialized"));

        // The module loaded by the first call is used without waiting
        connect.click();
        waitUntil(ExpectedConditions.attributeToBe(By.id("unregistered"),
                "data-status", "connected"));

        Assertions.assertEquals(1L, executeScript(
                "return window.unregisteredWarnings.filter((message) =>"
                        + " message.includes('js-definition-unregistered-connector.js')).length"));
        assertNoCspViolations();
    }
}
