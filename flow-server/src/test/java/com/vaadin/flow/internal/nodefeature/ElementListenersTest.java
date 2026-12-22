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
package com.vaadin.flow.internal.nodefeature;

import java.io.Serializable;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.apache.commons.lang3.SerializationUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.dom.DebouncePhase;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomEventFilter;
import com.vaadin.flow.dom.DomEventListener;
import com.vaadin.flow.dom.DomListenerRegistration;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.internal.ConstantPool;
import com.vaadin.flow.internal.ConstantPoolKey;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.ParameterizedConstantPoolKey;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.internal.change.MapPutChange;
import com.vaadin.flow.internal.change.NodeChange;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.shared.Registration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class ElementListenersTest
        extends AbstractNodeFeatureTest<ElementListenerMap> {
    private static final DomEventListener noOp = e -> {
        // no op
    };

    private ElementListenerMap ns;

    @BeforeEach
    void init() {
        ns = createFeature();
    }

    @Test
    void addedListenerGetsEvent() {

        AtomicInteger eventCount = new AtomicInteger();

        Registration handle = ns.add("foo", e -> eventCount.incrementAndGet());

        assertEquals(0, eventCount.get());

        ns.fireEvent(createEvent("foo"));

        assertEquals(1, eventCount.get());

        handle.remove();

        ns.fireEvent(createEvent("foo"));

        assertEquals(1, eventCount.get());
    }

    @Test
    void eventNameInClientData() {
        assertFalse(ns.contains("foo"));

        Registration handle = ns.add("foo", noOp);

        assertEquals(0, getExpressions("foo").size());

        handle.remove();

        assertFalse(ns.contains("foo"));
    }

    @Test
    void addAndRemoveEventData() {
        ns.add("eventType", noOp).addEventData("data1").addEventData("data2");

        Set<String> expressions = getExpressions("eventType");
        assertTrue(expressions.contains("data1"));
        assertTrue(expressions.contains("data2"));
        assertFalse(expressions.contains("data3"));

        Registration handle = ns.add("eventType", new DomEventListener() {
            /*
             * Can't use the existing noOp instance since there would then not
             * be any listeners left after calling remove()
             */

            @Override
            public void handleEvent(DomEvent event) {
                // no op
            }
        }).addEventData("data3");

        expressions = getExpressions("eventType");
        assertTrue(expressions.contains("data1"));
        assertTrue(expressions.contains("data2"));
        assertTrue(expressions.contains("data3"));

        handle.remove();

        expressions = getExpressions("eventType");
        assertTrue(expressions.contains("data1"));
        assertTrue(expressions.contains("data2"));
        // due to fix to #5090, data3 won't be present after removal
        assertFalse(expressions.contains("data3"));
    }

    @Test
    void addEventDataWithoutContentSecurityPolicyReport_addsKeysLikeAddEventData() {
        DomListenerRegistration registration = ns.add("eventType", noOp)
                .addEventData("data1");

        ElementListenerMap.addEventDataWithoutContentSecurityPolicyReport(
                registration, List.of("data1", "data2"));

        assertEquals(Set.of("data1", "data2"), getExpressions("eventType"));
    }

    @Test
    void addEventDataList_existingExpressions_merged() {
        DomListenerRegistration registration = ns.add("eventType", noOp)
                .addEventData("data1");

        ElementListenerMap.addEventData(registration,
                List.of("data1", "data2"));

        assertEquals(Set.of("data1", "data2"), getExpressions("eventType"));
    }

    @Test
    void addEventDataList_nullExpression_throws() {
        DomListenerRegistration registration = ns.add("eventType", noOp);
        List<String> eventData = Arrays.asList("data1", null);

        assertThrows(IllegalArgumentException.class,
                () -> ElementListenerMap.addEventData(registration, eventData));
    }

    @Test
    void defaultMethods_otherRegistration_addEachWithAddEventData() {
        DomListenerRegistration registration = mock(
                DomListenerRegistration.class, CALLS_REAL_METHODS);

        registration.preventDefault().synchronizeProperty("value");

        verify(registration)
                .addEventData(JsonConstants.EVENT_DATA_PREVENT_DEFAULT);
        verify(registration).addEventData(
                JsonConstants.SYNCHRONIZE_PROPERTY_TOKEN + "value");
    }

    @Test
    void addEventDataPath_propertyPath_addedWithPathAsKey() {
        ns.add("eventType", noOp).addEventDataPath("event.detail?.itemKey")
                .addEventDataPath("element");

        assertEquals(Set.of("event.detail?.itemKey", "element"),
                getExpressions("eventType"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "event.x * 2", "event.composedPath()[0]",
            "window.location", "event.", "event..x", "detail.value", "" })
    void addEventDataPath_notPropertyPath_throwsWithoutAdding(String path) {
        DomListenerRegistration registration = ns.add("eventType", noOp);

        assertThrows(IllegalArgumentException.class,
                () -> registration.addEventDataPath(path));
        assertThrows(IllegalArgumentException.class,
                () -> registration.addEventDataElementPath(path));
        assertEquals(Set.of(), getExpressions("eventType"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "event.x * 2", "event.composedPath()[0]",
            "window.location", "event.", "event..x", "detail.value", "" })
    void setFilterByProperty_notPropertyPath_throwsAndKeepsPreviousFilter(
            String path) {
        DomListenerRegistration registration = ns.add("eventType", noOp)
                .setFilterByProperty("event.isTrusted");

        assertThrows(IllegalArgumentException.class,
                () -> registration.setFilterByProperty(path));
        assertEquals("event.isTrusted", registration.getFilter());
        assertEquals(Set.of("event.isTrusted"), getExpressions("eventType"));
    }

    @Test
    void setFilterByProperty_propertyPath_replacesFilterAndNullClears() {
        DomListenerRegistration registration = ns.add("keydown", noOp)
                .setFilterExpression(JS.isKey("Enter"))
                .setFilterByProperty("event.key?.length");

        assertEquals("event.key?.length", registration.getFilter());
        assertEquals(List.of("event.key?.length"),
                JacksonUtils.getKeys(eventSettings(ns, "keydown")));

        registration.setFilterByProperty(null);

        assertNull(registration.getFilter());
        assertEquals(List.of(),
                JacksonUtils.getKeys(eventSettings(ns, "keydown")));
    }

    @Test
    void settingsAreOnlyUpdated_should_ListenersSharingTheTypeOfRemovedListenerExist() {
        ns = spy(createFeature());
        DomEventListener del1 = event -> {
        };
        DomEventListener del2 = event -> {
        };
        DomEventListener del3 = event -> {
        };
        Registration handle1 = ns.add("eventType", del1).addEventData("data1");
        Registration handle2 = ns.add("eventType", del2).addEventData("data2");
        Registration handle3 = ns.add("eventTypeOther", del3)
                .addEventData("data3");
        reset(ns);

        Set<String> expressions = getExpressions("eventType");
        expressions.addAll(getExpressions("eventTypeOther"));

        assertTrue(expressions.contains("data1"));
        assertTrue(expressions.contains("data2"));
        assertTrue(expressions.contains("data3"));

        handle1.remove();

        verify(ns, times(1)).put(eq("eventType"), any(Serializable.class));

        expressions = getExpressions("eventType");
        expressions.addAll(getExpressions("eventTypeOther"));

        assertFalse(expressions.contains("data1"));
        assertTrue(expressions.contains("data2"));
        assertTrue(expressions.contains("data3"));

        handle2.remove();
        // updating settings does not take place a second time
        verify(ns, times(1)).put(eq("eventType"), any(Serializable.class));

        expressions = getExpressions("eventType");
        expressions.addAll(getExpressions("eventTypeOther"));

        assertFalse(expressions.contains("data1"));
        assertFalse(expressions.contains("data2"));
        assertTrue(expressions.contains("data3"));
    }

    @Test
    void addingRemovingAndAddingListenerOfTheSameType() {
        DomEventListener del1 = event -> {
        };
        DomEventListener del2 = event -> {
        };
        Registration handle = ns.add("eventType", del1).addEventData("data1");

        Set<String> expressions = getExpressions("eventType");
        assertTrue(expressions.contains("data1"));

        handle.remove();
        expressions = getExpressions("eventType");
        assertFalse(expressions.contains("data1"));

        // re-add a listener for "eventType", using different eventData
        handle = ns.add("eventType", del2).addEventData("data2");
        expressions = getExpressions("eventType");
        assertFalse(expressions.contains("data1"));
        assertTrue(expressions.contains("data2"));

        handle.remove();
        expressions = getExpressions("eventType");
        assertFalse(expressions.contains("data1"));
        assertFalse(expressions.contains("data2"));
    }

    @Test
    void collectChanges_settingsChangedAfterEarlierSend_updatedSettingsSent() {
        DomListenerRegistration registration = ns.add("eventType", noOp);
        assertFalse(collectEventSettings("eventType").has("data1"));

        registration.addEventData("data1");
        registration.debounce(100);

        ObjectNode settings = collectEventSettings("eventType");

        assertTrue(settings.has("data1"));
        assertTrue(settings.has(ElementListenerMap.ALWAYS_TRUE_FILTER));
        assertEquals(100, settings.get(ElementListenerMap.ALWAYS_TRUE_FILTER)
                .get(0).get(0).intValue());
    }

    @Test
    void collectChanges_settingsSentOncePerRoundtripAndOnlyForChangedType() {
        DomListenerRegistration registration = ns.add("eventType", noOp);
        ns.add("otherType", noOp);
        registration.addEventData("data1");
        registration.addEventData("data2");
        registration.setFilter("filter");
        registration.debounce(100);

        List<NodeChange> changes = collectChanges(ns);
        assertEquals(2, changes.size());
        assertEquals(Set.of("eventType", "otherType"),
                changes.stream().map(change -> ((MapPutChange) change).getKey())
                        .collect(Collectors.toSet()));
        ObjectNode settings = changes.stream().map(MapPutChange.class::cast)
                .filter(change -> "eventType".equals(change.getKey()))
                .map(ElementListenersTest::exportSettings).findFirst()
                .orElseThrow();
        assertTrue(settings.has("data1"));
        assertTrue(settings.has("data2"));
        assertEquals(100, settings.get("filter").get(0).get(0).intValue());

        assertEquals(List.of(), collectChanges(ns));

        registration.addEventData("data3");
        assertTrue(collectEventSettings("eventType").has("data3"));

        assertEquals(List.of(), collectChanges(ns));
    }

    @Test
    void generateChangesFromEmpty_settingsSentAgain() {
        ns.add("eventType", noOp).addEventData("data1");
        ObjectNode initialSettings = collectEventSettings("eventType");

        ns.generateChangesFromEmpty();

        assertEquals(initialSettings, collectEventSettings("eventType"));
    }

    @Test
    void eventDataInEvent() {
        AtomicReference<JsonNode> eventDataReference = new AtomicReference<>();
        ns.add("foo", e -> {
            assertNull(eventDataReference.get());
            eventDataReference.set(e.getEventData());
        });

        assertNull(eventDataReference.get());

        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put("baz", true);
        ns.fireEvent(new DomEvent(new Element("element"), "foo", eventData));

        JsonNode capturedJson = eventDataReference.get();
        assertNotNull(capturedJson);

        assertEquals(1, JacksonUtils.getKeys(capturedJson).size());
        assertEquals("true", capturedJson.get("baz").toString());
    }

    @JsDefinition
    public interface EventJs extends JsSnippets {
        @JsExpression("return element.closest($0).tagName;")
        DomEventData<String> closestTag(String selector);

        @JsExpression("return event.key === $0;")
        DomEventFilter isKey(String key);

        @JsExpression("return $0;")
        DomEventData<Object> echo(Object value);

        @JsExpression("return [];")
        DomEventData<List<Point>> points();

        @JsExpression("return event.composedPath()[0];")
        DomEventData<Element> originalTarget();
    }

    public record Point(int x, int y) {
    }

    private static final EventJs JS = JsSnippets.of(EventJs.class);

    @Test
    void addDeclaredEventData_valueReadThroughEventData() {
        AtomicReference<DomEvent> eventReference = new AtomicReference<>();
        ns.add("foo", eventReference::set)
                .addEventData(JS.closestTag(".container"));

        // No expression is sent for the client to compile
        assertEquals(Collections.emptySet(), getExpressions("foo"));

        // The key contains neither the expression nor the capture
        String key = ElementListenerMap
                .getEventDataKey(JS.closestTag(".container"));
        assertTrue(key.startsWith("@"));
        assertFalse(key.contains("closest"));
        assertFalse(key.contains(".container"));

        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put(key, "DIV");
        ns.fireEvent(new DomEvent(new Element("element"), "foo", fromClient));

        // Read through an equal snippet: with plain captures, the key is made
        // from the function and the values, not from the instance
        DomEvent event = eventReference.get();
        assertEquals("DIV", event.getEventData(JS.closestTag(".container")));
        assertNull(event.getEventData(JS.closestTag(".other")));
    }

    @Test
    void declaredEventData_readAsDeclaredGenericType() {
        ObjectNode fromClient = JacksonUtils.createObjectNode();
        ObjectNode point = fromClient
                .putArray(ElementListenerMap.getEventDataKey(JS.points()))
                .addObject();
        point.put("x", 1);
        point.put("y", 2);

        DomEvent event = new DomEvent(new Element("element"), "foo",
                fromClient);

        assertEquals(List.of(new Point(1, 2)), event.getEventData(JS.points()));
    }

    @Test
    void declaredEventData_valueOfAnotherType_throws() {
        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put(ElementListenerMap.getEventDataKey(JS.points()),
                "not a list");
        DomEvent event = new DomEvent(new Element("element"), "foo",
                fromClient);
        DomEventData<List<Point>> points = JS.points();

        assertThrows(IllegalArgumentException.class,
                () -> event.getEventData(points));
    }

    @Test
    void declaredSnippet_settingsNameTheFunctionOfTheBundle() throws Exception {
        ns.add("foo", noOp).addEventData(JS.closestTag(".container"));

        JsonNode settings = eventSettings(ns, "foo").get(ElementListenerMap
                .getEventDataKey(JS.closestTag(".container")));

        assertEquals(
                JsCall.functionId(
                        EventJs.class.getMethod("closestTag", String.class)),
                settings.get(JsonConstants.EVENT_SETTINGS_FUNCTION).asString());
        assertEquals("false",
                settings.get(JsonConstants.EVENT_SETTINGS_DEBOUNCE).toString());
        assertEquals("[\".container\"]",
                settings.get(JsonConstants.EVENT_SETTINGS_CAPTURES).toString());
        assertFalse(settings.has(JsonConstants.EVENT_SETTINGS_SIDE_EFFECT));
        assertFalse(settings.has(JsonConstants.EVENT_SETTINGS_MAP_ELEMENT));
    }

    @Test
    void declaredElementEventData_settingsMapElement() {
        ns.add("foo", noOp).addEventData(JS.originalTarget());

        JsonNode settings = eventSettings(ns, "foo")
                .get(ElementListenerMap.getEventDataKey(JS.originalTarget()));

        assertTrue(settings.get(JsonConstants.EVENT_SETTINGS_MAP_ELEMENT)
                .asBoolean());
    }

    @Test
    void declaredElementEventData_nodeIdMappedToElement() {
        Element parent = new Element("parent");
        Element child = new Element("child");
        Element sibling = new Element("sibling");
        parent.appendChild(child);
        new StateTree(new UI().getInternals(), ElementChildrenList.class)
                .getUI().getElement().appendChild(parent, sibling);
        DomEventData<Element> target = JS.originalTarget();
        String key = ElementListenerMap.getEventDataKey(target);

        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put(key, child.getNode().getId());
        DomEvent event = new DomEvent(parent, "click", fromClient);
        assertEquals(Optional.of(child), event.getEventDataElement(target));
        assertEquals(child, event.getEventData(target));

        // Also an element outside of the source element
        fromClient.put(key, sibling.getNode().getId());
        assertEquals(Optional.of(sibling),
                new DomEvent(parent, "click", fromClient)
                        .getEventDataElement(target));

        // No state node
        fromClient.put(key, -1);
        assertEquals(Optional.empty(), new DomEvent(parent, "click", fromClient)
                .getEventDataElement(target));

        // No value, from a function that is missing from the bundle
        fromClient.putNull(key);
        DomEvent withoutValue = new DomEvent(parent, "click", fromClient);
        assertEquals(Optional.empty(),
                withoutValue.getEventDataElement(target));
        assertNull(withoutValue.getEventData(target));

        // Invisible elements are not reported
        sibling.setVisible(false);
        fromClient.put(key, sibling.getNode().getId());
        assertEquals(Optional.empty(), new DomEvent(parent, "click", fromClient)
                .getEventDataElement(target));
    }

    @Test
    void bundledEventData_sentAsTheFunctionOfTheBundleUnderTheExpression() {
        String expression = "event.clientX - element.offsetLeft";
        // Also added as a string by another listener, which must not make the
        // client compile it
        ns.add("foo", noOp).addEventData(expression);
        ElementListenerMap.addBundledEventData(ns.add("foo", noOp),
                List.of(expression));

        JsonNode settings = eventSettings(ns, "foo").get(expression);

        assertEquals(BundledEventData.getFunctionId(expression),
                settings.get(JsonConstants.EVENT_SETTINGS_FUNCTION).asString());
        assertEquals("false",
                settings.get(JsonConstants.EVENT_SETTINGS_DEBOUNCE).toString());
        assertFalse(settings.has(JsonConstants.EVENT_SETTINGS_CAPTURES));
        // The server reads the value under the expression, as before
        assertEquals(Set.of(expression), ns.getExpressions("foo"));
    }

    @Test
    void notBundled_expressionSentAsExpressionAndSnippetAsSource() {
        String expression = "event.clientX - element.offsetLeft";
        ElementListenerMap.addBundledEventData(
                ns.add("foo", noOp).addEventData(JS.closestTag(".container")),
                List.of(expression));

        ObjectNode settings;
        try (MockedStatic<JsDefinitionProxy> proxy = mockStatic(
                JsDefinitionProxy.class, CALLS_REAL_METHODS)) {
            // As in production mode without a policy, with a bundle that
            // lacks both, while the real check tells whether the snippet can
            // run without the bundle
            proxy.when(() -> JsDefinitionProxy.isSentWithoutBundle(anyString()))
                    .thenReturn(true);
            settings = eventSettings(ns, "foo");
        }

        // The client compiles the key, as for any other expression
        assertEquals("false", settings.get(expression).toString());
        JsonNode snippet = settings.get(ElementListenerMap
                .getEventDataKey(JS.closestTag(".container")));
        assertFalse(snippet.has(JsonConstants.EVENT_SETTINGS_FUNCTION));
        assertEquals(
                JsDefinitionProxy.renderSnippetSource(
                        JS.closestTag(".container").getDeclaredCall()),
                snippet.get(JsonConstants.EVENT_SETTINGS_SOURCE).asString());
        assertEquals("[\".container\"]",
                snippet.get(JsonConstants.EVENT_SETTINGS_CAPTURES).toString());
    }

    @Test
    void notBundled_sideEffectAndElementEntriesSentAsExpressions() {
        String filter = "event.button === 0";
        String conditional = "(" + filter + ") && event.preventDefault()";
        String element = JsonConstants.MAP_STATE_NODE_EVENT_DATA
                + "event.target";
        DomListenerRegistration registration = ns.add("click", noOp);
        ElementListenerMap.setBundledFilter(registration, filter);
        registration.preventDefault();
        ElementListenerMap.addBundledEventData(registration, List.of(element));

        ObjectNode settings;
        try (MockedStatic<JsDefinitionProxy> proxy = mockStatic(
                JsDefinitionProxy.class, CALLS_REAL_METHODS)) {
            proxy.when(() -> JsDefinitionProxy.isSentWithoutBundle(anyString()))
                    .thenReturn(true);
            settings = eventSettings(ns, "click");
        }

        // Sent as expressions, so the client runs the side effect and maps the
        // element from the key alone
        assertEquals(Set.of(filter, conditional, element),
                Set.copyOf(JacksonUtils.getKeys(settings)));
        // Only the debounce settings, as for any other expression: the filter
        // is the one that holds the event back
        assertEquals("true", settings.get(filter).toString());
        assertEquals("false", settings.get(conditional).toString());
        assertEquals("false", settings.get(element).toString());
    }

    @Test
    void bundledFilterWithPreventDefault_functionOfTheBundleWithSideEffect() {
        String filter = "event.button === 0";
        String conditional = "(" + filter + ") && event.preventDefault()";
        AtomicInteger notified = new AtomicInteger();
        DomListenerRegistration registration = ns.add("click",
                event -> notified.incrementAndGet());
        ElementListenerMap.setBundledFilter(registration, filter);
        registration.preventDefault();

        ObjectNode settings = eventSettings(ns, "click");

        String functionId = BundledEventData.getFunctionId(filter);
        assertEquals(Set.of(filter, conditional),
                Set.copyOf(JacksonUtils.getKeys(settings)));
        assertEquals(functionId, settings.get(filter)
                .get(JsonConstants.EVENT_SETTINGS_FUNCTION).asString());
        assertEquals("true", settings.get(filter)
                .get(JsonConstants.EVENT_SETTINGS_DEBOUNCE).toString());
        assertFalse(settings.get(filter)
                .has(JsonConstants.EVENT_SETTINGS_SIDE_EFFECT));
        // The key is what the client compiles when the bundle has no function
        assertEquals(functionId, settings.get(conditional)
                .get(JsonConstants.EVENT_SETTINGS_FUNCTION).asString());
        assertEquals("preventDefault", settings.get(conditional)
                .get(JsonConstants.EVENT_SETTINGS_SIDE_EFFECT).asString());
        assertEquals(filter, registration.getFilter());

        // The value of the filter is sent under the filter, as before
        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put(filter, false);
        ns.fireEvent(new DomEvent(new Element("element"), "click", eventData));
        assertEquals(0, notified.get());
        eventData.put(filter, true);
        ns.fireEvent(new DomEvent(new Element("element"), "click", eventData));
        assertEquals(1, notified.get());
    }

    @Test
    void declaredSnippetWithoutCaptures_noCapturesSent() {
        ns.add("foo", noOp).addEventData(JS.points());

        JsonNode settings = eventSettings(ns, "foo")
                .get(ElementListenerMap.getEventDataKey(JS.points()));

        assertFalse(settings.has(JsonConstants.EVENT_SETTINGS_CAPTURES));
    }

    @Test
    void declaredFilterWithPlainCaptures_sharedThroughConstantPool() {
        ElementListenerMap enter1 = createFeature();
        enter1.add("keydown", noOp).setFilterExpression(JS.isKey("Enter"));
        ElementListenerMap enter2 = createFeature();
        enter2.add("keydown", noOp).setFilterExpression(JS.isKey("Enter"));
        ElementListenerMap escape = createFeature();
        escape.add("keydown", noOp).setFilterExpression(JS.isKey("Escape"));

        // Equal plain captures give equal settings, so they are sent once
        Serializable value1 = settingsValue(enter1, "keydown");
        Serializable value2 = settingsValue(enter2, "keydown");
        assertTrue(value1 instanceof ConstantPoolKey);
        assertEquals(((ConstantPoolKey) value1).getId(),
                ((ConstantPoolKey) value2).getId());
        assertNotEquals(((ConstantPoolKey) value1).getId(),
                ((ConstantPoolKey) settingsValue(escape, "keydown")).getId());
    }

    @Test
    void sameDeclaredFilterDifferentCaptures_separateFilters() {
        AtomicInteger enterCount = new AtomicInteger();
        AtomicInteger escapeCount = new AtomicInteger();
        ns.add("keydown", e -> enterCount.incrementAndGet())
                .setFilterExpression(JS.isKey("Enter"));
        ns.add("keydown", e -> escapeCount.incrementAndGet())
                .setFilterExpression(JS.isKey("Escape"));

        ObjectNode settings = eventSettings(ns, "keydown");
        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put(keyWithCapture(settings, "Enter"), true);
        fromClient.put(keyWithCapture(settings, "Escape"), false);
        ns.fireEvent(
                new DomEvent(new Element("element"), "keydown", fromClient));

        assertEquals(1, enterCount.get());
        assertEquals(0, escapeCount.get());
    }

    @Test
    void declaredFiltersReturnOtherValues_checkedWithJavaScriptTruthiness() {
        AtomicInteger enterCount = new AtomicInteger();
        AtomicInteger escapeCount = new AtomicInteger();
        ns.add("keydown", e -> enterCount.incrementAndGet())
                .setFilterExpression(JS.isKey("Enter"));
        ns.add("keydown", e -> escapeCount.incrementAndGet())
                .setFilterExpression(JS.isKey("Escape"));

        // The browser sends what each filter returned. The value of a filter
        // that did not pass is sent too, because another filter passed.
        ObjectNode settings = eventSettings(ns, "keydown");
        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put(keyWithCapture(settings, "Enter"), "Enter");
        fromClient.put(keyWithCapture(settings, "Escape"), 0);
        ns.fireEvent(
                new DomEvent(new Element("element"), "keydown", fromClient));

        assertEquals(1, enterCount.get());
        assertEquals(0, escapeCount.get());
    }

    @Test
    void stringFiltersReturnOtherValues_checkedWithJavaScriptTruthiness() {
        AtomicInteger keyCount = new AtomicInteger();
        AtomicInteger emptyCount = new AtomicInteger();
        AtomicInteger nullCount = new AtomicInteger();
        ns.add("keydown", e -> keyCount.incrementAndGet())
                .setFilterByProperty("event.key");
        ns.add("keydown", e -> emptyCount.incrementAndGet())
                .setFilterByProperty("event.code");
        ns.add("keydown", e -> nullCount.incrementAndGet())
                .setFilterByProperty("event.target.value");

        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put("event.key", "Enter");
        fromClient.put("event.code", "");
        fromClient.putNull("event.target.value");
        ns.fireEvent(
                new DomEvent(new Element("element"), "keydown", fromClient));

        assertEquals(1, keyCount.get());
        assertEquals(0, emptyCount.get());
        assertEquals(0, nullCount.get());
    }

    @Test
    void sameDeclaredFilterDifferentCaptures_ownDebounceSettings() {
        ns.add("keydown", noOp).setFilterExpression(JS.isKey("Enter"));
        ns.add("keydown", noOp).setFilterExpression(JS.isKey("Escape"))
                .debounce(300, DebouncePhase.TRAILING);
        // Same filter and captures as the previous listener, so the debounce
        // settings of both are merged
        ns.add("keydown", noOp).setFilterExpression(JS.isKey("Escape"))
                .debounce(300, DebouncePhase.LEADING);

        ObjectNode settings = eventSettings(ns, "keydown");
        assertEquals(2, JacksonUtils.getKeys(settings).size());

        // The Escape debounce does not apply to the Enter filter
        assertEquals("true", settings.get(keyWithCapture(settings, "Enter"))
                .get(JsonConstants.EVENT_SETTINGS_DEBOUNCE).toString());
        assertEquals("[[300,\"leading\",\"trailing\"]]",
                settings.get(keyWithCapture(settings, "Escape"))
                        .get(JsonConstants.EVENT_SETTINGS_DEBOUNCE).toString());
    }

    @Test
    void preventDefaultWithDeclaredFilter_conditionalOnFilter() {
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.setFilterExpression(JS.isKey("Enter"));
        registration.preventDefault();

        // Nothing is made from strings for a declared filter
        assertEquals(Collections.emptySet(), getExpressions("keydown"));

        // The filter, and an entry that runs the same function with the same
        // capture and calls preventDefault when it passes
        ObjectNode settings = eventSettings(ns, "keydown");
        List<String> keys = JacksonUtils.getKeys(settings);
        assertEquals(2, keys.size());
        keys.forEach(key -> assertEquals("[\"Enter\"]", settings.get(key)
                .get(JsonConstants.EVENT_SETTINGS_CAPTURES).toString()));
        List<JsonNode> sideEffects = keys.stream().map(settings::get).filter(
                entry -> entry.has(JsonConstants.EVENT_SETTINGS_SIDE_EFFECT))
                .toList();
        assertEquals(1, sideEffects.size());
        assertEquals("preventDefault", sideEffects.get(0)
                .get(JsonConstants.EVENT_SETTINGS_SIDE_EFFECT).asString());
    }

    @Test
    void getSnippetEntries_eventSimulatedFromEntries() {
        AtomicReference<DomEvent> eventReference = new AtomicReference<>();
        DomListenerRegistration registration = ns.add("keydown",
                eventReference::set);
        registration.setFilterExpression(JS.isKey("Enter"));
        registration.addEventData(JS.closestTag(".container"));
        registration.addEventData("event.code");
        registration.preventDefault();

        Set<ElementListenerMap.SnippetEntry> entries = ns
                .getSnippetEntries("keydown");
        assertEquals(3, entries.size());
        ElementListenerMap.SnippetEntry filter = findEntry(entries,
                ElementListenerMap.SnippetEntry::filter);
        ElementListenerMap.SnippetEntry sideEffect = findEntry(entries,
                entry -> entry.sideEffect() != null);
        ElementListenerMap.SnippetEntry data = findEntry(entries,
                entry -> !entry.filter() && entry.sideEffect() == null);

        // Together with the expressions, these are the keys sent to the client
        assertEquals(Set.of("event.code"), getExpressions("keydown"));
        assertEquals(
                Set.of(filter.key(), sideEffect.key(), data.key(),
                        "event.code"),
                Set.copyOf(JacksonUtils.getKeys(eventSettings(ns, "keydown"))));
        assertEquals("return event.key === $0;", filter.call().getExpression());
        assertEquals(List.of("Enter"), filter.call().flattenArguments());
        assertEquals("preventDefault", sideEffect.sideEffect());
        assertEquals(filter.key() + ".preventDefault", sideEffect.key());
        assertEquals(filter.call(), sideEffect.call());
        assertEquals(
                ElementListenerMap.getEventDataKey(JS.closestTag(".container")),
                data.key());

        // The values the client would send are enough to notify the listener
        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put(filter.key(), true);
        fromClient.put(sideEffect.key(), true);
        fromClient.put(data.key(), "DIV");
        fromClient.put("event.code", "Enter");
        ns.fireEvent(
                new DomEvent(new Element("element"), "keydown", fromClient));

        assertEquals("DIV",
                eventReference.get().getEventData(JS.closestTag(".container")));
    }

    @Test
    void getSnippetEntries_sameCallAsEventDataAndFilter_isFilter() {
        DomEventFilter isEnter = JS.isKey("Enter");
        DomEventData<Boolean> isEnterData = DomEventData
                .ofDeclaredCall(isEnter.getDeclaredCall(), Boolean.class);
        // Event data first, then the filter
        ns.add("keydown", noOp).addEventData(isEnterData);
        ns.add("keydown", noOp).setFilterExpression(isEnter);
        // The filter first, then event data
        ns.add("keyup", noOp).setFilterExpression(isEnter);
        ns.add("keyup", noOp).addEventData(isEnterData);

        for (String eventType : List.of("keydown", "keyup")) {
            Set<ElementListenerMap.SnippetEntry> entries = ns
                    .getSnippetEntries(eventType);
            assertEquals(1, entries.size());
            assertTrue(entries.iterator().next().filter());
        }
    }

    private static ElementListenerMap.SnippetEntry findEntry(
            Set<ElementListenerMap.SnippetEntry> entries,
            Predicate<ElementListenerMap.SnippetEntry> condition) {
        List<ElementListenerMap.SnippetEntry> matching = entries.stream()
                .filter(condition).toList();
        assertEquals(1, matching.size());
        return matching.get(0);
    }

    @Test
    void declaredEventData_elementCapture_sentForThisElementOnly() {
        Element child = new Element("span");
        new UI().getElement().appendChild(child);
        ns.add("click", noOp).addEventData("event.type")
                .addEventData(JS.echo(child));

        // The expression is shared, the snippet with the element is not
        Serializable value = settingsValue(ns, "click");
        assertTrue(value instanceof ParameterizedConstantPoolKey);
        ConstantPool constantPool = new ConstantPool();
        ArrayNode encoded = ((ParameterizedConstantPoolKey) value)
                .encode(constantPool);
        JsonNode shared = constantPool.dumpConstants()
                .get(encoded.get(0).stringValue());
        assertEquals(List.of("event.type"), JacksonUtils.getKeys(shared));
        assertEquals(1, JacksonUtils.getKeys(encoded.get(1)).size());
    }

    @Test
    void declaredEventData_elementCaptureMovedToAnotherUi_sentWithNewNodeId() {
        Element child = new Element("span");
        new UI().getElement().appendChild(child);
        int oldId = child.getNode().getId();
        DomEventData<Object> data = JS.echo(child);
        String key = ElementListenerMap.getEventDataKey(data);
        ns.add("click", noOp).addEventData(data);

        // As with @PreserveOnRefresh, the element moves to a new UI, where it
        // gets a new node id
        child.removeFromParent();
        child.getNode().removeFromTree();
        new UI().getElement().appendChild(new Element("div"), child);
        int newId = child.getNode().getId();
        assertNotEquals(oldId, newId);

        // The value is still read by the same key, and the settings that are
        // sent again have the new id
        assertEquals(key, ElementListenerMap.getEventDataKey(data));
        assertEquals(newId, capturedNodeId(eventSettings(ns, "click"), key));
    }

    @Test
    void declaredEventData_elementCapture_ownKeyPerInstance() {
        Element child = new Element("span");
        new UI().getElement().appendChild(child);
        DomEventData<Object> added = JS.echo(child);
        DomEventData<Object> other = JS.echo(child);
        assertNotEquals(ElementListenerMap.getEventDataKey(added),
                ElementListenerMap.getEventDataKey(other));

        // Only the instance that was added reads the value
        ObjectNode fromClient = JacksonUtils.createObjectNode();
        fromClient.put(ElementListenerMap.getEventDataKey(added), "value");
        DomEvent event = new DomEvent(new Element("div"), "click", fromClient);
        assertEquals("value", event.getEventData(added));
        assertNull(event.getEventData(other));
    }

    @Test
    void declaredEventData_elementAttachedAfterCreation_sentWhileAttached() {
        Element child = new Element("span");
        DomEventData<Object> data = JS.echo(child);
        String key = ElementListenerMap.getEventDataKey(data);
        ns.add("click", noOp).addEventData(data);

        new UI().getElement().appendChild(child);
        assertEquals(child.getNode().getId(),
                capturedNodeId(eventSettings(ns, "click"), key));

        child.removeFromParent();
        ns.add("click", noOp);
        assertTrue(eventSettings(ns, "click").get(key)
                .get(JsonConstants.EVENT_SETTINGS_CAPTURES).get(0).isNull());
    }

    @Test
    void setDeclaredFilter_getFilterReturnsNull() {
        DomListenerRegistration registration = ns.add("foo", noOp);
        registration.setFilterExpression(JS.isKey("Enter"));

        assertNull(registration.getFilter());
    }

    @Test
    void nullEventData_throws() {
        DomListenerRegistration registration = ns.add("foo", noOp);

        assertThrows(NullPointerException.class,
                () -> registration.addEventData((DomEventData<?>) null));
    }

    @Test
    void setNullDeclaredFilter_filterCleared() {
        AtomicInteger count = new AtomicInteger();
        DomListenerRegistration registration = ns.add("keydown",
                e -> count.incrementAndGet());
        registration.setFilterExpression(JS.isKey("Enter"));

        DomEventFilter noFilter = null;
        registration.setFilterExpression(noFilter);

        assertTrue(JacksonUtils.getKeys(eventSettings(ns, "keydown")).stream()
                .noneMatch(key -> key.startsWith("@")));
        ns.fireEvent(new DomEvent(new Element("element"), "keydown",
                JacksonUtils.createObjectNode()));
        assertEquals(1, count.get());
    }

    @Test
    void serializable_withDeclaredSnippets() {
        ns.add("click", noOp).setFilterExpression(JS.isKey("Enter"))
                .addEventData(JS.closestTag(".container"));

        ElementListenerMap roundtrip = SerializationUtils.roundtrip(ns);

        // The deserialized listeners send the same function ids, keys and
        // captures to the client
        assertEquals(eventSettings(ns, "click"),
                eventSettings(roundtrip, "click"));
    }

    /**
     * Gets the value that is sent to the client for the event type: a constant
     * pool key, or a constant pool key with the settings of this element only.
     */
    private Serializable settingsValue(ElementListenerMap listenerMap,
            String eventType) {
        return (Serializable) collectChanges(listenerMap).stream()
                .filter(MapPutChange.class::isInstance)
                .map(MapPutChange.class::cast)
                .filter(change -> eventType.equals(change.getKey())).findFirst()
                .orElseThrow().getValue();
    }

    /**
     * Gets the settings that the client gets for the event type: the shared
     * settings together with the settings of this element only.
     */
    private ObjectNode eventSettings(ElementListenerMap listenerMap,
            String eventType) {
        Serializable value = settingsValue(listenerMap, eventType);
        ConstantPool constantPool = new ConstantPool();
        ObjectNode settings = JacksonUtils.createObjectNode();
        if (value instanceof ConstantPoolKey key) {
            settings.setAll((ObjectNode) exportConstant(key));
        } else {
            ArrayNode encoded = ((ParameterizedConstantPoolKey) value)
                    .encode(constantPool);
            settings.setAll((ObjectNode) constantPool.dumpConstants()
                    .get(encoded.get(0).stringValue()));
            settings.setAll((ObjectNode) encoded.get(1));
        }
        return settings;
    }

    private static JsonNode exportConstant(ConstantPoolKey key) {
        ObjectNode constantPoolUpdate = JacksonUtils.createObjectNode();
        key.export(constantPoolUpdate);
        return constantPoolUpdate.get(key.getId());
    }

    /** Gets the key of the snippet whose only capture is the given string. */
    private static String keyWithCapture(ObjectNode settings, String capture) {
        return JacksonUtils.getKeys(settings).stream()
                .filter(key -> capture.equals(settings.get(key)
                        .get(JsonConstants.EVENT_SETTINGS_CAPTURES).get(0)
                        .asString()))
                .findFirst().orElseThrow();
    }

    private static int capturedNodeId(ObjectNode settings, String key) {
        return settings.get(key).get(JsonConstants.EVENT_SETTINGS_CAPTURES)
                .get(0).get("@v-node").intValue();
    }

    @Test
    void disabledElement_listenerDoesntReceiveEvent() {
        AtomicInteger eventCount = new AtomicInteger();

        ns.add("foo", e -> eventCount.incrementAndGet());

        assertEquals(0, eventCount.get());
        DomEvent event = createEvent("foo");
        event.getSource().setEnabled(false);
        ns.fireEvent(event);
        assertEquals(0, eventCount.get());
    }

    @Test
    void implicitlyDisabledElement_listenerDoesntReceiveEvent() {
        AtomicInteger eventCount = new AtomicInteger();

        ns.add("foo", e -> eventCount.incrementAndGet());

        assertEquals(0, eventCount.get());
        DomEvent event = createEvent("foo");

        Element parent = new Element("parent");
        parent.appendChild(event.getSource());
        parent.setEnabled(false);

        ns.fireEvent(event);
        assertEquals(0, eventCount.get());
    }

    @Test
    void disabledElement_listenerWithAlwaysUpdateModeReceivesEvent() {
        AtomicInteger eventCount = new AtomicInteger();

        ns.add("foo", e -> eventCount.incrementAndGet())
                .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);

        assertEquals(0, eventCount.get());
        DomEvent event = createEvent("foo");
        event.getSource().setEnabled(false);
        ns.fireEvent(event);
        assertEquals(1, eventCount.get());
    }

    @Test
    void serializable() {
        ns.add("click", noOp).addEventData("eventdata");

        ElementListenerMap roundtrip = SerializationUtils.roundtrip(ns);

        Set<String> expressions = roundtrip.getExpressions("click");
        assertEquals(Collections.singleton("eventdata"), expressions);
    }

    @Test
    void synchronizeProperty_hasSynchronizedProperty() {
        DomListenerRegistration registration = ns.add("foo", noOp);

        assertNull(ns.getPropertySynchronizationMode("name"));

        registration.synchronizeProperty("anotherName");

        assertNull(ns.getPropertySynchronizationMode("name"));

        registration.synchronizeProperty("name");

        assertSame(DisabledUpdateMode.ONLY_WHEN_ENABLED,
                ns.getPropertySynchronizationMode("name"));
    }

    @Test
    void synchronizeProperty_alwaysMode() {
        DomListenerRegistration registration = ns.add("foo", noOp)
                .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);

        registration.synchronizeProperty("name");

        assertSame(DisabledUpdateMode.ALWAYS,
                ns.getPropertySynchronizationMode("name"));
    }

    @Test
    void synchronizeProperty_bothModes() {
        DomListenerRegistration registration1 = ns.add("foo", noOp)
                .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);

        registration1.synchronizeProperty("name");

        DomListenerRegistration registration2 = ns.add("foo", noOp);
        registration2.synchronizeProperty("name");

        assertSame(DisabledUpdateMode.ALWAYS,
                ns.getPropertySynchronizationMode("name"));
    }

    @Test
    void synchronizeProperty_hasExpressionToken() {
        DomListenerRegistration registration = ns.add("foo", noOp);

        assertEquals(Collections.emptySet(), getExpressions("foo"));

        registration.synchronizeProperty("name");

        assertEquals(
                Collections.singleton(
                        JsonConstants.SYNCHRONIZE_PROPERTY_TOKEN + "name"),
                getExpressions("foo"));
    }

    @Test
    void synchronizeProperty_nullArgument_illegalArgumentException() {
        DomListenerRegistration registration = ns.add("foo", noOp);

        assertThrows(IllegalArgumentException.class,
                () -> registration.synchronizeProperty(null));
    }

    @Test
    void synchronizeProperty_emptyArgument_illegalArgumentException() {
        DomListenerRegistration registration = ns.add("foo", noOp);

        assertThrows(IllegalArgumentException.class,
                () -> registration.synchronizeProperty(""));
    }

    @Test
    void mapEventTargetToElement_targetNodeIdInJsonData_elementMapped() {
        Element parent = new Element("parent");
        Element child = new Element("child");
        Element grandChild = new Element("grandChild");
        parent.appendChild(child.appendChild(grandChild));
        new StateTree(new UI().getInternals(), ElementChildrenList.class)
                .getUI().getElement().appendChild(parent);
        final String eventType = "click";

        AtomicReference<Element> capturedTarget = new AtomicReference<>();
        final DomListenerRegistration registration = parent
                .addEventListener(eventType, e -> {
                    capturedTarget.set(e.getEventTarget().orElse(null));
                });
        final ElementListenerMap listenerMap = parent.getNode()
                .getFeature(ElementListenerMap.class);
        Set<String> expressions = getExpressions(listenerMap, eventType);
        assertEquals(0, expressions.size());

        registration.mapEventTargetElement();
        expressions = getExpressions(listenerMap, eventType);

        assertEquals(1, expressions.size());
        assertEquals(JsonConstants.MAP_STATE_NODE_EVENT_DATA,
                expressions.iterator().next());

        // child
        final ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put(JsonConstants.MAP_STATE_NODE_EVENT_DATA,
                child.getNode().getId());
        listenerMap.fireEvent(new DomEvent(parent, eventType, eventData));
        assertEquals(child, capturedTarget.get());

        // nothing reported -> empty optional
        listenerMap.fireEvent(new DomEvent(parent, eventType,
                JacksonUtils.createObjectNode()));
        assertNull(capturedTarget.get(), "no element should be reported");

        // grandchild
        eventData.put(JsonConstants.MAP_STATE_NODE_EVENT_DATA,
                grandChild.getNode().getId());
        listenerMap.fireEvent(new DomEvent(parent, eventType, eventData));
        assertEquals(grandChild, capturedTarget.get());

        // -1 -> empty optional
        eventData.put(JsonConstants.MAP_STATE_NODE_EVENT_DATA, -1);
        listenerMap.fireEvent(new DomEvent(parent, eventType, eventData));
        assertNull(capturedTarget.get(), "no element should be reported");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void addEventDataElement_targetNodeInJsonData_elementMapped(
            boolean usePath) {
        Element parent = new Element("parent");
        Element child = new Element("child");
        Element sibling = new Element("sibling");
        parent.appendChild(child);
        new StateTree(new UI().getInternals(), ElementChildrenList.class)
                .getUI().getElement().appendChild(parent, sibling);
        final String eventType = "click";
        final String expression = usePath ? "event.target.parentElement"
                : "expression";
        final String key = JsonConstants.MAP_STATE_NODE_EVENT_DATA + expression;

        AtomicReference<DomEvent> capturedTarget = new AtomicReference<>();
        final DomListenerRegistration registration = parent
                .addEventListener(eventType, capturedTarget::set);
        final ElementListenerMap listenerMap = parent.getNode()
                .getFeature(ElementListenerMap.class);

        Set<String> expressions = getExpressions(listenerMap, eventType);
        assertEquals(0, expressions.size());

        if (usePath) {
            registration.addEventDataElementPath(expression);
        } else {
            registration.addEventDataElement(expression);
        }
        expressions = getExpressions(listenerMap, eventType);

        assertEquals(1, expressions.size());
        assertEquals(key, expressions.iterator().next());

        final ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put(key, child.getNode().getId());
        listenerMap.fireEvent(new DomEvent(parent, eventType, eventData));
        assertEquals(child,
                capturedTarget.get().getEventDataElement(expression).get());

        // nothing reported -> empty optional
        listenerMap.fireEvent(new DomEvent(parent, eventType,
                JacksonUtils.createObjectNode()));
        assertFalse(capturedTarget.get().getEventDataElement(expression)
                .isPresent(), "no element should be reported");

        // sibling
        eventData.put(key, sibling.getNode().getId());
        listenerMap.fireEvent(new DomEvent(parent, eventType, eventData));
        assertEquals(sibling,
                capturedTarget.get().getEventDataElement(expression).get());
    }

    @Test
    void addEventDataElementPath_eventTarget_usesMapEventTargetInstead() {
        Element parent = new Element("parent");
        Element child = new Element("child");
        parent.appendChild(child);
        new StateTree(new UI().getInternals(), ElementChildrenList.class)
                .getUI().getElement().appendChild(parent);

        final String eventType = "click";
        AtomicReference<DomEvent> capturedTarget = new AtomicReference<>();
        final DomListenerRegistration registration = parent
                .addEventListener(eventType, capturedTarget::set);
        final ElementListenerMap listenerMap = parent.getNode()
                .getFeature(ElementListenerMap.class);

        registration.addEventDataElementPath("event.target");
        Set<String> expressions = getExpressions(listenerMap, eventType);

        assertEquals(1, expressions.size());
        assertEquals(JsonConstants.MAP_STATE_NODE_EVENT_DATA,
                expressions.iterator().next());

        final ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put(JsonConstants.MAP_STATE_NODE_EVENT_DATA,
                child.getNode().getId());
        listenerMap.fireEvent(new DomEvent(parent, eventType, eventData));
        assertEquals(child, capturedTarget.get().getEventTarget().get());
        assertEquals(child,
                capturedTarget.get().getEventDataElement("event.target").get());
    }

    @Test
    void eventDataKeyNotPresentNotFail() {
        AtomicInteger eventCount = new AtomicInteger();
        DomListenerRegistration registration = ns.add("foo",
                e -> eventCount.incrementAndGet());
        registration.setFilter("filterKey");

        ns.fireEvent(createEvent("foo"));
        assertEquals(0, eventCount.get());

        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put("filterKey", true);
        ns.fireEvent(new DomEvent(new Element("element"), "foo", eventData));
        assertEquals(1, eventCount.get());
    }

    @Test
    void testPreventDefaultWithFilter() {
        // Test that preventDefault only applies to filtered events (see issue
        // #22294)

        // Create a listener with filter for space and enter keys
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.setFilter("event.key === ' ' || event.key === 'Enter'");
        registration.preventDefault();

        // Check that the event data includes preventDefault
        Set<String> expressions = getExpressions("keydown");

        // The expressions should include:
        // 1. The filter expression for debouncing
        // 2. The conditional preventDefault expression
        assertTrue(
                expressions
                        .contains("event.key === ' ' || event.key === 'Enter'"),
                "Should have the filter expression");

        // After the fix, preventDefault should be conditional on the filter
        assertTrue(expressions.contains(
                "(event.key === ' ' || event.key === 'Enter') && event.preventDefault()"),
                "Should have conditional preventDefault expression");

        // The unconditional preventDefault should NOT be present
        assertFalse(expressions.contains("event.preventDefault()"),
                "Should NOT have unconditional preventDefault");
    }

    @Test
    void testPreventDefaultWithoutFilter() {
        // Test preventDefault without filter - should apply to all events
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.preventDefault();

        Set<String> expressions = getExpressions("keydown");

        // Without a filter, preventDefault should apply to all events
        assertTrue(expressions.contains("event.preventDefault()"),
                "Should have preventDefault expression");
        assertEquals(1, expressions.size(),
                "Should only have preventDefault expression");
    }

    @Test
    void testPreventDefaultThenSetFilter() {
        // Test that preventDefault becomes conditional even when filter is set
        // after
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.preventDefault();
        registration.setFilter("event.key === 'Escape'");

        Set<String> expressions = getExpressions("keydown");

        // Should have conditional preventDefault based on the filter
        assertTrue(
                expressions.contains(
                        "(event.key === 'Escape') && event.preventDefault()"),
                "Should have conditional preventDefault expression");

        // The unconditional preventDefault should NOT be present
        assertFalse(expressions.contains("event.preventDefault()"),
                "Should NOT have unconditional preventDefault");
    }

    @Test
    void testSetFilterThenPreventDefault() {
        // Test that preventDefault is conditional when filter is set before
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.setFilter("event.key === 'Delete'");
        registration.preventDefault();

        Set<String> expressions = getExpressions("keydown");

        // Should have conditional preventDefault based on the filter
        assertTrue(
                expressions.contains(
                        "(event.key === 'Delete') && event.preventDefault()"),
                "Should have conditional preventDefault expression");

        // The unconditional preventDefault should NOT be present
        assertFalse(expressions.contains("event.preventDefault()"),
                "Should NOT have unconditional preventDefault");
    }

    @Test
    void testStopPropagationWithFilter() {
        // Test that stopPropagation only applies to filtered events

        // Create a listener with filter for space and enter keys
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.setFilter("event.key === ' ' || event.key === 'Enter'");
        registration.stopPropagation();

        // Check that the event data includes stopPropagation
        Set<String> expressions = getExpressions("keydown");

        // The expressions should include:
        // 1. The filter expression for debouncing
        // 2. The conditional stopPropagation expression
        assertTrue(
                expressions
                        .contains("event.key === ' ' || event.key === 'Enter'"),
                "Should have the filter expression");

        // After the fix, stopPropagation should be conditional on the filter
        assertTrue(expressions.contains(
                "(event.key === ' ' || event.key === 'Enter') && event.stopPropagation()"),
                "Should have conditional stopPropagation expression");

        // The unconditional stopPropagation should NOT be present
        assertFalse(expressions.contains("event.stopPropagation()"),
                "Should NOT have unconditional stopPropagation");
    }

    @Test
    void testStopPropagationWithoutFilter() {
        // Test stopPropagation without filter - should apply to all events
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.stopPropagation();

        Set<String> expressions = getExpressions("keydown");

        // Without a filter, stopPropagation should apply to all events
        assertTrue(expressions.contains("event.stopPropagation()"),
                "Should have stopPropagation expression");
        assertEquals(1, expressions.size(),
                "Should only have stopPropagation expression");
    }

    @Test
    void testStopPropagationThenSetFilter() {
        // Test that stopPropagation becomes conditional even when filter is
        // set after
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.stopPropagation();
        registration.setFilter("event.key === 'Escape'");

        Set<String> expressions = getExpressions("keydown");

        // Should have conditional stopPropagation based on the filter
        assertTrue(
                expressions.contains(
                        "(event.key === 'Escape') && event.stopPropagation()"),
                "Should have conditional stopPropagation expression");

        // The unconditional stopPropagation should NOT be present
        assertFalse(expressions.contains("event.stopPropagation()"),
                "Should NOT have unconditional stopPropagation");
    }

    @Test
    void testSetFilterThenStopPropagation() {
        // Test that stopPropagation is conditional when filter is set before
        DomListenerRegistration registration = ns.add("keydown", noOp);
        registration.setFilter("event.key === 'Delete'");
        registration.stopPropagation();

        Set<String> expressions = getExpressions("keydown");

        // Should have conditional stopPropagation based on the filter
        assertTrue(
                expressions.contains(
                        "(event.key === 'Delete') && event.stopPropagation()"),
                "Should have conditional stopPropagation expression");

        // The unconditional stopPropagation should NOT be present
        assertFalse(expressions.contains("event.stopPropagation()"),
                "Should NOT have unconditional stopPropagation");
    }

    @Test
    void testAddEventDataWithRecord() {
        // Test that addEventData correctly extracts nested record structure
        record EventDetails(int button, int clientX, int clientY) {
        }
        record ElementDetails(String tagName) {
        }
        record MouseEventData(EventDetails event, ElementDetails element) {
        }

        DomListenerRegistration registration = ns.add("click", noOp);
        registration.addEventData(MouseEventData.class);

        Set<String> expressions = getExpressions("click");

        // Should have captured all nested fields
        assertTrue(expressions.contains("event.button"),
                "Should capture event.button");
        assertTrue(expressions.contains("event.clientX"),
                "Should capture event.clientX");
        assertTrue(expressions.contains("event.clientY"),
                "Should capture event.clientY");
        assertTrue(expressions.contains("element.tagName"),
                "Should capture element.tagName");

        // Should have exactly these 4 expressions
        assertEquals(4, expressions.size(), "Should have 4 expressions");
    }

    @Test
    void testAddEventDataWithRecordAndGetEventData() {
        record EventDetails(String type, int button, int clientX, int clientY) {
        }
        record MouseEventData(EventDetails event) {
        }

        Element element = new Element("div");
        AtomicReference<MouseEventData> captured = new AtomicReference<>();
        AtomicReference<MouseEventData> capturedWithTypeReference = new AtomicReference<>();
        element.addEventListener("click", e -> {
            captured.set(e.getEventData(MouseEventData.class));
            capturedWithTypeReference
                    .set(e.getEventData(new TypeReference<MouseEventData>() {
                    }));
        }).addEventData(MouseEventData.class);

        // The client sends one flat key per expression
        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put("event.button", 1);
        eventData.put("event.clientX", 68);
        eventData.put("event.clientY", 159);
        eventData.put("event.type", "click");

        element.getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new DomEvent(element, "click", eventData));

        assertEquals(new MouseEventData(new EventDetails("click", 1, 68, 159)),
                captured.get());
        assertEquals(captured.get(), capturedWithTypeReference.get());
    }

    @Test
    void testGetEventDataKeepsFlatKeys() {
        record FlatMouseEventData(@JsonProperty("event.button") int button,
                @JsonProperty("event.clientX") int clientX) {
        }

        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put("event.button", 2);
        eventData.put("event.clientX", 68);
        eventData.put("event.preventDefault()", (String) null);
        // Keys with empty segments are not property paths
        eventData.put("event.", "a");
        eventData.put("event..x", "b");
        eventData.put("event.other.", "c");
        DomEvent event = new DomEvent(new Element("div"), "click", eventData);

        assertEquals(new FlatMouseEventData(2, 68),
                event.getEventData(FlatMouseEventData.class));
        record EventNode(JsonNode event) {
        }
        JsonNode nested = event.getEventData(EventNode.class).event();
        assertEquals(2, nested.get("button").asInt());
        assertFalse(nested.has("preventDefault()"));
        assertFalse(nested.has(""));
        assertFalse(nested.has("x"));
        assertFalse(nested.has("other"));
        // Maps and JSON nodes get only the flat keys, so scalar value types
        // keep working
        Set<String> flatKeys = Set.of("event.button", "event.clientX",
                "event.preventDefault()", "event.", "event..x", "event.other.");
        Map<String, String> data = event
                .getEventData(new TypeReference<Map<String, String>>() {
                });
        assertEquals(flatKeys, data.keySet());
        assertEquals(flatKeys, Set.copyOf(
                JacksonUtils.getKeys(event.getEventData(JsonNode.class))));
        // The original event data is not modified
        assertEquals(6, eventData.size());
    }

    @Test
    void testGetEventDataMergesNestedPaths() {
        record Rgb(int r, int g, int b) {
        }
        record Event(Rgb detail, JsonNode button) {
        }
        record Data(Event event, JsonNode target) {
        }

        ObjectNode eventData = JacksonUtils.createObjectNode();
        // Sub-paths before the complete object they belong to
        eventData.put("event.detail.g", 99);
        eventData.put("event.detail.b", 3);
        ObjectNode detail = eventData.putObject("event.detail");
        detail.put("r", 1);
        detail.put("g", 2);
        // A null or scalar prefix value
        eventData.putNull("event.button");
        eventData.put("event.button.x", 4);
        eventData.put("target", 5);
        eventData.put("target.id", "foo");
        DomEvent event = new DomEvent(new Element("div"), "click", eventData);

        Data data = event.getEventData(Data.class);
        // The complete object is the base, sub-paths are merged in without
        // overwriting it
        assertEquals(new Rgb(1, 2, 3), data.event().detail());
        assertEquals(4, data.event().button().get("x").asInt());
        assertEquals(5, data.target().asInt());
    }

    @Test
    void addEventData_topLevelPropertyNotEventOrElement_added() {
        record EventDetails(int button) {
        }
        record MixedEventData(EventDetails event, String message) {
        }

        ns.add("custom", noOp).addEventData(MixedEventData.class);

        assertEquals(Set.of("event.button", "message"),
                getExpressions("custom"));
    }

    @Test
    void addEventData_simpleBean_propertiesFromGettersAdded() {
        class SimpleEventData {
            private String message;
            private int code;

            public String getMessage() {
                return message;
            }

            public int getCode() {
                return code;
            }
        }

        ns.add("custom", noOp).addEventData(SimpleEventData.class);

        assertEquals(Set.of("message", "code"), getExpressions("custom"));
    }

    @Test
    void addEventDetail_propertyNotAsciiIdentifier_added() {
        record Detail(int a, int größe) {
        }

        ns.add("custom", noOp).addEventDetail(Detail.class);

        assertEquals(Set.of("event.detail.a", "event.detail.größe"),
                getExpressions("custom"));
    }

    @Test
    void testAddEventDetail() {
        // Test that addEventDetail adds "event.detail" to expressions
        DomListenerRegistration registration = ns.add("color-change", noOp);
        registration.addEventDetail();

        Set<String> expressions = getExpressions("color-change");

        // Should have captured event.detail
        assertTrue(expressions.contains("event.detail"),
                "Should capture event.detail");
        assertEquals(1, expressions.size(), "Should have 1 expression");
    }

    @Test
    void testAddEventDetailChaining() {
        // Test that addEventDetail can be chained with other methods
        DomListenerRegistration registration = ns.add("custom-event", noOp);
        registration.addEventDetail().addEventData("event.timestamp");

        Set<String> expressions = getExpressions("custom-event");

        // Should have both event.detail and event.timestamp
        assertTrue(expressions.contains("event.detail"),
                "Should capture event.detail");
        assertTrue(expressions.contains("event.timestamp"),
                "Should capture event.timestamp");
        assertEquals(2, expressions.size(), "Should have 2 expressions");
    }

    @Test
    void testAddEventDetailWithClass() {
        // Test that addEventDetail(Class) adds specific properties from
        // event.detail
        record RgbColor(int r, int g, int b) {
        }

        DomListenerRegistration registration = ns.add("color-change", noOp);
        registration.addEventDetail(RgbColor.class);

        Set<String> expressions = getExpressions("color-change");

        // Should have captured all properties with event.detail prefix
        assertTrue(expressions.contains("event.detail.r"),
                "Should capture event.detail.r");
        assertTrue(expressions.contains("event.detail.g"),
                "Should capture event.detail.g");
        assertTrue(expressions.contains("event.detail.b"),
                "Should capture event.detail.b");

        // Should NOT have the entire event.detail
        assertFalse(expressions.contains("event.detail"),
                "Should NOT capture entire event.detail");

        // Should have exactly these 3 expressions
        assertEquals(3, expressions.size(), "Should have 3 expressions");
    }

    @Test
    void testAddEventDetailWithClassAndGetEventDetail() {
        // Test full flow: addEventDetail(Class) and getEventDetail(Class)
        record RgbColor(int r, int g, int b) {
        }

        Element element = new Element("div");
        AtomicReference<RgbColor> capturedColor = new AtomicReference<>();
        element.addEventListener("color-change",
                e -> capturedColor.set(e.getEventDetail(RgbColor.class)))
                .addEventDetail(RgbColor.class);

        ElementListenerMap listenerMap = element.getNode()
                .getFeature(ElementListenerMap.class);

        // Verify the expressions are correct
        Set<String> expressions = getExpressions(listenerMap, "color-change");
        assertTrue(expressions.contains("event.detail.r"),
                "Should capture event.detail.r");
        assertTrue(expressions.contains("event.detail.g"),
                "Should capture event.detail.g");
        assertTrue(expressions.contains("event.detail.b"),
                "Should capture event.detail.b");

        // Fire event with detail data
        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put("event.detail.r", 255);
        eventData.put("event.detail.g", 128);
        eventData.put("event.detail.b", 64);

        listenerMap.fireEvent(new DomEvent(element, "color-change", eventData));

        // Verify the data was captured correctly
        RgbColor result = capturedColor.get();
        assertNotNull(result, "Should have captured color");
        assertEquals(255, result.r(), "Red should be 255");
        assertEquals(128, result.g(), "Green should be 128");
        assertEquals(64, result.b(), "Blue should be 64");
    }

    @Test
    void testAddEventDetailWithNestedClass() {
        // Test that nested properties work correctly
        record Position(int x, int y) {
        }
        record DragDetail(Position start, Position end) {
        }

        DomListenerRegistration registration = ns.add("drag", noOp);
        registration.addEventDetail(DragDetail.class);

        Set<String> expressions = getExpressions("drag");

        // Should have captured all nested properties with event.detail prefix
        assertTrue(expressions.contains("event.detail.start.x"),
                "Should capture event.detail.start.x");
        assertTrue(expressions.contains("event.detail.start.y"),
                "Should capture event.detail.start.y");
        assertTrue(expressions.contains("event.detail.end.x"),
                "Should capture event.detail.end.x");
        assertTrue(expressions.contains("event.detail.end.y"),
                "Should capture event.detail.end.y");

        // Should have exactly these 4 expressions
        assertEquals(4, expressions.size(), "Should have 4 expressions");
    }

    @Test
    void testGetEventDetailWithNestedPaths() {
        record Position(int x, int y) {
        }
        record DragDetail(Position start, Position end) {
        }

        // The client sends one flat key per expression
        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put("event.detail.start.x", 1);
        eventData.put("event.detail.start.y", 2);
        eventData.put("event.detail.end.x", 3);
        eventData.put("event.detail.end.y", 4);
        DomEvent event = new DomEvent(new Element("div"), "drag", eventData);

        DragDetail expected = new DragDetail(new Position(1, 2),
                new Position(3, 4));
        assertEquals(expected, event.getEventDetail(DragDetail.class));
        assertEquals(expected,
                event.getEventDetail(new TypeReference<DragDetail>() {
                }));
        // Maps get only the flat keys
        Map<String, Integer> detail = event
                .getEventDetail(new TypeReference<Map<String, Integer>>() {
                });
        assertEquals(Set.of("start.x", "start.y", "end.x", "end.y"),
                detail.keySet());
    }

    @Test
    void testGetEventDetailWithRecord() {
        // Test getEventDetail with a Java record
        record RgbColor(int r, int g, int b) {
        }

        ObjectNode eventData = JacksonUtils.createObjectNode();
        ObjectNode detailData = JacksonUtils.createObjectNode();
        detailData.put("r", 255);
        detailData.put("g", 128);
        detailData.put("b", 64);
        eventData.set("event.detail", detailData);

        DomEvent event = new DomEvent(new Element("element"), "color-change",
                eventData);

        RgbColor color = event.getEventDetail(RgbColor.class);

        assertNotNull(color, "Color should not be null");
        assertEquals(255, color.r(), "Red should be 255");
        assertEquals(128, color.g(), "Green should be 128");
        assertEquals(64, color.b(), "Blue should be 64");
    }

    public static class EventPayload {
        private String message;
        private int code;

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public int getCode() {
            return code;
        }

        public void setCode(int code) {
            this.code = code;
        }
    }

    @Test
    void testGetEventDetailWithBean() {
        // Test getEventDetail with a regular bean class
        ObjectNode eventData = JacksonUtils.createObjectNode();
        ObjectNode detailData = JacksonUtils.createObjectNode();
        detailData.put("message", "Hello World");
        detailData.put("code", 42);
        eventData.set("event.detail", detailData);

        DomEvent event = new DomEvent(new Element("element"), "custom-event",
                eventData);

        EventPayload payload = event.getEventDetail(EventPayload.class);

        assertNotNull(payload, "Payload should not be null");
        assertEquals("Hello World", payload.getMessage(),
                "Message should match");
        assertEquals(42, payload.getCode(), "Code should match");
    }

    @Test
    void testGetEventDetailWithTypeReference() {
        // Test getEventDetail with TypeReference for generic types
        ObjectNode eventData = JacksonUtils.createObjectNode();
        tools.jackson.databind.node.ArrayNode detailArray = JacksonUtils
                .createArrayNode();
        detailArray.add("first");
        detailArray.add("second");
        detailArray.add("third");
        eventData.set("event.detail", detailArray);

        DomEvent event = new DomEvent(new Element("element"), "list-change",
                eventData);

        List<String> items = event
                .getEventDetail(new TypeReference<List<String>>() {
                });

        assertNotNull(items, "Items should not be null");
        assertEquals(3, items.size(), "Should have 3 items");
        assertEquals("first", items.get(0), "First item");
        assertEquals("second", items.get(1), "Second item");
        assertEquals("third", items.get(2), "Third item");
    }

    @Test
    void testGetEventDetailReturnsNullWhenNotPresent() {
        // Test that getEventDetail returns null when event.detail is not
        // present
        ObjectNode eventData = JacksonUtils.createObjectNode();

        DomEvent event = new DomEvent(new Element("element"), "event",
                eventData);

        record SomeData(String value) {
        }
        SomeData data = event.getEventDetail(SomeData.class);

        assertNull(data, "Should return null when event.detail not present");
    }

    @Test
    void testGetEventDetailReturnsNullWhenNull() {
        // Test that getEventDetail returns null when event.detail is null
        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.set("event.detail", JacksonUtils.nullNode());

        DomEvent event = new DomEvent(new Element("element"), "event",
                eventData);

        record SomeData(String value) {
        }
        SomeData data = event.getEventDetail(SomeData.class);

        assertNull(data, "Should return null when event.detail is null");
    }

    // Helper for accessing package private API from other tests
    public static Set<String> getExpressions(
            ElementListenerMap elementListenerMap, String eventName) {
        return new HashSet<>(elementListenerMap.getExpressions(eventName));
    }

    private Set<String> getExpressions(String name) {
        return getExpressions(ns, name);
    }

    private ObjectNode collectEventSettings(String eventType) {
        List<NodeChange> changes = collectChanges(ns);
        assertEquals(1, changes.size());
        MapPutChange change = (MapPutChange) changes.get(0);
        assertEquals(eventType, change.getKey());
        return exportSettings(change);
    }

    private static ObjectNode exportSettings(MapPutChange change) {
        ObjectNode constantPoolUpdate = JacksonUtils.createObjectNode();
        ((ConstantPoolKey) change.getValue()).export(constantPoolUpdate);
        List<String> keys = JacksonUtils.getKeys(constantPoolUpdate);
        assertEquals(1, keys.size());
        return (ObjectNode) constantPoolUpdate.get(keys.get(0));
    }

    private static DomEvent createEvent(String type) {
        return new DomEvent(new Element("fake"), type,
                JacksonUtils.createObjectNode());
    }
}
