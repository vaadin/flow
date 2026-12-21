/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.dom;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.dom.impl.ShadowRootStateProvider;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.nodefeature.ShadowRootData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShadowRootStateProviderTest {

    @Test
    void supportsSelfCreatedNode() {
        ShadowRootStateProvider provider = ShadowRootStateProvider.get();
        StateNode node = new StateNode(ShadowRootData.class);
        StateNode shadowRoot = provider.createShadowRootNode(node);
        assertTrue(provider.supports(shadowRoot));
    }

    @Test
    void doesNotSupportEmptyNode() {
        ShadowRootStateProvider provider = ShadowRootStateProvider.get();
        assertFalse(provider.supports(new StateNode()));
    }

    @Test
    void createShadowRootNode_originalNodeIsInitialized() {
        ShadowRootStateProvider provider = ShadowRootStateProvider.get();
        StateNode node = new StateNode(ShadowRootData.class);
        StateNode shadowRoot = provider.createShadowRootNode(node);
        assertEquals(shadowRoot,
                node.getFeature(ShadowRootData.class).getShadowRoot());
    }

    @Test
    void getParent_parentIsHostElement() {
        ShadowRootStateProvider provider = ShadowRootStateProvider.get();
        StateNode node = new StateNode(ShadowRootData.class);
        StateNode shadowRoot = provider.createShadowRootNode(node);
        assertEquals(node, shadowRoot.getParent());
    }

}
