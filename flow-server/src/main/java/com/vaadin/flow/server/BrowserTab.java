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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.function.SerializableConsumer;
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
 * BrowserTab tab = BrowserTab.getCurrentOrThrow();
 * Booking booking = tab.getAttribute(Booking.class);
 * if (booking == null) {
 *     booking = new Booking();
 *     tab.setAttribute(Booking.class, booking);
 * }
 * </pre>
 *
 * The browser tab of a UI is usually available already in a
 * {@code UIInitListener}, before any route target or layout of the UI is
 * created. The exceptions are listed below. To initialize every browser tab of
 * the application in one place, register a {@link BrowserTabInitListener} with
 * {@link VaadinService#addBrowserTabInitListener(BrowserTabInitListener)}. It
 * is notified once for each new browser tab, as soon as the tab is known.
 * <p>
 * Which UIs share a browser tab is best effort, because the browser does not
 * identify its tabs to the server:
 * <ul>
 * <li>A reload, in-application navigation and a full page load of another URL
 * of the application in the same tab keep the browser tab.</li>
 * <li>Whether a duplicated tab, a reopened closed tab or a tab restored after
 * the browser was quit or crashed keeps the browser tab is up to the browser.
 * Do not rely on either outcome.</li>
 * <li>Returning to the application from another site, for example after a
 * redirect from a payment provider or a login service, can start a new browser
 * tab.</li>
 * <li>Application code that assigns {@code window.name}, or opens the
 * application with a named target, changes the browser tab.</li>
 * </ul>
 * <p>
 * A UI has a browser tab only once the browser has reported which tab it is
 * loaded in. This is the case from the start of the UI, except for these UIs:
 * <ul>
 * <li>With
 * {@link com.vaadin.flow.function.DeploymentConfiguration#isEagerServerLoad()
 * eager server load}, the first view is built in the response to the page
 * request, before the browser has reported anything. The browser tab is
 * available from the next request of the UI on.</li>
 * <li>Applications that are only embedded as web components never report it, so
 * their UIs have no browser tab.</li>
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
 * the session. Use {@link #addDestroyListener(SerializableConsumer)} to release
 * resources held by the tab.
 * <p>
 * The browser tab is stored in the {@link VaadinSession}. As for the session
 * itself, the session must be locked when using it, which is the case during a
 * request and in {@link UI#access(Command)}.
 */
@NullMarked
public final class BrowserTab implements Serializable {

    private final VaadinSession session;

    private final String id;

    private final Map<String, Object> attributes = new HashMap<>();

    private final List<SerializableConsumer<BrowserTab>> destroyListeners = new ArrayList<>();

    // The last heartbeat of any UI of the tab. It is needed after the last UI
    // of the tab is gone, for example while a new URL is loaded in the tab.
    private long lastActiveTimestamp;

    // When the cleanup first found the last UI of the tab closed, or -1 while
    // the tab has an open UI
    private long closedTimestamp = -1;

    private BrowserTab(VaadinSession session, String id,
            long lastActiveTimestamp) {
        this.session = session;
        this.id = id;
        this.lastActiveTimestamp = lastActiveTimestamp;
    }

    /**
     * Gets the browser tab of the current UI.
     *
     * @return the browser tab of the current UI, not {@code null}
     * @throws IllegalStateException
     *             if there is no current UI, or if the current UI has no
     *             browser tab, see {@link #get(UI)}
     * @see UI#getCurrentOrThrow()
     */
    public static BrowserTab getCurrentOrThrow() {
        return get(UI.getCurrentOrThrow());
    }

    /**
     * Gets the browser tab that the given UI is loaded in. Creates the browser
     * tab if it does not exist yet, and notifies the
     * {@link BrowserTabInitListener}s of the service about it.
     *
     * @param ui
     *            the UI to get the browser tab for, not {@code null}
     * @return the browser tab of the UI, not {@code null}
     * @throws IllegalStateException
     *             if the UI does not belong to a session, or if the browser has
     *             not reported which tab the UI is loaded in, see
     *             {@link BrowserTab}
     */
    public static BrowserTab get(UI ui) {
        Objects.requireNonNull(ui, "UI can not be null");
        VaadinSession session = ui.getSession();
        if (session == null) {
            throw new IllegalStateException(
                    "The UI does not belong to a session");
        }
        session.checkHasLock();
        BrowserTab tab = ComponentUtil.getData(ui, BrowserTab.class);
        if (tab != null) {
            return tab;
        }
        String windowName = getWindowName(ui);
        if (windowName == null) {
            throw new IllegalStateException(
                    "The browser has not reported which tab the UI is loaded in");
        }
        Map<String, BrowserTab> tabs = getOrCreateRegistry(session).tabs;
        tab = tabs.get(windowName);
        if (tab != null) {
            ComponentUtil.setData(ui, BrowserTab.class, tab);
            return tab;
        }
        tab = new BrowserTab(session, windowName,
                ui.getInternals().getLastHeartbeatTimestamp());
        tabs.put(windowName, tab);
        ComponentUtil.setData(ui, BrowserTab.class, tab);
        VaadinService service = session.getService();
        service.getEventBus()
                .fireEvent(new BrowserTabInitEvent(tab, ui, service));
        return tab;
    }

    /**
     * Connects a new UI to its browser tab, if the browser has already reported
     * the window name of the UI. Uses the existing browser tab with that window
     * name, or creates one and notifies the {@link BrowserTabInitListener}s.
     * Does nothing if the window name is not known yet.
     *
     * @param ui
     *            the UI that was just created, not {@code null}
     * @see #get(UI)
     */
    static void connectIfWindowNameKnown(UI ui) {
        if (getWindowName(ui) != null) {
            get(ui);
        }
    }

    /**
     * Gets the id of this browser tab. The id is unique among the browser tabs
     * of the session and stays the same for the lifetime of the browser tab.
     * Treat it as an opaque value.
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
     */
    public void setAttribute(String name, @Nullable Object value) {
        Objects.requireNonNull(name, "Attribute name can not be null");
        session.checkHasLock();
        if (value == null) {
            attributes.remove(name);
        } else {
            attributes.put(name, value);
        }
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
     */
    public @Nullable Object getAttribute(String name) {
        Objects.requireNonNull(name, "Attribute name can not be null");
        session.checkHasLock();
        return attributes.get(name);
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
     */
    public <T> @Nullable T getAttribute(Class<T> type) {
        Objects.requireNonNull(type, "Attribute type can not be null");
        return type.cast(getAttribute(type.getName()));
    }

    /**
     * Adds a listener that is run when this browser tab is destroyed: when its
     * last UI was closed and no new UI was loaded in the tab in time, when none
     * of its UIs has been active for the heartbeat timeout, or when the session
     * is destroyed. The listener receives the destroyed browser tab, whose
     * attributes can still be read while the listeners run. They are removed
     * after that. Use the given browser tab rather than the browser tab of the
     * current UI. The listener runs during a request of another browser tab, or
     * while the session is destroyed, so the current UI, if any, belongs to
     * another browser tab.
     * <p>
     * The listener runs with the session lock held.
     *
     * @param listener
     *            the listener to add, not {@code null}
     * @return a handle for removing the listener
     */
    public Registration addDestroyListener(
            SerializableConsumer<BrowserTab> listener) {
        Objects.requireNonNull(listener, "Listener can not be null");
        session.checkHasLock();
        destroyListeners.add(listener);
        return () -> destroyListeners.remove(listener);
    }

    /**
     * Destroys the browser tabs of the given session that have no UI in the
     * session, and either have not been active for the given time or whose last
     * UI was closed longer ago than the given grace period. Also records the
     * last heartbeat of the UIs in the session for their browser tabs, and when
     * the last UI of a browser tab was first found closed. Call this before
     * closed UIs are removed from the session. Their last heartbeat then counts
     * for their browser tab, and a browser tab whose last UI is closed is
     * destroyed only in a later call, after the UI was detached.
     *
     * @param session
     *            the session to clean up, locked
     * @param timeoutMillis
     *            the time without activity after which a browser tab is
     *            destroyed, or a negative number to keep browser tabs until the
     *            session is destroyed
     * @param closedGraceMillis
     *            the time after the last UI of a browser tab was closed, during
     *            which a new UI can still continue the browser tab
     * @param now
     *            the current time in milliseconds
     */
    static void destroyInactiveTabs(VaadinSession session, long timeoutMillis,
            long closedGraceMillis, long now) {
        Registry registry = session.getAttribute(Registry.class);
        if (registry == null || timeoutMillis < 0) {
            return;
        }
        // Tabs with a UI in the session, and those of them with an open UI
        Set<BrowserTab> tabsWithUI = new HashSet<>();
        Set<BrowserTab> openTabs = new HashSet<>();
        for (UI ui : session.getUIs()) {
            BrowserTab tab = ComponentUtil.getData(ui, BrowserTab.class);
            if (tab != null) {
                tab.lastActiveTimestamp = Math.max(tab.lastActiveTimestamp,
                        ui.getInternals().getLastHeartbeatTimestamp());
                tabsWithUI.add(tab);
                if (!ui.isClosing()) {
                    openTabs.add(tab);
                }
            }
        }
        for (BrowserTab tab : new ArrayList<>(registry.tabs.values())) {
            if (openTabs.contains(tab)) {
                tab.closedTimestamp = -1;
            } else if (tab.closedTimestamp < 0 && tabsWithUI.contains(tab)) {
                tab.closedTimestamp = now;
            }
            boolean inactive = now - tab.lastActiveTimestamp >= timeoutMillis;
            boolean closed = tab.closedTimestamp >= 0
                    && now - tab.closedTimestamp >= closedGraceMillis;
            if (!tabsWithUI.contains(tab) && (inactive || closed)) {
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
        for (SerializableConsumer<BrowserTab> listener : new ArrayList<>(
                destroyListeners)) {
            try {
                listener.accept(this);
            } catch (Exception e) {
                session.getErrorHandler().error(new ErrorEvent(e));
            }
        }
        destroyListeners.clear();
        attributes.clear();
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
        // Browser tabs by id, which is the window name
        private final Map<String, BrowserTab> tabs = new LinkedHashMap<>();
    }
}
