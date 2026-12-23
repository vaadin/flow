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
package com.vaadin.flow.component.html;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.browserless.ViewPackages;
import com.vaadin.flow.component.UI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ViewPackages
class ImageTesterTest extends AbstractHtmlTesterTest {

    private Image image;
    private List<Boolean> clicksFromClient;

    @BeforeEach
    void init() {
        image = new Image("logo.png", "Logo");
        clicksFromClient = new ArrayList<>();
        image.addClickListener(
                event -> clicksFromClient.add(event.isFromClient()));
        UI.getCurrent().add(image);
    }

    @Test
    void click_firesFromClientClick() {
        // Resolved through the @Tests lookup, like in an application's test
        ImageTester tester = test(image);

        tester.click();

        assertEquals(List.of(true), clicksFromClient);
    }

    @Test
    void click_hidden_throws() {
        image.setVisible(false);
        ImageTester tester = new ImageTester(image);

        assertThrows(IllegalStateException.class, tester::click);
        assertEquals(List.of(), clicksFromClient);
    }

    @Test
    void locator_findsAndClicksComponent() {
        image.setId("logo");

        new ImageLocator().withId("logo").click();

        assertEquals(List.of(true), clicksFromClient);
    }
}
