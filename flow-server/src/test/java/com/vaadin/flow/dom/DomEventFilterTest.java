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

import com.vaadin.flow.js.JsCall;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DomEventFilterTest {

    @Test
    void keyAndCodeFilters_noValues_throw() {
        assertThrows(IllegalArgumentException.class,
                () -> DomEventFilter.isKey());
        assertThrows(IllegalArgumentException.class,
                () -> DomEventFilter.isCode());
    }

    @Test
    void keyAndCodeFilters_nullValues_throw() {
        assertThrows(NullPointerException.class,
                () -> DomEventFilter.isKey((String[]) null));
        assertThrows(NullPointerException.class,
                () -> DomEventFilter.isCode("KeyA", null));
    }

    @Test
    void builtInFilters_callTheirSnippetWithTheGivenValues() {
        assertCall("isButton", List.of(2), DomEventFilter.isButton(2));
        assertCall("isButton", List.of(0), DomEventFilter.isPrimaryButton());
        assertCall("isKey", List.of("Enter", "a"),
                DomEventFilter.isKey("Enter", "a"));
        assertCall("isCode", List.of("KeyB"), DomEventFilter.isCode("KeyB"));
        assertCall("isClickCountBetween", List.of(1, 3),
                DomEventFilter.isClickCountBetween(1, 3));
        assertCall("isTargetSelf", List.of(), DomEventFilter.isTargetSelf());
        assertCall("isTargetMatching", List.of(".remove"),
                DomEventFilter.isTargetMatching(".remove"));
        assertCall("isOutsideEditableField", List.of(),
                DomEventFilter.isOutsideEditableField());
    }

    static void assertCall(String methodName, List<Object> arguments,
            DomEventFilter filter) {
        assertCall(methodName, arguments, filter.getDeclaredCall());
    }

    static void assertCall(String methodName, List<Object> arguments,
            JsCall call) {
        assertEquals(BuiltInDomEventJs.class, call.definitionType());
        assertEquals(methodName, call.methodName());
        assertEquals(arguments, call.flattenArguments());
    }
}
