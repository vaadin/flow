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
package com.vaadin.flow.dom;

import java.util.List;

import org.junit.jupiter.api.Test;

import static com.vaadin.flow.dom.DomEventFilterTest.assertCall;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DomEventDataTest {

    @Test
    void builtInEventData_callTheirSnippetWithTheGivenValues() {
        DomEventData<String> row = DomEventData.closestAttribute("[data-row]",
                "data-row");
        assertCall("closestAttribute", List.of("[data-row]", "data-row"),
                row.getDeclaredCall());
        assertEquals(String.class, row.getValueType().getRawClass());

        assertCall("clipboardData", List.of("text/html"),
                DomEventData.clipboardData("text/html").getDeclaredCall());
    }

    @Test
    void builtInEventData_nullValues_throw() {
        assertThrows(NullPointerException.class,
                () -> DomEventData.closestAttribute(null, "data-row"));
        assertThrows(NullPointerException.class,
                () -> DomEventData.clipboardData(null));
    }
}
