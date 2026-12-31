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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ViewPackages
class NativeDetailsTesterTest extends AbstractHtmlTesterTest {

    private Span content;
    private NativeDetails details;
    private NativeDetailsTester tester;

    @BeforeEach
    void init() {
        content = new Span("Content");
        details = new NativeDetails("Summary", content);
        UI.getCurrent().add(details);
        tester = new NativeDetailsTester(details);
    }

    @Test
    void getSummary_returnsSummary() {
        assertSame(details.getSummary(), tester.getSummary());
        assertEquals("Summary", tester.getSummaryText());
    }

    @Test
    void getContent_closed_throws_open_returnsContent() {
        assertThrows(IllegalStateException.class, tester::getContent);

        details.setOpen(true);

        assertSame(content, tester.getContent());
    }

    @Test
    void toggleContent_togglesOpenAndFiresFromClientEvent() {
        List<Boolean> opened = new ArrayList<>();
        details.addToggleListener(event -> {
            assertTrue(event.isFromClient());
            opened.add(event.isOpened());
        });

        tester.toggleContent();
        assertTrue(details.isOpen());
        assertSame(content, tester.getContent());

        tester.toggleContent();
        assertFalse(details.isOpen());

        assertEquals(List.of(true, false), opened);
    }
}
