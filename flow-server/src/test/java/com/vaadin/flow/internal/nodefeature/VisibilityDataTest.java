/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.vaadin.flow.internal.StateNode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VisibilityDataTest {

    @Test
    void setVisible() {
        StateNode node = new StateNode(ElementData.class);
        ElementData data = node.getFeature(ElementData.class);

        assertNull(data.get(NodeProperties.VISIBLE));
        assertTrue(data.isVisible());

        data.put(NodeProperties.VISIBLE, true);
        assertTrue(data.isVisible());

        data.put(NodeProperties.VISIBLE, false);
        assertFalse(data.isVisible());
    }

    @Test
    void allowsChanges_delegateToIsVisible() {
        ElementData data = Mockito.mock(ElementData.class);

        Mockito.doCallRealMethod().when(data).allowsChanges();

        Mockito.when(data.isVisible()).thenReturn(true);

        assertTrue(data.allowsChanges());

        Mockito.when(data.isVisible()).thenReturn(false);

        assertFalse(data.allowsChanges());
    }
}
