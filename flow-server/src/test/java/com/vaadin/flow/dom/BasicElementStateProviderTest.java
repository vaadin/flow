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
package com.vaadin.flow.dom;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.NodeVisitor.ElementType;
import com.vaadin.flow.dom.impl.AbstractNodeStateProvider.AttachExistingElementJs;
import com.vaadin.flow.dom.impl.BasicElementStateProvider;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.nodefeature.AttachExistingElementFeature;
import com.vaadin.flow.internal.nodefeature.ElementChildrenList;
import com.vaadin.flow.internal.nodefeature.ElementData;
import com.vaadin.flow.internal.nodefeature.NodeFeature;
import com.vaadin.flow.internal.nodefeature.NodeProperties;
import com.vaadin.flow.internal.nodefeature.ShadowRootData;
import com.vaadin.flow.internal.nodefeature.VirtualChildrenList;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BasicElementStateProviderTest {

    @Test
    void supportsSelfCreatedNode() {
        BasicElementStateProvider provider = BasicElementStateProvider.get();
        StateNode node = BasicElementStateProvider.createStateNode("foo");
        assertTrue(provider.supports(node));
    }

    @Test
    void doesNotSupportEmptyNode() {
        BasicElementStateProvider provider = BasicElementStateProvider.get();
        assertFalse(provider.supports(new StateNode()));
    }

    @Test
    void supportsUIRootNode() {
        BasicElementStateProvider provider = BasicElementStateProvider.get();
        UI ui = new UI() {

            @Override
            protected void init(VaadinRequest request) {

            }
        };
        StateNode rootNode = ui.getInternals().getStateTree().getRootNode();
        assertTrue(provider.supports(rootNode));

    }

    @Test
    void getParent_parentNodeIsNull_parentIsNull() {
        Element div = ElementFactory.createDiv();
        assertNull(BasicElementStateProvider.get().getParent(div.getNode()));
    }

    @Test
    void getParent_parentNodeIsNotNull_parentIsNotNull() {
        Element parent = ElementFactory.createDiv();
        Element child = ElementFactory.createDiv();
        parent.appendChild(child);
        assertEquals(parent,
                BasicElementStateProvider.get().getParent(child.getNode()));
    }

    @Test
    void getParent_parentNodeIsShadowRootNode_parentIsShadowRoot() {
        ShadowRoot parent = ElementFactory.createDiv().attachShadow();
        Element child = ElementFactory.createDiv();
        parent.appendChild(child);
        assertEquals(parent,
                BasicElementStateProvider.get().getParent(child.getNode()));
    }

    @Test
    void attachExistingElement_hiddenParent_asksTheClientAnyway() {
        MockUI ui = new MockUI();
        Element parent = ElementFactory.createDiv();
        ui.getElement().appendChild(parent);
        parent.setVisible(false);

        BasicElementStateProvider.get().attachExistingElement(parent.getNode(),
                "label", null, child -> {
                });
        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        assertEquals(List.of("attachExistingElement"),
                ui.getInternals().dumpPendingJavaScriptInvocations().stream()
                        .map(invocation -> invocation.getInvocation()
                                .getJsCall().methodName())
                        .toList(),
                "the server waits for the answer, so the call must not wait for the parent to be shown");
    }

    @Test
    void attachExistingElement_asksTheClientWithTheProposedNode() {
        MockUI ui = new MockUI();
        Element parent = ElementFactory.createDiv();
        Element previousSibling = ElementFactory.createSpan();
        parent.appendChild(previousSibling);
        ui.getElement().appendChild(parent);
        ChildElementConsumer callback = child -> {
        };

        BasicElementStateProvider.get().attachExistingElement(parent.getNode(),
                "label", previousSibling, callback);
        ui.getInternals().getStateTree().runExecutionsBeforeClientResponse();

        List<JsCall> calls = ui.getInternals()
                .dumpPendingJavaScriptInvocations().stream()
                .map(invocation -> invocation.getInvocation().getJsCall())
                .toList();
        assertEquals(1, calls.size());
        JsCall call = calls.get(0);
        assertEquals(AttachExistingElementJs.class, call.definitionType());
        assertEquals("attachExistingElement", call.methodName());
        assertEquals(List.of(parent, previousSibling, "label"),
                call.arguments().subList(0, 3));
        // The client reports back for the node that was registered to stand
        // for the element it finds
        AttachExistingElementFeature feature = parent.getNode()
                .getFeature(AttachExistingElementFeature.class);
        List<StateNode> registered = new ArrayList<>();
        feature.forEachChild(registered::add);
        assertEquals(1, registered.size());
        assertEquals(registered.get(0).getId(), call.arguments().get(3));
        assertSame(callback, feature.getCallback(registered.get(0)));
    }

    @Test
    void createStateNode_stateNodeHasRequiredElementDataFeature() {
        StateNode stateNode = BasicElementStateProvider.createStateNode("div");
        assertTrue(stateNode.isReportedFeature(ElementData.class));
    }

    @Test
    void visitOnlyNode_hasDescendants_nodeVisitedAndNoDescendantsVisited() {
        TestNodeVisitor visitor = new TestNodeVisitor(false);

        Map<Node<?>, ElementType> map = new HashMap<>();

        Element subject = createHierarchy(map);

        BasicElementStateProvider.get().visit(subject.getNode(), visitor);

        assertEquals(1, visitor.getVisited().size());
        assertEquals(subject, visitor.getVisited().keySet().iterator().next());
        assertEquals(ElementType.REGULAR,
                visitor.getVisited().values().iterator().next());
    }

    @Test
    void visitOnlyNode_hasDescendants_nodeAndDescendatnsAreVisited() {
        TestNodeVisitor visitor = new TestNodeVisitor(true);

        Map<Node<?>, ElementType> map = new HashMap<>();

        Element subject = createHierarchy(map);

        BasicElementStateProvider.get().visit(subject.getNode(), visitor);

        assertTrue(map.size() > 1);

        assertEquals(map, visitor.getVisited(),
                "The collected descendants doesn't match expected descendatns");
    }

    @Test
    void visitNode_noChildren_featuresNotInitialized() {
        Element element = ElementFactory.createDiv();

        assertNoChildFeatures(element);

        element.accept(new TestNodeVisitor(true));

        assertNoChildFeatures(element);
    }

    public static void assertNoChildFeatures(Element element) {
        assertFalse(isFeatureInitialized(element, ElementChildrenList.class),
                "Node should not have a children list feature");
        assertFalse(isFeatureInitialized(element, VirtualChildrenList.class),
                "Node should not have a virtual children list feature");
        assertFalse(isFeatureInitialized(element, ShadowRootData.class),
                "Node should not have a shadow root feature");
    }

    @Test
    void setVisible() {
        Element element = ElementFactory.createDiv();

        assertTrue(element.getNode().getFeature(ElementData.class).isVisible());

        BasicElementStateProvider.get().setVisible(element.getNode(), true);

        assertTrue(element.getNode().getFeature(ElementData.class).isVisible());

        BasicElementStateProvider.get().setVisible(element.getNode(), false);

        assertFalse(
                element.getNode().getFeature(ElementData.class).isVisible());

    }

    private static boolean isFeatureInitialized(Element element,
            Class<? extends NodeFeature> featureType) {
        return element.getNode().getFeatureIfInitialized(featureType)
                .isPresent();
    }

    private Element createHierarchy(Map<Node<?>, ElementType> map) {
        Element root = ElementFactory.createDiv();

        map.put(root, ElementType.REGULAR);

        ShadowRoot shadowRoot = root.attachShadow();

        map.put(shadowRoot, null);

        Element shadowChild = ElementFactory.createAnchor();
        Element shadowVirtualChild = ElementFactory.createBr();
        shadowRoot.appendChild(shadowChild);
        shadowRoot.appendVirtualChild(shadowVirtualChild);

        map.put(shadowChild, ElementType.REGULAR);
        map.put(shadowVirtualChild, ElementType.VIRTUAL);

        Element child = ElementFactory.createDiv();

        root.appendChild(child);

        map.put(child, ElementType.REGULAR);

        Element virtualChild = ElementFactory.createDiv();

        root.appendVirtualChild(virtualChild);

        map.put(virtualChild, ElementType.VIRTUAL);

        Element virtualGrandChild = ElementFactory.createDiv();

        child.getStateProvider().appendVirtualChild(child.getNode(),
                virtualGrandChild, NodeProperties.INJECT_BY_ID, "id");

        map.put(virtualGrandChild, ElementType.VIRTUAL_ATTACHED);

        return root;
    }
}
