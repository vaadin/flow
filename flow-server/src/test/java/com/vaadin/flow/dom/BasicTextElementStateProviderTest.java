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

import com.vaadin.flow.dom.impl.BasicTextElementStateProvider;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.nodefeature.TextNodeMap;

import static org.junit.jupiter.api.Assertions.assertTrue;

class BasicTextElementStateProviderTest {

    @Test
    void createStateNode_stateNodeHasRequiredElementDataFeature() {
        StateNode stateNode = BasicTextElementStateProvider
                .createStateNode("foo");
        assertTrue(stateNode.isReportedFeature(TextNodeMap.class));
    }
}
