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

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vaadin.browserless.ViewPackages;
import com.vaadin.flow.component.UI;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ViewPackages
class UnorderedListTesterTest extends AbstractHtmlTesterTest {

    @Test
    void getItems_returnsListItemChildrenOnly() {
        ListItem first = new ListItem("first");
        ListItem second = new ListItem("second");
        UnorderedList list = new UnorderedList(first, second);
        list.add(new Span("not an item"));
        UI.getCurrent().add(list);
        UnorderedListTester tester = new UnorderedListTester(list);

        assertEquals(List.of(first, second), tester.getItems());
        assertEquals(List.of(first, second), tester.getWrappedItems().stream()
                .map(ListItemTester::getComponent).toList());
        assertEquals("second", tester.getWrappedItems().get(1).getText());
    }
}
