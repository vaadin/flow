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

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.shared.Registration;

/**
 * Holds state for one browser tab, shared by every {@link UI} that is loaded in
 * that tab during the session.
 * <p>
 * A new {@link UI} instance is created whenever the browser loads the
 * application page: on reload, when the user types a URL or opens a bookmark,
 * and when the back button returns from another page. Data stored in the UI, in
 * a view or in a layout is gone after that, unless the route chain is preserved
 * with {@code @PreserveOnRefresh}, which only covers a reload of the same URL.
 * Attributes stored in a browser tab stay available to all the UIs that are
 * loaded in the same tab, until the tab is destroyed:
 *
 * <pre>
 * BrowserTab tab = BrowserTab.getCurrent();
 * Booking booking = tab.getAttribute(Booking.class);
 * if (booking == null) {
 *     booking = new Booking();
 *     tab.setAttribute(Booking.class, booking);
 * }
 * </pre>
 *
 * The browser tab of a UI is available already in a {@code UIInitListener},
 * before any route target or layout of the UI is created. To initialize every
 * browser tab of the application in one place, register a
 * {@link BrowserTabInitListener} with
 * {@link VaadinService#addBrowserTabInitListener(BrowserTabInitListener)}. It
 * is notified once for each new browser tab, before the UIInitListeners of the
 * UI that is loaded first in the tab. It is also notified for each temporary
 * browser tab, see below.
 * <p>
 * The tab is identified by the {@code window.name} of the browser window, which
 * the Vaadin client sets to a random value when the application is loaded in a
 * window that does not have a name yet. The identification is therefore best
 * effort, with these caveats:
 * <ul>
 * <li>Whether a duplicated tab, a reopened closed tab or a tab restored after
 * the browser was quit or crashed keeps its window name is up to the browser.
 * In tests with current Chromium, Firefox and Safari versions, all of them got
 * a new window name and therefore a new browser tab, but do not rely on either
 * outcome.</li>
 * <li>Browsers clear the window name when the tab navigates to another site, so
 * returning to the application from another site, for example after a redirect
 * from a payment provider or a login service, starts a new browser tab.</li>
 * <li>Application code that assigns {@code window.name}, or opens the
 * application with a named target, changes the identity of the tab.</li>
 * <li>When the server creates a UI before the browser has reported its window
 * name, the UI starts with a temporary browser tab of its own. This happens
 * when
 * {@link com.vaadin.flow.function.DeploymentConfiguration#isEagerServerLoad()
 * eager server load} renders the first view in the response to the page
 * request. Everything that runs while that view is built, such as the
 * {@link BrowserTabInitListener}s, the UIInitListeners, the view itself and the
 * tab-scoped beans it uses, gets the empty temporary browser tab, even when the
 * page is reloaded in a tab that has stored state. The browser reports the
 * window name right after the page has loaded. If the window already has a
 * browser tab, the UI then moves to it and the temporary browser tab is
 * destroyed, together with its attributes and tab-scoped beans. Otherwise the
 * temporary browser tab becomes the browser tab of the window.</li>
 * <li>When the window name of a UI is never reported, which is the case for
 * applications that are only embedded as web components, the browser tab lives
 * only as long as that one UI.</li>
 * </ul>
 * <p>
 * The browser does not tell the server when a tab is closed. A closed tab can
 * not be told apart from a tab that navigated to another page and returns
 * later, or from a tab that is being reloaded. A browser tab is therefore
 * destroyed when its last UI has been closed and no new UI has been loaded in
 * the tab within one heartbeat interval (see
 * {@link com.vaadin.flow.function.DeploymentConfiguration#getHeartbeatInterval()}).
 * A UI is closed when the browser reports that its page is unloaded, unless it
 * shows a {@code @PreserveOnRefresh} route, or when it has missed three
 * heartbeats. A browser tab is also destroyed when no UI of the tab has sent a
 * heartbeat for that long, and when the session is destroyed. These checks run
 * at the end of a request to the session, so a browser tab can stay around for
 * longer, until the session expires if no other tab of the session sends
 * requests. When heartbeats are disabled, browser tabs are only destroyed with
 * the session, except for a temporary browser tab whose UI is gone, which no
 * other UI can use. Use {@link #addDestroyListener(SerializableConsumer)} to
 * release resources held by the tab.
 * <p>
 * The browser tab is stored in the {@link VaadinSession}. Its methods run with
 * {@link VaadinSession#accessSynchronously(Command)}, so they can also be used
 * from a background thread. As with that method, the thread must not hold the
 * lock of another session, and a call that takes the lock runs the pending
 * access tasks of the session and pushes changes to the UIs that use automatic
 * push when it releases the lock. Keep the session locked yourself when several
 * calls have to see a consistent state, for example when checking for an
 * attribute and then setting it.
 */
@NullMarked
public final class BrowserTab implements Serializable {

    private final VaadinSession session;

    private String id;

    // Created for a UI whose window name was not known yet
    private boolean temporary;

    private final Map<String, Object> attributes = new HashMap<>();

    private final List<SerializableConsumer<BrowserTab>> destroyListeners = new ArrayList<>();

    private long lastActiveTimestamp;

    // When the cleanup first found the last UI of the tab closed, or -1 while
    // the tab has an open UI
    private long closedTimestamp = -1;

    // Set when the destroy listeners start running, so that the browser tab
    // is no longer handed out or changed while they read its attributes
    private boolean destroying;

    private boolean destroyed;

    private BrowserTab(VaadinSession session, String id,
            long lastActiveTimestamp) {
        this.session = session;
        this.id = id;
        this.lastActiveTimestamp = lastActiveTimestamp;
    }

    /**
     * Gets the browser tab of the current UI.
     *
     * @return the browser tab of the current UI, or {@code null} if there is no
     *         current UI
     * @see UI#getCurrent()
     * @see #get(UI)
     */
    public static @Nullable BrowserTab getCurrent() {
        UI ui = UI.getCurrent();
        return ui == null ? null : get(ui);
    }

    /**
     * Gets the browser tab that the given UI is loaded in. Creates the browser
     * tab if none of the UIs in the tab has used it yet, and notifies the
     * {@link BrowserTabInitListener}s of the service about it.
     * <p>
     * If the window name of the UI is not known yet, the UI gets a temporary
     * browser tab of its own. Once the window name is known, this method
     * returns the browser tab of that window instead. The temporary browser tab
     * becomes that browser tab if the window has none yet, and is otherwise
     * destroyed.
     *
     * @param ui
     *            the UI to get the browser tab for, not {@code null}
     * @return the browser tab of the UI, not {@code null}
     * @throws IllegalStateException
     *             if the UI does not belong to a session
     */
    public static BrowserTab get(UI ui) {
        Objects.requireNonNull(ui, "UI can not be null");
        VaadinSession session = ui.getSession();
        if (session == null) {
            throw new IllegalStateException(
                    "The UI does not belong to a session");
        }
        return locked(session, () -> getLocked(session, ui));
    }

    private static BrowserTab getLocked(VaadinSession session, UI ui) {
        BrowserTab tab = findTab(session, ui);
        String windowName = getWindowName(ui);
        if (tab != null && tab.temporary && windowName != null) {
            tab = moveToWindow(session, tab, windowName);
        }
        if (tab == null) {
            tab = new BrowserTab(session,
                    windowName == null ? UUID.randomUUID().toString()
                            : windowName,
                    ui.getInternals().getLastHeartbeatTimestamp());
            tab.temporary = windowName == null;
            getOrCreateRegistry(session).tabs.put(tab.id, tab);
            ComponentUtil.setData(ui, BrowserTab.class, tab);
            VaadinService service = session.getService();
            service.getEventBus()
                    .fireEvent(new BrowserTabInitEvent(tab, ui, service));
        } else {
            ComponentUtil.setData(ui, BrowserTab.class, tab);
        }
        return tab;
    }

    private static BrowserTab moveToWindow(VaadinSession session,
            BrowserTab temporaryTab, String windowName) {
        Registry registry = getOrCreateRegistry(session);
        registry.tabs.remove(temporaryTab.id);
        BrowserTab windowTab = registry.tabs.get(windowName);
        if (windowTab == null) {
            temporaryTab.id = windowName;
            temporaryTab.temporary = false;
            registry.tabs.put(windowName, temporaryTab);
            return temporaryTab;
        }
        temporaryTab.destroy();
        return windowTab;
    }

    /**
     * Gets the id of this browser tab. The id is the {@code window.name} of the
     * browser window. A temporary browser tab, created while the window name of
     * its UI was not known, has a random id until it becomes the browser tab of
     * the window, see {@link #get(UI)}.
     *
     * @return the id of this browser tab, not {@code null}
     */
    public String getId() {
        return id;
    }

    /**
     * Gets the session this browser tab belongs to.
     *
     * @return the session of this browser tab, not {@code null}
     */
    public VaadinSession getSession() {
        return session;
    }

    /**
     * Stores a value in this browser tab. A {@code null} value removes the
     * attribute.
     * <p>
     * The version that takes a string uses the string as the name of the
     * attribute, the version that takes a class uses the fully qualified name
     * of the class.
     *
     * @param name
     *            the name of the attribute, not {@code null}
     * @param value
     *            the value to store, or {@code null} to remove the attribute
     * @throws IllegalStateException
     *             if this browser tab is being destroyed or has been destroyed
     */
    public void setAttribute(String name, @Nullable Object value) {
        Objects.requireNonNull(name, "Attribute name can not be null");
        locked(session, () -> {
            checkNotDestroying();
            if (value == null) {
                attributes.remove(name);
            } else {
                attributes.put(name, value);
            }
            return null;
        });
    }

    /**
     * Stores a value in this browser tab. A {@code null} value removes the
     * attribute.
     * <p>
     * The version that takes a class uses the fully qualified name of the class
     * as the name of the attribute, the version that takes a string uses the
     * string.
     *
     * @param <T>
     *            the type of the value
     * @param type
     *            the type that names the attribute, not {@code null}
     * @param value
     *            the value to store, or {@code null} to remove the attribute
     * @throws IllegalStateException
     *             if this browser tab is being destroyed or has been destroyed
     */
    public <T> void setAttribute(Class<T> type, @Nullable T value) {
        Objects.requireNonNull(type, "Attribute type can not be null");
        setAttribute(type.getName(), value);
    }

    /**
     * Gets a value stored in this browser tab.
     * <p>
     * The version that takes a string looks up the attribute by the given name,
     * the version that takes a class looks it up by the fully qualified name of
     * the class.
     *
     * @param name
     *            the name of the attribute, not {@code null}
     * @return the stored value, or {@code null} if there is none
     * @throws IllegalStateException
     *             if this browser tab has been destroyed
     */
    public @Nullable Object getAttribute(String name) {
        Objects.requireNonNull(name, "Attribute name can not be null");
        return locked(session, () -> {
            checkNotDestroyed();
            return attributes.get(name);
        });
    }

    /**
     * Gets a value stored in this browser tab.
     * <p>
     * The version that takes a class looks up the attribute by the fully
     * qualified name of the class, the version that takes a string looks it up
     * by the given name.
     *
     * @param <T>
     *            the type of the value
     * @param type
     *            the type that names the attribute, not {@code null}
     * @return the stored value, or {@code null} if there is none
     * @throws IllegalStateException
     *             if this browser tab has been destroyed
     */
    public <T> @Nullable T getAttribute(Class<T> type) {
        Objects.requireNonNull(type, "Attribute type can not be null");
        return type.cast(getAttribute(type.getName()));
    }

    /**
     * Adds a listener that is run when this browser tab is destroyed: when its
     * last UI was closed and no new UI was loaded in the tab in time, when none
     * of its UIs has been active for the heartbeat timeout, when the session is
     * destroyed, or when a temporary browser tab is replaced by the browser tab
     * of its window, see {@link #get(UI)}. The listener receives the destroyed
     * browser tab, whose attributes can still be read, but not changed, while
     * the listeners run. Use the given browser tab rather than
     * {@link #getCurrent()}, which returns the browser tab of the UI of the
     * request that happens to run the cleanup, or {@code null} when the session
     * is being destroyed.
     * <p>
     * The listener runs with the session lock held.
     *
     * @param listener
     *            the listener to add, not {@code null}
     * @return a handle for removing the listener
     * @throws IllegalStateException
     *             if this browser tab is being destroyed or has been destroyed
     */
    public Registration addDestroyListener(
            SerializableConsumer<BrowserTab> listener) {
        Objects.requireNonNull(listener, "Listener can not be null");
        return locked(session, () -> {
            checkNotDestroying();
            destroyListeners.add(listener);
            return () -> locked(session,
                    () -> destroyListeners.remove(listener));
        });
    }

    /**
     * Records the last heartbeat of the UIs of the given session in their
     * browser tabs, and when the last UI of a browser tab was first found
     * closed. Call this before closed UIs are removed from the session, so that
     * they still count.
     *
     * @param session
     *            the session to clean up, locked
     * @param now
     *            the current time in milliseconds
     */
    static void updateTabActivity(VaadinSession session, long now) {
        Registry registry = session.getAttribute(Registry.class);
        if (registry == null) {
            return;
        }
        Set<BrowserTab> openTabs = new HashSet<>();
        Set<BrowserTab> closedTabs = new HashSet<>();
        for (UI ui : session.getUIs()) {
            BrowserTab tab = findTab(session, ui);
            if (tab != null) {
                tab.lastActiveTimestamp = Math.max(tab.lastActiveTimestamp,
                        ui.getInternals().getLastHeartbeatTimestamp());
                if (ui.isClosing()) {
                    closedTabs.add(tab);
                } else {
                    openTabs.add(tab);
                }
            }
        }
        for (BrowserTab tab : registry.tabs.values()) {
            if (openTabs.contains(tab)) {
                tab.closedTimestamp = -1;
            } else if (tab.closedTimestamp < 0 && closedTabs.contains(tab)) {
                tab.closedTimestamp = now;
            }
        }
    }

    /**
     * Destroys the browser tabs of the given session that have no UI in the
     * session, and either whose UIs have not been active for the given time,
     * whose last UI was closed longer ago than the given grace period, or that
     * are temporary, since no other UI can find a temporary browser tab. Call
     * this after closed UIs are removed from the session, so that their detach
     * listeners still find their browser tab.
     *
     * @param session
     *            the session to clean up, locked
     * @param timeoutMillis
     *            the time without activity after which a browser tab is
     *            destroyed
     * @param closedGraceMillis
     *            the time after the last UI of a browser tab was closed, during
     *            which a new UI can still continue the browser tab
     * @param now
     *            the current time in milliseconds
     * @see #updateTabActivity(VaadinSession, long)
     */
    static void destroyInactiveTabs(VaadinSession session, long timeoutMillis,
            long closedGraceMillis, long now) {
        Registry registry = session.getAttribute(Registry.class);
        if (registry == null) {
            return;
        }
        Set<BrowserTab> openTabs = new HashSet<>();
        for (UI ui : session.getUIs()) {
            BrowserTab tab = findTab(session, ui);
            if (tab != null) {
                openTabs.add(tab);
            }
        }
        for (BrowserTab tab : new ArrayList<>(registry.tabs.values())) {
            boolean inactive = now - tab.lastActiveTimestamp >= timeoutMillis;
            boolean closed = tab.closedTimestamp >= 0
                    && now - tab.closedTimestamp >= closedGraceMillis;
            if (!openTabs.contains(tab)
                    && (inactive || closed || tab.temporary)) {
                registry.tabs.remove(tab.id);
                tab.destroy();
            }
        }
    }

    /**
     * Destroys all browser tabs of the given session.
     *
     * @param session
     *            the session that is being destroyed, locked
     */
    static void destroyAllTabs(VaadinSession session) {
        Registry registry = session.getAttribute(Registry.class);
        if (registry == null) {
            return;
        }
        session.setAttribute(Registry.class, null);
        registry.tabs.values().forEach(BrowserTab::destroy);
    }

    private void destroy() {
        destroying = true;
        for (SerializableConsumer<BrowserTab> listener : new ArrayList<>(
                destroyListeners)) {
            try {
                listener.accept(this);
            } catch (Exception e) {
                session.getErrorHandler().error(new ErrorEvent(e));
            }
        }
        destroyed = true;
        destroyListeners.clear();
        attributes.clear();
    }

    private void checkNotDestroyed() {
        if (destroyed) {
            throw new IllegalStateException(
                    "The browser tab has been destroyed");
        }
    }

    private void checkNotDestroying() {
        checkNotDestroyed();
        if (destroying) {
            throw new IllegalStateException(
                    "The browser tab is being destroyed");
        }
    }

    // Locks like VaadinSession.accessSynchronously, but returns the result
    private static <T> T locked(VaadinSession session, Supplier<T> action) {
        VaadinService.verifyNoOtherSessionLocked(session);
        Map<Class<?>, CurrentInstance> oldInstances = null;
        session.lock();
        try {
            oldInstances = CurrentInstance.setCurrent(session);
            return action.get();
        } finally {
            session.unlock();
            if (oldInstances != null) {
                CurrentInstance.restoreInstances(oldInstances);
            }
        }
    }

    private static @Nullable BrowserTab findTab(VaadinSession session, UI ui) {
        BrowserTab tab = ComponentUtil.getData(ui, BrowserTab.class);
        if (tab != null && !tab.destroying) {
            return tab;
        }
        Registry registry = session.getAttribute(Registry.class);
        String windowName = getWindowName(ui);
        if (registry == null || windowName == null) {
            return null;
        }
        return registry.tabs.get(windowName);
    }

    private static @Nullable String getWindowName(UI ui) {
        return ui.getInternals().getExtendedClientDetails().getWindowName();
    }

    private static Registry getOrCreateRegistry(VaadinSession session) {
        Registry registry = session.getAttribute(Registry.class);
        if (registry == null) {
            registry = new Registry();
            session.setAttribute(Registry.class, registry);
        }
        return registry;
    }

    private static class Registry implements Serializable {
        // Browser tabs by id, which is the window name for all browser tabs
        // that can be looked up by a new UI
        private final Map<String, BrowserTab> tabs = new LinkedHashMap<>();
    }
}
