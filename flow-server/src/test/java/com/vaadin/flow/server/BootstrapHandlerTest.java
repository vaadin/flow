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
package com.vaadin.flow.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.server.BootstrapHandler.BootstrapPageBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BootstrapHandlerTest {

    @Test
    void createStylesheetElement_layerAndUrlPreserved() {
        Element layered = BootstrapPageBuilder
                .createStylesheetElement("./a&b.css", "theme.base");
        String html = layered.outerHtml();
        assertTrue(html.contains("./a&b.css"), html);
        assertTrue(html.contains("layer(theme.base)"), html);

        Element unlayered = BootstrapPageBuilder
                .createStylesheetElement("./a.css", null);
        assertFalse(unlayered.outerHtml().contains("layer("),
                unlayered.outerHtml());
    }

    @Test
    void readyJs_isSourceWithoutLeadingDocComment() throws IOException {
        String source;
        try (InputStream stream = BootstrapHandler.class
                .getResourceAsStream("ready.js")) {
            source = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .lines().collect(Collectors.joining());
        }
        String expected = source.substring(source.indexOf("*/") + 2);
        String inlined = BootstrapHandler.READY_JS;
        assertEquals(expected, inlined);
    }
}
