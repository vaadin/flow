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
package com.vaadin.flow.pwatest.ui;

import java.nio.charset.StandardCharsets;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.IFrame;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.streams.DownloadHandler;

@Route(value = "")
public class PwaTestView extends Div {

    public PwaTestView() {
        // Echoes the destination of the request: "iframe" when the browser
        // loads the frame itself. Chrome sends "empty" when the service worker
        // fetches it on the browser's behalf, and keeps "navigate" as the
        // fetch mode, so the mode cannot tell the two apart.
        IFrame dynamicResource = new IFrame((DownloadHandler) event -> {
            event.setContentType("text/plain");
            event.getOutputStream().write(String
                    .valueOf(event.getRequest().getHeader("Sec-Fetch-Dest"))
                    .getBytes(StandardCharsets.UTF_8));
        });
        dynamicResource.setId("dynamic-resource");
        add(dynamicResource);
    }
}
