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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.ExtendedClientDetails;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BrowserTabTest {

    private MockVaadinSession session;

    private int nextUiId;

    @BeforeEach
    void setup() {
        session = new MockVaadinSession();
        session.lock();
    }

    @AfterEach
    void tearDown() {
        session.unlock();
        CurrentInstance.clearAll();
    }

    @Test
    void get_uisWithSameWindowName_shareAttributes() {
        UI ui = addUI("tab-a");
        BrowserTab.get(ui).setAttribute(String.class, "booking");

        UI reloadedUI = addUI("tab-a");
        UI otherTabUI = addUI("tab-b");

        assertSame(BrowserTab.get(ui), BrowserTab.get(reloadedUI));
        assertSame(BrowserTab.getCurrentOrThrow(), BrowserTab.get(otherTabUI));
        assertEquals("tab-a", BrowserTab.get(reloadedUI).getId());
        assertEquals("booking",
                BrowserTab.get(reloadedUI).getAttribute(String.class));
        assertNull(BrowserTab.get(otherTabUI).getAttribute(String.class));
    }

    @Test
    void get_windowNameNotReported_throwsUntilReported() {
        UI ui = addUI(null);
        assertThrows(IllegalStateException.class, () -> BrowserTab.get(ui));
        BrowserTab.connectIfWindowNameKnown(ui);

        BrowserTab tab = BrowserTab.get(addUI("tab-a"));
        setWindowName(ui, "tab-a");

        assertSame(tab, BrowserTab.get(ui));
    }

    @Test
    void get_newTab_notifiesInitListenersOnce() {
        List<BrowserTabInitEvent> events = new ArrayList<>();
        session.getService().addBrowserTabInitListener(event -> {
            // The tab being initialized is already the tab of its UI
            assertSame(event.getBrowserTab(), BrowserTab.get(event.getUI()));
            events.add(event);
        });
        UI ui = addUI("tab-a");

        BrowserTab tab = BrowserTab.get(ui);
        BrowserTab.get(ui);
        BrowserTab.get(addUI("tab-a"));

        assertEquals(1, events.size());
        assertSame(tab, events.get(0).getBrowserTab());
        assertSame(ui, events.get(0).getUI());
    }

    @Test
    void destroyInactiveTabs_tabWithUIInSession_isKept() {
        UI ui = addUI("tab-a");
        BrowserTab tab = BrowserTab.get(ui);
        AtomicInteger destroyed = new AtomicInteger();
        tab.addDestroyListener(destroyedTab -> destroyed.incrementAndGet());

        // A closed UI keeps its tab until the UI is removed
        ui.close();
        cleanup(0, 0);

        assertEquals(0, destroyed.get());
        assertSame(tab, BrowserTab.get(addUI("tab-a")));
    }

    @Test
    void destroyInactiveTabs_tabWithoutUI_isDestroyedAfterTimeout() {
        UI ui = addUI("tab-a");
        ui.getInternals().setLastHeartbeatTimestamp(
                System.currentTimeMillis() - 120_000);
        BrowserTab tab = BrowserTab.get(ui);
        tab.setAttribute("key", "value");
        List<Object> valuesAtDestroy = new ArrayList<>();
        tab.addDestroyListener(destroyedTab -> valuesAtDestroy
                .add(destroyedTab.getAttribute("key")));

        // The last heartbeat of a UI, recorded while it is in the session,
        // keeps the tab after the UI is removed until the timeout
        ui.getInternals().setLastHeartbeatTimestamp(System.currentTimeMillis());
        cleanup(60_000, 60_000);
        removeUI(ui);
        cleanup(60_000, 60_000);
        cleanup(-1, -1);
        assertEquals(List.of(), valuesAtDestroy);

        cleanup(0, 0);
        assertEquals(List.of("value"), valuesAtDestroy);
        assertNull(tab.getAttribute("key"));
        assertNotSame(tab, BrowserTab.get(addUI("tab-a")));
    }

    @Test
    void destroyInactiveTabs_lastUIClosed_tabIsDestroyedAfterGracePeriod() {
        UI ui = addUI("tab-a");
        BrowserTab tab = BrowserTab.get(ui);
        AtomicInteger destroyed = new AtomicInteger();
        tab.addDestroyListener(destroyedTab -> destroyed.incrementAndGet());

        // The grace period starts when the cleanup first sees the last UI
        // closed, and the closed UI is removed after that cleanup. The
        // timeout is long enough to never apply here.
        long closedAt = System.currentTimeMillis();
        ui.close();
        cleanup(600_000, 60_000, closedAt);
        removeUI(ui);
        cleanup(600_000, 60_000, closedAt + 10_000);
        assertEquals(0, destroyed.get());

        // A UI loaded in the tab within the grace period, as after a reload,
        // ends the grace period, so that closing that UI starts a new one
        long reloadedAt = closedAt + 20_000;
        UI reloadedUI = addUI("tab-a");
        assertSame(tab, BrowserTab.get(reloadedUI));
        cleanup(600_000, 60_000, reloadedAt);
        reloadedUI.close();
        cleanup(600_000, 60_000, reloadedAt);
        removeUI(reloadedUI);
        cleanup(600_000, 60_000, closedAt + 70_000);
        assertEquals(0, destroyed.get());

        cleanup(600_000, 60_000, reloadedAt + 60_000);
        assertEquals(1, destroyed.get());
    }

    @Test
    void destroyAllTabs_destroysEveryTab() {
        List<Throwable> errors = new ArrayList<>();
        session.setErrorHandler(event -> errors.add(event.getThrowable()));
        IllegalStateException failure = new IllegalStateException("failure");
        AtomicInteger destroyed = new AtomicInteger();
        BrowserTab tab = BrowserTab.get(addUI("tab-a"));
        tab.addDestroyListener(destroyedTab -> {
            throw failure;
        });
        tab.addDestroyListener(destroyedTab -> destroyed.incrementAndGet());
        BrowserTab.get(addUI("tab-b")).addDestroyListener(
                destroyedTab -> destroyed.incrementAndGet());

        BrowserTab.destroyAllTabs(session);

        assertEquals(2, destroyed.get());
        assertEquals(List.of(failure), errors);
    }

    private UI addUI(String windowName) {
        int uiId = nextUiId++;
        UI ui = new MockUI(session) {
            @Override
            public int getUIId() {
                return uiId;
            }
        };
        ExtendedClientDetails details = mock(ExtendedClientDetails.class);
        when(details.getWindowName()).thenReturn(windowName);
        ui.getInternals().setExtendedClientDetails(details);
        session.addUI(ui);
        return ui;
    }

    private void cleanup(long timeoutMillis, long closedGraceMillis) {
        cleanup(timeoutMillis, closedGraceMillis, System.currentTimeMillis());
    }

    private void cleanup(long timeoutMillis, long closedGraceMillis, long now) {
        BrowserTab.destroyInactiveTabs(session, timeoutMillis,
                closedGraceMillis, now);
    }

    private static void setWindowName(UI ui, String windowName) {
        when(ui.getInternals().getExtendedClientDetails().getWindowName())
                .thenReturn(windowName);
    }

    private void removeUI(UI ui) {
        UI.setCurrent(ui);
        session.removeUI(ui);
    }
}
