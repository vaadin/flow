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

import java.util.EventObject;

import org.jspecify.annotations.NullMarked;

/**
 * Event fired through the {@link BrowserTabEventBus} of a {@link BrowserTab}
 * when the browser tab is destroyed.
 */
@NullMarked
final class BrowserTabDestroyEvent extends EventObject {

    /**
     * Creates a new event.
     *
     * @param browserTab
     *            the destroyed browser tab, not {@code null}
     */
    BrowserTabDestroyEvent(BrowserTab browserTab) {
        super(browserTab);
    }

    @Override
    public BrowserTab getSource() {
        return (BrowserTab) super.getSource();
    }
}
