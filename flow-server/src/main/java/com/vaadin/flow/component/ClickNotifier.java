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
package com.vaadin.flow.component;

import java.io.Serializable;

import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.shared.Registration;

/**
 * Mixin interface for components that support adding click listeners to the
 * their root elements.
 *
 * @param <T>
 *            the type of the component returned at the
 *            {@link ClickEvent#getSource()}
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public interface ClickNotifier<T extends Component> extends Serializable {
    /**
     * Adds a click listener to this component.
     *
     * @param listener
     *            the listener to add, not <code>null</code>
     * @return a handle that can be used for removing the listener
     */
    default Registration addClickListener(
            ComponentEventListener<ClickEvent<T>> listener) {
        if (this instanceof Component) {
            return ComponentUtil.addListener((Component) this, ClickEvent.class,
                    (ComponentEventListener) listener);
        } else {
            throw new IllegalStateException(String.format(
                    "The class '%s' doesn't extend '%s'. "
                            + "Make your implementation for the method '%s'.",
                    getClass().getName(), Component.class.getSimpleName(),
                    "addClickListener"));
        }
    }

    /**
     * Adds a double click listener to this component.
     *
     * @param listener
     *            the listener to add, not <code>null</code>
     * @return a handle that can be used for removing the listener
     * @since 24.1
     */
    default Registration addDoubleClickListener(
            ComponentEventListener<ClickEvent<T>> listener) {
        if (this instanceof Component) {
            return ComponentUtil.addListener((Component) this, ClickEvent.class,
                    (ComponentEventListener) listener,
                    d -> d.setFilterExpression(
                            JsSnippets.of(ClickFiltersJs.class)
                                    .isClickCountBetween(2, 2)));
        } else {
            throw new IllegalStateException(String.format(
                    "The class '%s' doesn't extend '%s'. "
                            + "Make your implementation for the method '%s'.",
                    getClass().getName(), Component.class.getSimpleName(),
                    "addDoubleClickListener"));
        }
    }

    /**
     * Adds a single click listener to this component.
     *
     * @param listener
     *            the listener to add, not <code>null</code>
     * @return a handle that can be used for removing the listener
     * @since 24.1
     */
    default Registration addSingleClickListener(
            ComponentEventListener<ClickEvent<T>> listener) {
        if (this instanceof Component) {
            // If JavaScript click() function was used detail is < 1
            return ComponentUtil.addListener((Component) this, ClickEvent.class,
                    (ComponentEventListener) listener,
                    d -> d.setFilterExpression(
                            JsSnippets.of(ClickFiltersJs.class)
                                    .isClickCountBetween(0, 1)));
        } else {
            throw new IllegalStateException(String.format(
                    "The class '%s' doesn't extend '%s'. "
                            + "Make your implementation for the method '%s'.",
                    getClass().getName(), Component.class.getSimpleName(),
                    "addSingleClickListener"));
        }
    }

    /**
     * Adds a shortcut which 'clicks' the {@link Component} which implements
     * {@link ClickNotifier} interface. The shortcut's event listener is in
     * global scope and the shortcut's lifecycle is tied to {@code this}
     * component.
     * <p>
     * Use the returned {@link ShortcutRegistration} to fluently configure the
     * shortcut.
     * <p>
     * By default, the returned {@code ShortcutRegistration} allows browser's
     * default behavior, unlike other {@code ShortcutRegistrations}. This is
     * used to make sure that value synchronization of input fields is not
     * blocked for the shortcut key (e.g. Enter key). To change this behavior,
     * call {@link ShortcutRegistration#setBrowserDefaultAllowed(boolean)}.
     * <p>
     * Before the shortcut is sent to the server, a {@code vaadin-sync} DOM
     * event is fired on the focused element, so that a field which sends its
     * value only on change or blur can send it before the click event handler
     * is executed (e.g. when Enter key saves a form). For a field that does not
     * synchronize its value on that event,
     * {@link ShortcutRegistration#resetFocusOnActiveElement()} resets focus on
     * the active element before triggering the click event handler, which
     * commits the value by blurring the field.
     *
     * @param key
     *            primary {@link Key} used to trigger the shortcut. Cannot be
     *            null.
     * @param keyModifiers
     *            {@link KeyModifier KeyModifiers} that need to be pressed along
     *            with the {@code key} for the shortcut to trigger
     * @return {@link ShortcutRegistration} for configuring the shortcut and
     *         removing
     * @since 1.3
     */
    default ShortcutRegistration addClickShortcut(Key key,
            KeyModifier... keyModifiers) {
        if (!(this instanceof Component)) {
            throw new IllegalStateException(String.format(
                    "The class '%s' doesn't extend '%s'. "
                            + "Make your implementation for the method '%s'.",
                    getClass().getName(), Component.class.getSimpleName(),
                    "addClickShortcut(Key, KeyModifier...)"));
        }

        if (key == null) {
            throw new IllegalArgumentException(
                    String.format(Shortcuts.NULL, "key"));
        }

        final Component thisComponent = (Component) this;

        return new ShortcutRegistration(thisComponent,
                () -> new Component[] { thisComponent.getUIOrThrow() },
                event -> ComponentUtil.fireEvent(thisComponent,
                        new ClickEvent<>(thisComponent)),
                key).withModifiers(keyModifiers).allowBrowserDefault();
    }

    /**
     * The click count filters of {@link ClickNotifier}, as JavaScript snippets
     * for {@link JsSnippets#of(Class)}, so that the browser does not compile
     * them from a string.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     */
    @JsDefinition
    interface ClickFiltersJs extends JsSnippets {

        /**
         * Accepts a click whose click count, the <code>detail</code> of the
         * event, is within the given range.
         *
         * @param min
         *            the lowest click count to accept
         * @param max
         *            the highest click count to accept
         * @return the filter, not <code>null</code>
         */
        @JsExpression("return event.detail >= $0 && event.detail <= $1;")
        DomEventFilter isClickCountBetween(int min, int max);
    }
}
