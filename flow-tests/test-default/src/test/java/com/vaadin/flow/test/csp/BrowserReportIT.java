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

import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;

import com.vaadin.flow.test.AbstractDefaultIT;
import com.vaadin.flow.test.TestFor;
import com.vaadin.testbench.BrowserTest;

import static org.junit.jupiter.api.Assertions.fail;

@TestFor(BrowserReportView.class)
public class BrowserReportIT extends AbstractDefaultIT {

    @BrowserTest
    public void imageFromOtherOrigin_violationLoggedOnServer() {
        open();
        String src = findElement(By.id("image")).getAttribute("src");

        // The violation reaches the server in a round trip of its own
        try {
            waitUntil(driver -> {
                findElement(By.id("show-log")).click();
                String log = findElement(By.id("log")).getText();
                return log.contains("\"img-src\"") && log.contains(src);
            });
        } catch (TimeoutException e) {
            fail("Expected the server log to name img-src and " + src
                    + ", but it was: " + findElement(By.id("log")).getText());
        }
    }
}
