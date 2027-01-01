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
package com.vaadin.cdi.context;

import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.ExtendedClientDetails;
import com.vaadin.flow.server.BrowserTabCleanup;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.server.VaadinSession;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A UI in a browser tab. A new context gets a session of its own, so that
 * destroying the session destroys only that tab.
 */
public class BrowserTabUnderTestContext implements UnderTestContext {

    private static int uiIdNdx = 0;

    private final VaadinSession session;
    private final String windowName;
    private UI ui;

    public BrowserTabUnderTestContext() {
        this(newSession(), UUID.randomUUID().toString());
    }

    private BrowserTabUnderTestContext(VaadinSession session,
            String windowName) {
        this.session = session;
        this.windowName = windowName;
    }

    /**
     * Creates a context for a new UI that is loaded in the same browser tab, as
     * on a reload.
     *
     * @return a context for another UI in the same browser tab
     */
    public BrowserTabUnderTestContext reload() {
        return new BrowserTabUnderTestContext(session, windowName);
    }

    /**
     * Creates a context for a UI in another browser tab of the same session.
     *
     * @return a context for a UI in a new browser tab of the same session
     */
    public BrowserTabUnderTestContext openTab() {
        return new BrowserTabUnderTestContext(session,
                UUID.randomUUID().toString());
    }

    /**
     * Adds the UI of this context to its session, as for a UI that is still
     * open in the browser.
     */
    public void addToSession() {
        session.addUI(ui);
    }

    /**
     * Destroys the browser tabs of the session that have no UI in the session,
     * as the session cleanup does after the heartbeat timeout.
     */
    public void destroyTabsWithoutUI() {
        BrowserTabCleanup.destroyTabsWithoutUI(session);
    }

    /**
     * Creates a context for a UI in the same session whose window name the
     * browser has not reported.
     *
     * @return a context for a UI without a window name
     */
    public BrowserTabUnderTestContext openWithoutWindowName() {
        return new BrowserTabUnderTestContext(session, null);
    }

    private static VaadinSession newSession() {
        SessionUnderTestContext sessionContext = new SessionUnderTestContext();
        sessionContext.activate();
        VaadinSession session = sessionContext.getSession();
        doCallRealMethod().when(session).setAttribute(any(Class.class), any());
        doCallRealMethod().when(session).getAttribute(any(Class.class));
        when(session.getLockInstance()).thenReturn(new ReentrantLock());
        doAnswer(invocation -> {
            invocation.<Command> getArgument(0).execute();
            return null;
        }).when(session).access(any(Command.class));
        return session;
    }

    @Override
    public void activate() {
        if (ui == null) {
            ui = new UI();
            ui.getInternals().setSession(session);
            uiIdNdx++;
            ui.doInit(null, uiIdNdx, "appId");
            ExtendedClientDetails details = mock(ExtendedClientDetails.class);
            when(details.getWindowName()).thenReturn(windowName);
            ui.getInternals().setExtendedClientDetails(details);
        }
        VaadinSession.setCurrent(session);
        UI.setCurrent(ui);
    }

    @Override
    public void tearDownAll() {
        UI.setCurrent(null);
        uiIdNdx = 0;
        new SessionUnderTestContext().tearDownAll();
    }

    @Override
    public void destroy() {
        session.getService().fireSessionDestroy(session);
    }
}
