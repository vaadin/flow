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

import org.junit.jupiter.api.Test;

import com.vaadin.browserless.ViewPackages;
import com.vaadin.flow.component.UI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ViewPackages
class HtmlComponentTesterTest extends AbstractHtmlTesterTest {

    @Test
    void getTitle_returnsTitle() {
        Image image = new Image("logo.png", "Logo");
        image.setTitle("Vaadin logo");
        UI.getCurrent().add(image);

        assertEquals("Vaadin logo",
                new HtmlComponentTester<>(image).getTitle());
    }

    @Test
    void getTitle_noTitle_throws() {
        Image image = new Image("logo.png", "Logo");
        UI.getCurrent().add(image);
        HtmlComponentTester<Image> tester = new HtmlComponentTester<>(image);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class, tester::getTitle);
        assertTrue(exception.getMessage().contains("Image"),
                exception.getMessage());
    }

    @Test
    void getTitle_parentHidden_throws() {
        Image image = new Image("logo.png", "Logo");
        image.setTitle("Vaadin logo");
        Div parent = new Div(image);
        parent.setVisible(false);
        UI.getCurrent().add(parent);
        HtmlComponentTester<Image> tester = new HtmlComponentTester<>(image);

        assertThrows(IllegalStateException.class, tester::getTitle);
    }

    @Test
    void getText_returnsTextOfDescendants() {
        NativeDetails details = new NativeDetails("Summary",
                new Span("Content"));
        UI.getCurrent().add(details);

        assertEquals("SummaryContent",
                new HtmlComponentTester<>(details).getText());
    }
}
