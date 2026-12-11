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

import com.vaadin.flow.testutil.ChromeBrowserTest;
import com.vaadin.testbench.TestBenchElement;

/**
 * The frontend folder of this project is a symbolic link to a folder at a
 * different depth, so relative paths resolved from its target point outside the
 * project. The production build must still succeed.
 */
public class SymlinkedFrontendIT extends ChromeBrowserTest {

    @Test
    public void applicationBuiltFromSymlinkedFrontendFolderStarts() {
        getDriver().get(getRootURL());
        waitForDevServer();
        TestBenchElement testForm = $("test-form").first();
        Assert.assertEquals("foo", testForm.getText());
    }

}
