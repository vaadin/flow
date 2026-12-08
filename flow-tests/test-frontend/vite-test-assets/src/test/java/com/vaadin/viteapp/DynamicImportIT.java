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
package com.vaadin.viteapp;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.By;

import com.vaadin.flow.testutil.ChromeBrowserTest;
import com.vaadin.viteapp.views.dynamicimport.DynamicImportView;

public class DynamicImportIT extends ChromeBrowserTest {

    @Test
    public void dynamicImportOfAddonFile_moduleRuns() {
        getDriver().get(getRootURL() + "/" + DynamicImportView.ROUTE);
        waitForDevServer();

        waitForElementPresent(By.id(DynamicImportView.LOADED_ID));
        // Loaded as a file of its own rather than bundled with the app
        Assert.assertEquals(Boolean.TRUE,
                executeScript("return performance.getEntriesByType('resource')"
                        + ".some((entry) => entry.name.includes('addon-module'))"));
    }
}
