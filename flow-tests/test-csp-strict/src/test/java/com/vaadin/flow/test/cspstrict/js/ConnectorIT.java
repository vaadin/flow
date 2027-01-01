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

public class ConnectorIT extends AbstractCspStrictIT {

    @Override
    protected String getTestPath() {
        return "/connector";
    }

    @BrowserTest
    public void connector_createdBeforeTheCallsOfTheSameRoundTrip() {
        open();

        waitUntil(ExpectedConditions.textToBe(By.id("status"),
                "created by the connector"));
        $(NativeButtonElement.class).id("run").click();
        waitUntil(ExpectedConditions.textToBe(By.id("status"),
                "clicked by the connector"));
        Assertions.assertEquals("1",
                findElement(By.id("status")).getDomAttribute("data-created"));
        assertNoCspViolations();
    }

    @BrowserTest
    public void initializedAgain_keepsTheFirstConnector() {
        open();
        waitUntil(ExpectedConditions.textToBe(By.id("status"),
                "created by the connector"));

        $(NativeButtonElement.class).id("duplicate").click();

        // The calls of the second implementation run on what the property
        // holds, which is still the first connector
        waitUntil(ExpectedConditions.textToBe(By.id("status"),
                "duplicate by the connector"));
        Assertions.assertEquals("1",
                findElement(By.id("status")).getDomAttribute("data-created"),
                "the browser should refuse a second connector of the same name");
        assertNoCspViolations();
    }

    @BrowserTest
    public void reattached_newDomNodeGetsItsOwnConnector() {
        open();
        waitUntil(ExpectedConditions.textToBe(By.id("status"),
                "created by the connector"));

        $(NativeButtonElement.class).id("detach").click();
        waitUntil(ExpectedConditions.numberOfElementsToBe(By.id("status"), 0));
        $(NativeButtonElement.class).id("attach").click();
        waitUntil(ExpectedConditions.numberOfElementsToBe(By.id("status"), 1));
        $(NativeButtonElement.class).id("run").click();

        waitUntil(ExpectedConditions.textToBe(By.id("status"),
                "clicked by the connector"));
        Assertions.assertEquals("1",
                findElement(By.id("status")).getDomAttribute("data-created"),
                "the new DOM node should get one connector of its own");
        assertNoCspViolations();
    }
}
