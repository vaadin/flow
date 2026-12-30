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
package com.vaadin.flow.test.csp;

import java.util.function.Predicate;

import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebElement;

import com.vaadin.flow.test.AbstractDefaultIT;
import com.vaadin.flow.test.TestFor;
import com.vaadin.testbench.BrowserTest;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@TestFor(BrowserReportView.class)
public class BrowserReportIT extends AbstractDefaultIT {

    @BrowserTest
    public void imageFromOtherOrigin_violationLoggedWithoutQuery() {
        open();
        assumeReportOnly();
        String src = findElement(By.id("image")).getAttribute("src");
        String withoutQuery = src.substring(0, src.indexOf('?'));

        waitForLog(log -> log.contains("\"img-src\"")
                && log.contains("\"" + withoutQuery + "\"")
                && !log.contains("token"));
    }

    @BrowserTest
    public void inlineEventHandler_violationLoggedWithCode() {
        open();
        assumeReportOnly();
        WebElement handler = findElement(By.id("handler"));
        String code = handler.getAttribute("onclick");

        // The browser compiles the handler, and reports it, when it runs
        handler.click();

        waitForLog(log -> log.contains("\"script-src-attr\"")
                && log.contains("It begins with \"" + code + "\""));
    }

    private void assumeReportOnly() {
        assumeTrue("report-only".equals(findElement(By.id("policy")).getText()),
                "The policy is report-only only in development mode with "
                        + "the warn or strict setting");
    }

    // The violation reaches the server in a round trip of its own
    private void waitForLog(Predicate<String> expected) {
        try {
            waitUntil(driver -> {
                findElement(By.id("show-log")).click();
                return expected.test(findElement(By.id("log")).getText());
            });
        } catch (TimeoutException e) {
            fail("The server log does not have the expected violation: "
                    + findElement(By.id("log")).getText());
        }
    }
}
