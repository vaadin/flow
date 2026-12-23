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
class InputTesterTest extends AbstractHtmlTesterTest {

    private Input input;
    private InputTester tester;

    @BeforeEach
    void init() {
        input = new Input();
        UI.getCurrent().add(input);
        tester = new InputTester(input);
    }

    @Test
    void setValue_firesFromClientValueChange() {
        List<String> values = new ArrayList<>();
        input.addValueChangeListener(event -> {
            if (event.isFromClient()) {
                values.add(event.getValue());
            }
        });

        tester.setValue("foo");

        assertEquals("foo", input.getValue());
        assertEquals("foo", tester.getValue());
        assertEquals(List.of("foo"), values);
    }

    @Test
    void setValue_null_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> tester.setValue(null));
    }

    @Test
    void clear_emptiesValue() {
        input.setValue("foo");

        tester.clear();

        assertEquals("", input.getValue());
    }

    @Test
    void changeValue_disabled_throws() {
        input.setValue("foo");
        input.setEnabled(false);

        assertThrows(IllegalStateException.class, () -> tester.setValue("bar"));
        assertThrows(IllegalStateException.class, tester::clear);
        assertEquals("foo", input.getValue());
    }
}
