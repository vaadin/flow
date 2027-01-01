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

/**
 * Runs the browser tab cleanup that {@link VaadinService} runs at the end of a
 * request.
 */
public final class BrowserTabCleanup {

    private BrowserTabCleanup() {
    }

    /**
     * Destroys every browser tab of the session that has no UI in the session.
     *
     * @param session
     *            the session to clean up
     */
    public static void destroyTabsWithoutUI(VaadinSession session) {
        BrowserTab.destroyInactiveTabs(session, 0, 0,
                System.currentTimeMillis());
    }
}
