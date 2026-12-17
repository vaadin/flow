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

import org.junit.jupiter.api.Test;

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
    void builtInFilters_nullValues_throw() {
        assertThrows(NullPointerException.class,
                () -> DomEventFilter.isKey((String[]) null));
        assertThrows(NullPointerException.class,
                () -> DomEventFilter.isCode("KeyA", null));
        assertThrows(NullPointerException.class,
                () -> DomEventFilter.isTargetMatching(null));
    }
}
