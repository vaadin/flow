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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.browserless.ViewPackages;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.router.RouteConfiguration;
import com.vaadin.flow.server.StreamResource;
import com.vaadin.flow.server.streams.DownloadHandler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ViewPackages(classes = AnchorView.class)
class AnchorTesterTest extends AbstractHtmlTesterTest {

    @BeforeEach
    void init() {
        RouteConfiguration.forApplicationScope()
                .setAnnotatedRoute(AnchorView.class);
    }

    @Test
    void navigate_routeWithQueryParameters_navigatesToView() {
        AnchorTester anchor = addAnchor(
                new Anchor("anchor?name=value", "Home"));

        assertEquals("anchor?name=value", anchor.getHref());
        assertEquals("anchor", anchor.getPath());
        assertEquals("name=value",
                anchor.getQueryParameters().getQueryString());
        assertInstanceOf(AnchorView.class, anchor.navigate());
    }

    @Test
    void click_route_navigatesToView() {
        addAnchor(new Anchor("anchor", "Home")).click();

        assertInstanceOf(AnchorView.class, UI.getCurrent().getInternals()
                .getActiveRouterTargetsChain().get(0));
    }

    @Test
    void click_notARoute_throws() {
        AnchorTester anchor = addAnchor(new Anchor("not-a-route", "Home"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class, anchor::click);
        assertTrue(exception.getMessage().contains("route"),
                exception.getMessage());
    }

    @Test
    void click_resource_throws() {
        AnchorTester anchor = addAnchor(new Anchor(helloHandler(), "Download"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class, anchor::click);
        assertTrue(exception.getMessage().contains("resource"),
                exception.getMessage());
    }

    @Test
    void download_streamResource_writesContent() {
        StreamResource resource = new StreamResource("filename",
                () -> new ByteArrayInputStream(
                        "Hello world".getBytes(StandardCharsets.UTF_8)));
        AnchorTester anchor = addAnchor(new Anchor(resource, "Download"));

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        anchor.download(outputStream);

        assertEquals("Hello world",
                outputStream.toString(StandardCharsets.UTF_8));
    }

    @Test
    void download_downloadHandler_writesContent() {
        AnchorTester anchor = addAnchor(new Anchor(helloHandler(), "Download"));

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        anchor.download(outputStream);

        assertEquals("Hello world",
                outputStream.toString(StandardCharsets.UTF_8));
    }

    @Test
    void download_downloadHandlerUsingUnflushedWriter_writesContent() {
        AnchorTester anchor = addAnchor(new Anchor(event -> {
            event.getWriter().print("Hello ");
            event.getWriter().print("world");
        }, "Download"));

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        anchor.download(outputStream);

        assertEquals("Hello world",
                outputStream.toString(StandardCharsets.UTF_8));
    }

    @Test
    void download_route_throws() {
        AnchorTester anchor = addAnchor(new Anchor("anchor", "Download"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> anchor.download(new ByteArrayOutputStream()));
        assertTrue(exception.getMessage().contains("resource"),
                exception.getMessage());
    }

    @Test
    void click_disabled_throws() {
        Anchor anchor = new Anchor("anchor", "Home");
        anchor.setEnabled(false);
        AnchorTester tester = addAnchor(anchor);

        assertThrows(IllegalStateException.class, tester::click);
    }

    @Test
    void download_disabled_throws() {
        Anchor anchor = new Anchor(helloHandler(), "Download");
        anchor.setEnabled(false);
        AnchorTester tester = addAnchor(anchor);

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        assertThrows(IllegalStateException.class,
                () -> tester.download(outputStream));
        assertEquals(0, outputStream.size());
    }

    private AnchorTester addAnchor(Anchor anchor) {
        UI.getCurrent().add(anchor);
        return new AnchorTester(anchor);
    }

    private static DownloadHandler helloHandler() {
        return event -> event.getOutputStream()
                .write("Hello world".getBytes(StandardCharsets.UTF_8));
    }
}
