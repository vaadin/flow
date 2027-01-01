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

import com.vaadin.flow.component.internal.AbstractAttachDetachEvent;
import com.vaadin.flow.internal.NodeOwner;
import com.vaadin.flow.internal.StateTree;

/**
 * Event fired before a {@link Component} is detached from the UI.
 * <p>
 * When a hierarchy of components is being detached, this event is fired
 * child-first.
 *
 * @since 1.0
 */
public class DetachEvent extends AbstractAttachDetachEvent {

    /**
     * Creates a new detach event with the given component as source.
     *
     * @param source
     *            the component that was detached
     */
    public DetachEvent(Component source) {
        super(source);
    }

    /**
     * Gets the UI the component is being detached from.
     * <p>
     * The UI is also returned when another detach listener has already removed
     * the component from its parent. In that case {@link Component#getUI()}
     * returns an empty optional.
     *
     * @return the UI the component is being detached from
     * @throws IllegalStateException
     *             if the component does not belong to any UI
     */
    @Override
    public UI getUI() {
        return getSource().getUI().orElseGet(() -> {
            // The component may already have been removed from its parent by
            // another detach listener while the original subtree detach event
            // is still being dispatched. The state node still belongs to the
            // same state tree, so use that to resolve the UI.
            NodeOwner owner = getSource().getElement().getNode().getOwner();
            if (owner instanceof StateTree tree) {
                return tree.getUI();
            }
            return super.getUI();
        });
    }

}
