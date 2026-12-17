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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.ExtendedClientDetails;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.shared.Registration;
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
        assertSame(BrowserTab.getCurrent(), BrowserTab.get(otherTabUI));
        assertEquals("tab-a", BrowserTab.get(reloadedUI).getId());
        assertEquals("booking",
                BrowserTab.get(reloadedUI).getAttribute(String.class));
        assertNull(BrowserTab.get(otherTabUI).getAttribute(String.class));
    }

    @Test
    void get_uisWithoutWindowName_doNotShareBrowserTab() {
        UI ui = addUI(null);
        UI otherUI = addUI(null);

        assertSame(BrowserTab.get(ui), BrowserTab.get(ui));
        assertNotSame(BrowserTab.get(ui), BrowserTab.get(otherUI));
    }

    @Test
    void get_windowNameReportedLater_temporaryTabBecomesWindowTab() {
        List<BrowserTabInitEvent> events = new ArrayList<>();
        session.getService().addBrowserTabInitListener(events::add);
        UI ui = addUI(null);
        BrowserTab tab = BrowserTab.get(ui);
        tab.setAttribute("key", "value");

        setWindowName(ui, "tab-a");

        assertSame(tab, BrowserTab.get(ui));
        assertEquals("tab-a", tab.getId());
        assertSame(tab, BrowserTab.get(addUI("tab-a")));
        assertEquals("value", tab.getAttribute("key"));
        assertEquals(1, events.size());
    }

    @Test
    void get_windowNameReportedLater_movesToExistingWindowTab() {
        BrowserTab windowTab = BrowserTab.get(addUI("tab-a"));
        UI ui = addUI(null);
        BrowserTab temporaryTab = BrowserTab.get(ui);
        List<BrowserTab> tabsAtDestroy = new ArrayList<>();
        temporaryTab.addDestroyListener(
                destroyedTab -> tabsAtDestroy.add(BrowserTab.get(ui)));

        setWindowName(ui, "tab-a");

        assertSame(windowTab, BrowserTab.get(ui));
        assertEquals(List.of(windowTab), tabsAtDestroy);
        assertThrows(IllegalStateException.class,
                () -> temporaryTab.getAttribute("key"));
    }

    @Test
    void methods_calledFromOtherThread_waitForSessionLock() throws Exception {
        UI ui = addUI("tab-a");
        BrowserTab tab = BrowserTab.get(ui);
        Registration registration = tab.addDestroyListener(destroyedTab -> {
        });
        List<Runnable> calls = List.of(() -> BrowserTab.get(ui),
                () -> tab.setAttribute("key", "value"),
                () -> tab.getAttribute("key"),
                () -> tab.addDestroyListener(destroyedTab -> {
                }), registration::remove);

        CompletableFuture<?>[] futures = calls.stream()
                .map(CompletableFuture::runAsync)
                .toArray(CompletableFuture[]::new);
        assertThrows(TimeoutException.class, () -> CompletableFuture
                .anyOf(futures).get(200, TimeUnit.MILLISECONDS));

        session.unlock();
        try {
            CompletableFuture.allOf(futures).get(10, TimeUnit.SECONDS);
        } finally {
            session.lock();
        }
        assertEquals("value", tab.getAttribute("key"));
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
    void destroyInactiveTabs_tabWithOpenUI_isKept() {
        UI ui = addUI("tab-a");
        BrowserTab tab = BrowserTab.get(ui);
        AtomicInteger destroyed = new AtomicInteger();
        tab.addDestroyListener(destroyedTab -> destroyed.incrementAndGet());

        // An open UI that never used the tab also keeps it, by window name
        removeUI(ui);
        UI reloadedUI = addUI("tab-a");
        cleanup(0, 0);

        assertEquals(0, destroyed.get());
        assertSame(tab, BrowserTab.get(reloadedUI));
    }

    @Test
    void destroyInactiveTabs_tabWithoutOpenUI_isDestroyedAfterTimeout() {
        UI ui = addUI("tab-a");
        ui.getInternals().setLastHeartbeatTimestamp(
                System.currentTimeMillis() - 120_000);
        BrowserTab tab = BrowserTab.get(ui);
        tab.setAttribute("key", "value");
        AtomicInteger destroyed = new AtomicInteger();
        tab.addDestroyListener(destroyedTab -> {
            assertEquals("value", destroyedTab.getAttribute("key"));
            assertThrows(IllegalStateException.class,
                    () -> destroyedTab.setAttribute("key", "other"));
            assertThrows(IllegalStateException.class,
                    () -> destroyedTab.addDestroyListener(t -> {
                    }));
            destroyed.incrementAndGet();
        });

        // A closed UI keeps the tab until it is removed, and its last
        // heartbeat, recorded before the removal, keeps it after that until
        // the timeout
        ui.close();
        cleanup(0, 0);
        assertEquals(0, destroyed.get());
        ui.getInternals().setLastHeartbeatTimestamp(System.currentTimeMillis());
        cleanup(60_000, 60_000);
        removeUI(ui);
        cleanup(60_000, 60_000);
        assertEquals(0, destroyed.get());

        cleanup(0, 60_000);
        assertEquals(1, destroyed.get());
        assertThrows(IllegalStateException.class,
                () -> tab.getAttribute("key"));
        assertThrows(IllegalStateException.class,
                () -> tab.setAttribute("key", "value"));
        assertThrows(IllegalStateException.class,
                () -> tab.addDestroyListener(t -> {
                }));
        assertNotSame(tab, BrowserTab.get(addUI("tab-a")));
    }

    @Test
    void destroyInactiveTabs_lastUIClosed_tabIsDestroyedAfterGracePeriod() {
        UI ui = addUI("tab-a");
        BrowserTab tab = BrowserTab.get(ui);
        AtomicInteger destroyed = new AtomicInteger();
        tab.addDestroyListener(destroyedTab -> destroyed.incrementAndGet());

        // The grace period starts when the cleanup first sees the last UI
        // closed, and the closed UI is removed in the same cleanup
        long closedAt = System.currentTimeMillis();
        ui.close();
        cleanup(60_000, 60_000, closedAt);
        removeUI(ui);
        assertEquals(0, destroyed.get());

        // A UI loaded in the tab within the grace period, as after a reload,
        // ends the grace period, so that closing that UI starts a new one
        long reloadedAt = closedAt + 20_000;
        UI reloadedUI = addUI("tab-a");
        cleanup(60_000, 0, reloadedAt);
        reloadedUI.close();
        cleanup(60_000, 10_000, reloadedAt);
        removeUI(reloadedUI);
        assertEquals(0, destroyed.get());

        cleanup(60_000, 0, reloadedAt);
        assertEquals(1, destroyed.get());
    }

    @Test
    void destroyInactiveTabs_reloadWithTemporaryTab_keepsWindowTab() {
        UI ui = addUI("tab-a");
        BrowserTab tab = BrowserTab.get(ui);
        tab.setAttribute("key", "value");
        long closedAt = System.currentTimeMillis();
        ui.close();
        cleanup(60_000, 60_000, closedAt);
        removeUI(ui);

        // The reloaded UI does not know its window name yet, as on an eager
        // page load, and a cleanup runs within the grace period
        UI reloadedUI = addUI(null);
        BrowserTab temporaryTab = BrowserTab.get(reloadedUI);
        cleanup(60_000, 60_000, closedAt + 20_000);

        setWindowName(reloadedUI, "tab-a");
        assertSame(tab, BrowserTab.get(reloadedUI));
        assertEquals("value", tab.getAttribute("key"));
        assertThrows(IllegalStateException.class,
                () -> temporaryTab.getAttribute("key"));

        // The open UI ends the grace period of the window tab
        cleanup(60_000, 0, closedAt + 20_000);
        assertEquals("value", tab.getAttribute("key"));
    }

    @Test
    void destroyInactiveTabs_temporaryTabWithoutUI_isDestroyed() {
        UI ui = addUI(null);
        AtomicInteger destroyed = new AtomicInteger();
        BrowserTab.get(ui).addDestroyListener(
                destroyedTab -> destroyed.incrementAndGet());
        ui.close();
        cleanup(Long.MAX_VALUE, Long.MAX_VALUE);
        assertEquals(0, destroyed.get());

        // No other UI can find a temporary tab, even without timeouts
        removeUI(ui);
        cleanup(Long.MAX_VALUE, Long.MAX_VALUE);
        assertEquals(1, destroyed.get());
    }

    @Test
    void destroyAllTabs_destroysEveryTab() {
        List<Throwable> errors = new ArrayList<>();
        session.setErrorHandler(event -> errors.add(event.getThrowable()));
        IllegalStateException failure = new IllegalStateException("failure");
        AtomicInteger destroyed = new AtomicInteger();
        UI ui = addUI("tab-a");
        BrowserTab tab = BrowserTab.get(ui);
        tab.addDestroyListener(destroyedTab -> {
            // A tab being destroyed is no longer handed out for its UIs
            assertNotSame(destroyedTab, BrowserTab.get(ui));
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
        BrowserTab.updateTabActivity(session, now);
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
