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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.ComponentTest.TestComponent;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.component.internal.KeyboardEvent;
import com.vaadin.flow.component.webcomponent.WebComponentUI;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.ConstantPoolKey;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.MessageDigestUtil;
import com.vaadin.flow.internal.change.MapPutChange;
import com.vaadin.flow.internal.change.NodeChange;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.internal.nodefeature.InertData;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.shared.Registration;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class ComponentEventBusTest {

    private static class EventTracker<T extends ComponentEvent<?>>
            implements ComponentEventListener<T> {
        private AtomicInteger eventHandlerCalled = new AtomicInteger(0);
        private AtomicReference<T> eventObject = new AtomicReference<>(null);

        @Override
        public void onComponentEvent(T e) {
            eventHandlerCalled.incrementAndGet();
            assertNull(eventObject.get(),
                    "Event object must be explicitly set to null before firing an event");
            eventObject.set(e);

        }

        public int getCalls() {
            return eventHandlerCalled.get();
        }

        public T getEvent() {
            return eventObject.get();
        }

        public void reset() {
            eventObject.set(null);
            eventHandlerCalled.set(0);
        }

        public void assertEventCalled(TestComponent source,
                boolean fromClient) {
            assertEquals(1, getCalls());
            assertEquals(source, getEvent().getSource());
            assertEquals(fromClient, getEvent().isFromClient());

        }

        public void assertEventNotCalled() {
            assertEquals(0, getCalls());
        }

        @Override
        public boolean equals(Object obj) {
            if (!super.equals(obj)) {
                return false;
            }

            @SuppressWarnings("unchecked")
            EventTracker<T> o = (EventTracker<T>) obj;
            return eventHandlerCalled.get() == o.eventHandlerCalled.get()
                    && eventObject.equals(o.eventObject);
        }
    }

    @Tag("button")
    private class TestButton extends Component implements ClickNotifier {

    }

    private void fireDomEvent(Component component, String domEvent,
            JsonNode eventData) {
        Element e = component.getElement();
        e.getNode().getFeature(ElementListenerMap.class).fireEvent(
                new com.vaadin.flow.dom.DomEvent(e, domEvent, eventData));

    }

    @Test
    void mappedDomEvent_fire() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();

        component.addListener(MappedToDomEvent.class, eventTracker);
        component.getEventBus().fireEvent(new MappedToDomEvent(component));

        eventTracker.assertEventCalled(component, false);
        assertEquals(32, eventTracker.getEvent().getSomeData());
        assertEquals("Default constructor",
                eventTracker.getEvent().getMoreData());

        eventTracker.reset();
        component.getEventBus()
                .fireEvent(new MappedToDomEvent(component, true));

        eventTracker.assertEventCalled(component, true);
        assertEquals(12, eventTracker.getEvent().getSomeData());
        assertEquals("Two arg constructor",
                eventTracker.getEvent().getMoreData());
    }

    @Test
    void serverEvent_fire() {
        AtomicInteger eventHandlerCalled = new AtomicInteger(0);
        AtomicReference<BigDecimal> dataValueInEvent = new AtomicReference<>(
                new BigDecimal(0));

        TestComponentWithServerEvent component = new TestComponentWithServerEvent();
        component.addServerEventListener(e -> {
            eventHandlerCalled.incrementAndGet();
            dataValueInEvent.set(e.getSomeValue());
        });

        component
                .fireEvent(new ServerEvent(component, new BigDecimal("12.22")));

        assertEquals(1, eventHandlerCalled.get());
        assertEquals(new BigDecimal("12.22"), dataValueInEvent.get());
    }

    @Test
    void serverNoDataEvent_fire() {
        TestComponent c = new TestComponent();
        EventTracker<ServerNoDataEvent> eventTracker = new EventTracker<>();
        c.addListener(ServerNoDataEvent.class, eventTracker);
        c.fireEvent(new ServerNoDataEvent(c, false));
        eventTracker.assertEventCalled(c, false);
        assertFalse(eventTracker.getEvent().isFromClient());
    }

    @Test
    void serverNoDataEvent_fire_noListeners() {
        TestComponent c = new TestComponent();
        c.fireEvent(new ServerNoDataEvent(c, false));
    }

    @Test
    void mappedDomEvent_fire_noListeners() {
        TestComponent c = new TestComponent();
        fireDomEvent(c, "dom-event", createMinimalEventData());
    }

    @Test
    void mappedDomEvent_fire_missingData() {
        TestComponent c = new TestComponent();
        EventTracker<MappedToDomEvent> eventListener = new EventTracker<>();
        c.addListener(MappedToDomEvent.class, eventListener);

        fireDomEvent(c, "dom-event", createData("event.someData", 2));

        eventListener.assertEventCalled(c, true);
        assertEquals(2, eventListener.getEvent().getSomeData());
        assertNull(eventListener.getEvent().getMoreData());
        assertFalse(eventListener.getEvent().getPrimitiveBoolean());
        assertNull(eventListener.getEvent().getObjectBoolean());
    }

    @Test
    void mappedDomEventWithElementEventData_clientReportsElement_mapsElement() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent child = new TestComponent();
        component.getElement().appendChild(child.getElement());
        ui.add(component);

        final EventTracker<MappedToDomEventWithElementData> listener = new EventTracker<>();
        component.addListener(MappedToDomEventWithElementData.class, listener);

        fireDomEvent(component, "dom-event", createStateNodeIdData("element",
                child.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        assertEquals(child.getElement(), listener.getEvent().getElement());
    }

    @Test
    void mappedDomEventWithComponentEventData_clientReportsTypeComponent_mapsComponent() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent child = new TestComponent();
        component.getElement().appendChild(child.getElement());
        ui.add(component);

        final EventTracker<MappedDomEventWithComponentData> listener = new EventTracker<>();
        component.addListener(MappedDomEventWithComponentData.class, listener);

        fireDomEvent(component, "dom-event", createStateNodeIdData("component",
                child.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        assertEquals(child, listener.getEvent().getComponent());
    }

    @Test
    void mappedDomEventWithComponentEventData_clientReportsConcreteComponents_mapsComponents() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent child = new TestComponent();
        final RouterLink routerLink = new RouterLink();
        component.getElement().appendChild(child.getElement());
        child.getElement().appendChild(routerLink.getElement());
        ui.add(component);

        final EventTracker<MappedDomEventWithRouterLinkData> listener = new EventTracker<>();
        component.addListener(MappedDomEventWithRouterLinkData.class, listener);

        fireDomEvent(component, "dom-event",
                createStateNodeIdData("component",
                        child.getElement().getNode().getId(), "router.link",
                        routerLink.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        assertEquals(routerLink, listener.getEvent().getRouterLink());
        assertEquals(child, listener.getEvent().getComponent());
    }

    @Test
    void mappedDomEventWithComponentEventData_clientReportsMissingComponent_mapsComponentAndNull() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent child = new TestComponent();
        final RouterLink routerLink = new RouterLink();
        component.getElement().appendChild(child.getElement());
        child.getElement().appendChild(routerLink.getElement());
        ui.add(component);

        final EventTracker<MappedDomEventWithRouterLinkData> listener = new EventTracker<>();
        component.addListener(MappedDomEventWithRouterLinkData.class, listener);

        // null data will be used if event data is missing
        fireDomEvent(component, "dom-event", createStateNodeIdData("component",
                routerLink.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        assertNull(listener.getEvent().getRouterLink());
        assertEquals(routerLink, listener.getEvent().getComponent());

        listener.reset();

        fireDomEvent(component, "dom-event", createStateNodeIdData(
                "router.link", routerLink.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        assertEquals(routerLink, listener.getEvent().getRouterLink());
        assertNull(listener.getEvent().getComponent());

        listener.reset();
    }

    @Test
    void mappedDomEventWithComponentEventData_clientReportsSiblingComponentToEventSource_mapsComponents() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent child = new TestComponent();
        final RouterLink routerLink = new RouterLink();
        ui.add(component, child, routerLink);

        final EventTracker<MappedDomEventWithRouterLinkData> listener = new EventTracker<>();
        component.addListener(MappedDomEventWithRouterLinkData.class, listener);

        fireDomEvent(component, "dom-event",
                createStateNodeIdData("component",
                        component.getElement().getNode().getId(), "router.link",
                        routerLink.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        assertEquals(routerLink, listener.getEvent().getRouterLink());
        assertEquals(component, listener.getEvent().getComponent());
    }

    @Test
    void mappedDomEventWithComponentEventData_clientReportsElementMissing_returnsNull() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent child = new TestComponent();
        component.getElement().appendChild(child.getElement());
        ui.add(component);

        final EventTracker<MappedDomEventWithComponentData> listener = new EventTracker<>();
        component.addListener(MappedDomEventWithComponentData.class, listener);

        fireDomEvent(component, "dom-event",
                createStateNodeIdData("component", -1));
        listener.assertEventCalled(component, true);
        assertNull(listener.getEvent().getComponent());
    }

    @Test
    void mappedDomEventWithComponentEventData_clientReportsMissingNodeIdReported_returnsNull() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent child = new TestComponent();
        component.getElement().appendChild(child.getElement());
        ui.add(component);

        final EventTracker<MappedDomEventWithComponentData> listener = new EventTracker<>();
        component.addListener(MappedDomEventWithComponentData.class, listener);

        fireDomEvent(component, "dom-event",
                createStateNodeIdData("component", 999999999));
        listener.assertEventCalled(component, true);
        assertNull(listener.getEvent().getComponent());
    }

    @Test
    void mappedDomEventWithElementOrComponentEventData_clientReportsStateNodeForInvisibleComponent_returnsNull() {
        final MockUI ui = new MockUI();
        final TestComponent component = new TestComponent();
        final TestComponent invisible = new TestComponent();
        component.getElement().appendChild(invisible.getElement());
        ui.add(component);

        final EventTracker<MappedToDomEventWithElementData> listener = new EventTracker<>();
        component.addListener(MappedToDomEventWithElementData.class, listener);

        invisible.setVisible(false);

        fireDomEvent(component, "dom-event", createStateNodeIdData("element",
                invisible.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        assertNull(listener.getEvent().getElement(),
                "Invisible elements/components should not be reported");
        listener.reset();

        final EventTracker<MappedDomEventWithComponentData> second = new EventTracker<>();
        component.addListener(MappedDomEventWithComponentData.class, second);

        fireDomEvent(component, "dom-event", createStateNodeIdData("component",
                invisible.getElement().getNode().getId()));
        listener.assertEventCalled(component, true);
        second.assertEventCalled(component, true);
        assertNull(listener.getEvent().getElement(),
                "Invisible elements/components should not be reported");
        assertNull(second.getEvent().getComponent(),
                "Invisible elements/components should not be reported");
    }

    private JsonNode createStateNodeIdData(String key, int value) {
        return createData(JsonConstants.MAP_STATE_NODE_EVENT_DATA + key, value);
    }

    private JsonNode createStateNodeIdData(String key, int value, String key2,
            int value2) {
        return createData(JsonConstants.MAP_STATE_NODE_EVENT_DATA + key, value,
                JsonConstants.MAP_STATE_NODE_EVENT_DATA + key2, value2);
    }

    private JsonNode createData(String key, Object value) {
        ObjectNode data = JacksonUtils.createObjectNode();
        data.set(key, JacksonCodec.encodeWithoutTypeInfo(value));
        return data;
    }

    private JsonNode createData(String key, Object value, String key2,
            Object value2) {
        ObjectNode data = JacksonUtils.createObjectNode();
        data.set(key, JacksonCodec.encodeWithoutTypeInfo(value));
        data.set(key2, JacksonCodec.encodeWithoutTypeInfo(value2));
        return data;
    }

    private JsonNode createCompleteEventData(int someData, String moreData) {
        ObjectNode data = JacksonUtils.createObjectNode();
        data.set("event.someData",
                JacksonCodec.encodeWithoutTypeInfo(someData));
        data.set("event.moreData",
                JacksonCodec.encodeWithoutTypeInfo(moreData));
        data.set("event.primitiveBoolean",
                JacksonCodec.encodeWithoutTypeInfo(false));
        data.set("event.objectBoolean",
                JacksonCodec.encodeWithoutTypeInfo(null));
        return data;
    }

    private JsonNode createMinimalEventData() {
        return createCompleteEventData(0, "");
    }

    @Test
    void domEvent_removeListener() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        Registration remover = component.addListener(MappedToDomEvent.class,
                eventTracker);
        remover.remove();

        JsonNode eventData = createCompleteEventData(42, "1");
        fireDomEvent(component, "dom-event", eventData);

        eventTracker.assertEventNotCalled();
        assertNoListeners(component.getEventBus());
    }

    private void assertNoListeners(ComponentEventBus eventBus) {
        assertTrue(eventBus.componentEventData.isEmpty());
    }

    @Test
    void domEvent_fireClientEvent() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        component.addListener(MappedToDomEvent.class, eventTracker);

        JsonNode eventData = createCompleteEventData(42, "1");
        fireDomEvent(component, "dom-event", eventData);

        eventTracker.assertEventCalled(component, true);
        MappedToDomEvent event = eventTracker.getEvent();
        assertEquals(42, event.getSomeData());
        assertEquals("1", event.getMoreData());
        assertFalse(event.getPrimitiveBoolean());
        assertNull(event.getObjectBoolean());
    }

    @Test
    void domEvent_fireServerEvent() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        component.addListener(MappedToDomEvent.class, eventTracker);

        JsonNode eventData = createCompleteEventData(42, "1");
        fireDomEvent(component, "dom-event", eventData);

        eventTracker.assertEventCalled(component, true);
        MappedToDomEvent event = eventTracker.getEvent();
        assertEquals(42, event.getSomeData());
        assertEquals("1", event.getMoreData());
        assertFalse(event.getPrimitiveBoolean());
        assertNull(event.getObjectBoolean());
    }

    @Test
    void nonDomEvent_removeListener() {
        TestComponent component = new TestComponent();
        EventTracker<ServerEvent> eventTracker = new EventTracker<>();
        Registration remover = component.addListener(ServerEvent.class,
                eventTracker);
        remover.remove();

        component.fireEvent(new ServerEvent(component, new BigDecimal("12.2")));

        eventTracker.assertEventNotCalled();
        assertNoListeners(component.getEventBus());
    }

    @Test
    void nonDomEvent_fireEvent() {
        TestComponent component = new TestComponent();
        EventTracker<ServerEvent> eventTracker = new EventTracker<>();
        component.addListener(ServerEvent.class, eventTracker);

        component.fireEvent(new ServerEvent(component, new BigDecimal("12.2")));

        eventTracker.assertEventCalled(component, false);
    }

    @Test
    void domEvent_addListenerWithDomListenerConsumer() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        component.getEventBus().addListener(MappedToDomEvent.class,
                eventTracker, domRegistration -> domRegistration.debounce(200));
    }

    @Test
    void nonDomEvent_addListenerWithDomListenerConsumer_throws() {
        TestComponent component = new TestComponent();
        EventTracker<ServerEvent> eventTracker = new EventTracker<>();
        assertThrows(IllegalArgumentException.class,
                () -> component.getEventBus().addListener(ServerEvent.class,
                        eventTracker,
                        domRegistration -> domRegistration.debounce(200)));
    }

    private int calls = 0;

    @Test
    void domEvent_addSameListenerTwice() {
        TestComponent component = new TestComponent();

        ComponentEventListener<MappedToDomEvent> listener = e -> calls++;

        Registration reg1 = component.addListener(MappedToDomEvent.class,
                listener);
        Registration reg2 = component.addListener(MappedToDomEvent.class,
                listener);

        assertEquals(1, component.getEventBus().componentEventData.size());
        assertEquals(2, component.getEventBus().componentEventData
                .get(MappedToDomEvent.class).size());

        fireDomEvent(component, "dom-event", createMinimalEventData());
        assertEquals(2, calls);

        reg1.remove();
        assertEquals(1, component.getEventBus().componentEventData.size());
        assertEquals(1, component.getEventBus().componentEventData
                .get(MappedToDomEvent.class).size());

        fireDomEvent(component, "dom-event", createMinimalEventData());

        assertEquals(3, calls);

        reg2.remove();
        assertEquals(0, component.getEventBus().componentEventData.size());

        fireDomEvent(component, "dom-event", createMinimalEventData());
        assertEquals(3, calls);
    }

    @Test
    void multipleEventsForSameDomEvent_removeListener() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        EventTracker<MappedToDomNoDataEvent> eventTracker2 = new EventTracker<>();

        Registration remover = component.addListener(MappedToDomEvent.class,
                eventTracker);
        Registration remover2 = component
                .addListener(MappedToDomNoDataEvent.class, eventTracker2);
        remover.remove();

        JsonNode eventData = createCompleteEventData(42, "1");
        fireDomEvent(component, "dom-event", eventData);

        eventTracker.assertEventNotCalled();
        eventTracker2.assertEventCalled(component, true);
        remover2.remove();

        assertNoListeners(component.getEventBus());
    }

    @Test
    void multipleEventsForSameDomEvent_fireEvent() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        EventTracker<MappedToDomNoDataEvent> eventTracker2 = new EventTracker<>();

        component.addListener(MappedToDomEvent.class, eventTracker);
        component.addListener(MappedToDomNoDataEvent.class, eventTracker2);

        JsonNode eventData = createCompleteEventData(42, "19");
        fireDomEvent(component, "dom-event", eventData);

        eventTracker.assertEventCalled(component, true);
        assertEquals("19", eventTracker.getEvent().getMoreData());
        assertEquals(42, eventTracker.getEvent().getSomeData());
        assertEquals(component, eventTracker.getEvent().getSource());

        eventTracker2.assertEventCalled(component, true);
    }

    @Test
    void multipleListenersForSameEvent_fireEvent() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        EventTracker<MappedToDomEvent> eventTracker2 = new EventTracker<>();

        component.addListener(MappedToDomEvent.class, eventTracker);
        component.addListener(MappedToDomEvent.class, eventTracker2);

        JsonNode eventData = createCompleteEventData(42, "19");
        fireDomEvent(component, "dom-event", eventData);

        eventTracker.assertEventCalled(component, true);
        eventTracker2.assertEventCalled(component, true);
        assertEquals("19", eventTracker.getEvent().getMoreData());
        assertEquals("19", eventTracker2.getEvent().getMoreData());
        assertEquals(42, eventTracker.getEvent().getSomeData());
        assertEquals(42, eventTracker2.getEvent().getSomeData());
        assertEquals(component, eventTracker.getEvent().getSource());
        assertEquals(component, eventTracker2.getEvent().getSource());
    }

    @Test
    void multipleListenersForSameEvent_removeListener() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        EventTracker<MappedToDomEvent> eventTracker2 = new EventTracker<>();

        Registration remover = component.addListener(MappedToDomEvent.class,
                eventTracker);
        Registration remover2 = component.addListener(MappedToDomEvent.class,
                eventTracker2);
        remover.remove();

        JsonNode eventData = createCompleteEventData(42, "19");
        fireDomEvent(component, "dom-event", eventData);

        eventTracker.assertEventNotCalled();
        eventTracker2.assertEventCalled(component, true);
        assertEquals("19", eventTracker2.getEvent().getMoreData());
        assertEquals(42, eventTracker2.getEvent().getSomeData());
        assertEquals(component, eventTracker2.getEvent().getSource());
        remover2.remove();
        assertNoListeners(component.getEventBus());
    }

    @Test
    void invalidEventConstructor_addListener() {
        TestComponent c = new TestComponent();
        assertThrows(IllegalArgumentException.class,
                () -> c.addListener(InvalidMappedToDomEvent.class, e -> {
                }));
    }

    @Test
    void invalidEventDataInConstructor_addListener() {
        TestComponent c = new TestComponent();
        assertThrows(IllegalArgumentException.class,
                () -> c.addListener(MappedToDomInvalidEventData.class, e -> {
                }));
    }

    @Test
    void multipleEventDataConstructors_addListener() {
        TestComponent c = new TestComponent();
        assertThrows(IllegalArgumentException.class, () -> c
                .addListener(MappedToDomEventMultipleConstructors.class, e -> {
                }));
    }

    @Test
    void hasListeners_nullEventType_throws() {
        ComponentEventBus eventBus = new ComponentEventBus(new TestComponent());
        assertThrows(IllegalArgumentException.class,
                () -> eventBus.hasListener(null));
    }

    @Test
    void getListeners_nullEventType_throws() {
        ComponentEventBus eventBus = new ComponentEventBus(new TestComponent());
        assertThrows(IllegalArgumentException.class,
                () -> eventBus.getListeners(null));
    }

    @Test
    void getListeners_eventType_listenersCollection() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        Registration remover = component.addListener(MappedToDomEvent.class,
                eventTracker);
        Collection<?> listeners = component
                .getListeners(MappedToDomEvent.class);
        assertEquals(1, listeners.size());
        remover.remove();
    }

    @Test
    void getListeners_subclassOfEventType_listenersCollection() {
        TestComponent component = new TestComponent();
        EventTracker<KeyPressEvent> eventTracker = new EventTracker<>();
        EventTracker<KeyUpEvent> eventTracker2 = new EventTracker<>();
        Registration remover = component.addListener(KeyPressEvent.class,
                eventTracker);
        Registration remover2 = component.addListener(KeyUpEvent.class,
                eventTracker2);
        Collection<?> listeners = component.getListeners(KeyboardEvent.class);
        assertEquals(2, listeners.size());
        remover.remove();
        remover2.remove();
    }

    @Test
    void getListeners_notExistingEventType_emptyListenersCollection() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEvent> eventTracker = new EventTracker<>();
        Registration remover = component.addListener(MappedToDomEvent.class,
                eventTracker);
        Collection<?> listeners = component.getListeners(ServerEvent.class);
        assertTrue(listeners.isEmpty());
        remover.remove();
    }

    @Test
    void testFireEvent_noListeners_eventBusNotCreated() {
        AtomicInteger eventBusCreated = new AtomicInteger();
        TestComponent c = new TestComponent() {
            @Override
            public ComponentEventBus getEventBus() {
                eventBusCreated.incrementAndGet();
                return super.getEventBus();
            }
        };
        c.fireEvent(new ServerEvent(c, new BigDecimal(0)));

        assertEquals(0, eventBusCreated.get());
    }

    @Test
    void eventUnregisterListener_insideListener() {
        TestComponent c = new TestComponent();
        c.addListener(ServerEvent.class, e -> {
            e.unregisterListener();
        });
        assertTrue(c.hasListener(ServerEvent.class));
        c.fireEvent(new ServerEvent(c, new BigDecimal(0)));
        assertFalse(c.hasListener(ServerEvent.class));
    }

    @Test
    void eventUnregisterListener_insideListenerTwice_removedOnce() {
        TestComponent c = new TestComponent();
        c.addListener(ServerEvent.class, e -> {
            e.unregisterListener();
            e.unregisterListener();
        });

        c.fireEvent(new ServerEvent(c, new BigDecimal(0)));

        assertFalse(c.hasListener(ServerEvent.class));
    }

    @Test
    void eventUnregisterListener_registrationRemovedAfterwards_removedOnce() {
        TestComponent c = new TestComponent();
        Registration registration = c.addListener(ServerEvent.class,
                ComponentEvent::unregisterListener);

        c.fireEvent(new ServerEvent(c, new BigDecimal(0)));
        registration.remove();

        assertFalse(c.hasListener(ServerEvent.class));
    }

    @Test
    void removeRegistrationTwice_removedOnce() {
        TestComponent c = new TestComponent();
        Registration registration = c.addListener(ServerEvent.class, e -> {
        });

        registration.remove();
        registration.remove();

        assertFalse(c.hasListener(ServerEvent.class));
    }

    @Test
    void eventUnregisterListener_outsideListenerTwiceThrows() {
        TestComponent c = new TestComponent();
        AtomicReference<ServerEvent> storedEvent = new AtomicReference<>();
        c.addListener(ServerEvent.class, e -> {
            storedEvent.set(e);
        });
        c.fireEvent(new ServerEvent(c, new BigDecimal(0)));
        assertThrows(IllegalStateException.class,
                () -> storedEvent.get().unregisterListener());
    }

    @Test // #7826
    void addListener_eventDataExpressionsPresent_constantPoolKeyNotCreatedAfterEachExpression() {
        final TestButton button = new TestButton();
        try (MockedStatic<MessageDigestUtil> util = mockStatic(
                MessageDigestUtil.class)) {
            util.when(() -> MessageDigestUtil.sha256(anyString())).thenReturn(
                    new byte[] { 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, });
            button.addClickListener(event -> {
            });
            util.verifyNoInteractions();
        }
    }

    @DomEvent("element-data-event")
    public static class ElementDataEvent extends ComponentEvent<Component> {
        // Only the event data annotations of the parameters are used
        public ElementDataEvent(Component source, boolean fromClient,
                @EventData("event.target") Element target, // NOSONAR
                @EventData("element.parentNode") Component parent,
                @EventData("event.detail") int detail) {
            super(source, fromClient);
        }
    }

    @Test
    void addListener_elementAndComponentEventData_sameExpressionsAsAddEventDataElement() {
        TestComponent component = new TestComponent();
        Element element = new Element("div");

        component.addListener(ElementDataEvent.class, event -> {
        });
        element.addEventListener("element-data-event", event -> {
        }).addEventDataElement("event.target")
                .addEventDataElement("element.parentNode")
                .addEventData("event.detail");

        Set<String> expressions = component.getElement().getNode()
                .getFeature(ElementListenerMap.class)
                .getExpressions("element-data-event");
        assertEquals(3, expressions.size());
        assertEquals(element.getNode().getFeature(ElementListenerMap.class)
                .getExpressions("element-data-event"), expressions);
    }

    @DomEvent(value = "offset-event", filter = BUTTON_FILTER)
    public static class OffsetEvent extends ComponentEvent<Component> {
        private final double offset;

        // Only the event data annotations of the parameters are used
        public OffsetEvent(Component source, boolean fromClient,
                @EventData(OFFSET) double offset,
                @EventData("event.clientX") double clientX, // NOSONAR
                @EventData(PATH_TARGET) Element target) { // NOSONAR
            super(source, fromClient);
            this.offset = offset;
        }
    }

    private static final String OFFSET = "event.clientX - element.offsetLeft";
    private static final String PATH_TARGET = "event.composedPath()[0]";
    private static final String BUTTON_FILTER = "event.button === 0";

    @Test
    @SuppressWarnings("unchecked")
    void addListener_bundledEventDataAndFilter_checkedInTheBundle() {
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            new TestComponent().addListener(OffsetEvent.class, event -> {
            });

            ArgumentCaptor<Supplier<Collection<String>>> ids = ArgumentCaptor
                    .forClass(Supplier.class);
            // Event data and filters can always run as strings
            bundleUtils.verify(() -> BundleUtils.verifyJsFunctionsBundled(
                    eq(OffsetEvent.class), ids.capture(), eq(true)));
            assertEquals(
                    Set.of(BundledEventData.getFunctionId(OFFSET),
                            BundledEventData.getFunctionId(PATH_TARGET),
                            BundledEventData.getFunctionId(BUTTON_FILTER)),
                    Set.copyOf(ids.getValue().get()));
        }
    }

    @DomEvent("plain-event")
    public static class PlainEvent extends ComponentEvent<Component> {
        public PlainEvent(Component source, boolean fromClient,
                @EventData("event.detail") int detail) { // NOSONAR
            super(source, fromClient);
        }
    }

    @DomEvent(value = "filtered-event", filter = BUTTON_FILTER)
    public static class FilterOnlyEvent extends ComponentEvent<Component> {
        public FilterOnlyEvent(Component source, boolean fromClient,
                @EventData("event.detail") int detail) { // NOSONAR
            super(source, fromClient);
        }
    }

    @DomEvent("data-event")
    public static class DataOnlyEvent extends ComponentEvent<Component> {
        public DataOnlyEvent(Component source, boolean fromClient,
                @EventData(OFFSET) double offset) { // NOSONAR
            super(source, fromClient);
        }
    }

    static Stream<Arguments> eventsWithOneBundledFunction() {
        // Either a bundled filter or bundled event data is enough to check
        // the event type, and only its own function is checked
        return Stream.of(Arguments.of(FilterOnlyEvent.class, BUTTON_FILTER),
                Arguments.of(DataOnlyEvent.class, OFFSET));
    }

    @ParameterizedTest
    @MethodSource("eventsWithOneBundledFunction")
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void addListener_bundledFilterOrEventDataOnly_checkedInTheBundle(
            Class eventType, String expression) {
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            new TestComponent().addListener(eventType, event -> {
            });

            ArgumentCaptor<Supplier<Collection<String>>> ids = ArgumentCaptor
                    .forClass(Supplier.class);
            bundleUtils.verify(() -> BundleUtils.verifyJsFunctionsBundled(
                    eq(eventType), ids.capture(), eq(true)));
            assertEquals(Set.of(BundledEventData.getFunctionId(expression)),
                    Set.copyOf(ids.getValue().get()));
        }
    }

    @Test
    void addListener_bundleCheckRefusesEventType_throwsAndAddsNoListener() {
        TestComponent component = new TestComponent();
        IllegalStateException refused = new IllegalStateException("refused");
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            // As in production mode with a policy and a bundle that lacks
            // the event data
            bundleUtils
                    .when(() -> BundleUtils.verifyJsFunctionsBundled(
                            eq(OffsetEvent.class), any(), eq(true)))
                    .thenThrow(refused);

            assertSame(refused, assertThrows(IllegalStateException.class,
                    () -> component.addListener(OffsetEvent.class, event -> {
                    })));
        }

        assertFalse(component.hasListener(OffsetEvent.class));
        assertEquals(Set.of(),
                component.getElement().getNode()
                        .getFeature(ElementListenerMap.class)
                        .getExpressions("offset-event"));
    }

    @Test
    void addListener_onlyPropertyPaths_notCheckedInTheBundle() {
        try (MockedStatic<BundleUtils> bundleUtils = mockStatic(
                BundleUtils.class, CALLS_REAL_METHODS)) {
            new TestComponent().addListener(PlainEvent.class, event -> {
            });

            bundleUtils.verify(
                    () -> BundleUtils.verifyJsFunctionsBundled(
                            eq(PlainEvent.class), any(), anyBoolean()),
                    never());
        }
    }

    @Test
    void addListener_expressionEventDataAndFilter_sentAsTheFunctionsOfTheBundle() {
        TestComponent component = new TestComponent();
        AtomicReference<OffsetEvent> received = new AtomicReference<>();
        component.addListener(OffsetEvent.class, received::set);
        ElementListenerMap listenerMap = component.getElement().getNode()
                .getFeature(ElementListenerMap.class);

        ConstantPoolKey key = (ConstantPoolKey) collectSettingsValue(
                listenerMap, "offset-event");
        ObjectNode exported = JacksonUtils.createObjectNode();
        key.export(exported);
        JsonNode settings = exported.get(key.getId());

        assertEquals(BundledEventData.getFunctionId(OFFSET),
                settings.get(OFFSET).get(JsonConstants.EVENT_SETTINGS_FUNCTION)
                        .asString());
        assertTrue(settings.get("event.clientX").isBoolean(),
                "the client reads a property path without compiling it");
        // A value mapped to an element runs the function of its expression,
        // and the client maps what the function returns to a state node
        JsonNode mapped = settings
                .get(JsonConstants.MAP_STATE_NODE_EVENT_DATA + PATH_TARGET);
        assertEquals(BundledEventData.getFunctionId(PATH_TARGET),
                mapped.get(JsonConstants.EVENT_SETTINGS_FUNCTION).asString());
        assertTrue(mapped.get(JsonConstants.EVENT_SETTINGS_MAP_ELEMENT)
                .asBoolean());
        assertFalse(settings.get(OFFSET)
                .has(JsonConstants.EVENT_SETTINGS_MAP_ELEMENT));
        // The filter runs the function of the bundle as well
        assertEquals(BundledEventData.getFunctionId(BUTTON_FILTER),
                settings.get(BUTTON_FILTER)
                        .get(JsonConstants.EVENT_SETTINGS_FUNCTION).asString());

        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put(OFFSET, 42.5);
        eventData.put(BUTTON_FILTER, false);
        fireDomEvent(component, "offset-event", eventData);
        assertNull(received.get());
        eventData.put(BUTTON_FILTER, true);
        fireDomEvent(component, "offset-event", eventData);
        assertEquals(42.5, received.get().offset);
    }

    private static Object collectSettingsValue(ElementListenerMap listenerMap,
            String eventType) {
        List<NodeChange> changes = new ArrayList<>();
        listenerMap.collectChanges(changes::add);
        return changes.stream().filter(MapPutChange.class::isInstance)
                .map(MapPutChange.class::cast)
                .filter(change -> eventType.equals(change.getKey())).findFirst()
                .orElseThrow().getValue();
    }

    @Test
    void addListener_nullListener_failFast() {
        final TestButton button = new TestButton();
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> button.addListener(ServerEvent.class, null));
        assertTrue(ex.getMessage()
                .contains("component event listener cannot be null"));
    }

    @Test
    void eventWithBeanParameter_beanDeserialized() {
        // Test that @EventData works with bean types, not just primitives
        TestComponent c = new TestComponent();
        EventTracker<EventWithBeanData> eventTracker = new EventTracker<>();
        c.addListener(EventWithBeanData.class, eventTracker);

        // Create event data with nested structure
        ObjectNode detailNode = JacksonUtils.createObjectNode();
        detailNode.put("clientX", 100);
        detailNode.put("clientY", 200);
        detailNode.put("button", 0);

        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.set("event.detail", detailNode);

        c.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new com.vaadin.flow.dom.DomEvent(c.getElement(),
                        "bean-event", eventData));

        assertEquals(1, eventTracker.getCalls(),
                "Event should have been fired");
        EventWithBeanData event = eventTracker.getEvent();
        assertNotNull(event, "Event should not be null");
        assertNotNull(event.getDetails(), "Details should not be null");
        assertEquals(100, event.getDetails().getClientX(),
                "ClientX should be 100");
        assertEquals(200, event.getDetails().getClientY(),
                "ClientY should be 200");
        assertEquals(0, event.getDetails().getButton(), "Button should be 0");
    }

    @Test
    void inertElement_domEventWithoutAllowInert_listenerNotCalled() {
        TestComponent component = new TestComponent();

        // Make element inert first
        InertData inertData = component.getElement().getNode()
                .getFeature(InertData.class);
        inertData.setInertSelf(true);
        inertData.generateChangesFromEmpty();

        // Add listener after element is inert
        EventTracker<MappedToDomNoDataEvent> eventTracker = new EventTracker<>();
        component.addListener(MappedToDomNoDataEvent.class, eventTracker);

        // Fire event
        fireDomEvent(component, "dom-event", JacksonUtils.createObjectNode());

        // Listener should not be called because element is inert
        eventTracker.assertEventNotCalled();
    }

    @Test
    void inertElement_domEventWithAllowInert_listenerCalled() {
        TestComponent component = new TestComponent();

        // Make element inert first
        InertData inertData = component.getElement().getNode()
                .getFeature(InertData.class);
        inertData.setInertSelf(true);
        inertData.generateChangesFromEmpty();

        // Add listener after element is inert
        EventTracker<MappedToDomEventWithAllowInert> eventTracker = new EventTracker<>();
        component.addListener(MappedToDomEventWithAllowInert.class,
                eventTracker);

        // Fire event
        fireDomEvent(component, "dom-event", JacksonUtils.createObjectNode());

        // Listener should be called because allowInert is true
        eventTracker.assertEventCalled(component, true);
    }

    @Test
    void inertWebComponentUI_connectWebComponentEvent_listenerCalled() {
        // Embedded web components share a single WebComponentUI and are
        // attached as children of its element. A modal opened by one of them
        // makes the WebComponentUI inert, so the connect event for any other
        // embedded web component must still be delivered (allowInert).
        MockUI ui = new MockUI();

        InertData inertData = ui.getElement().getNode()
                .getFeature(InertData.class);
        inertData.setInertSelf(true);
        inertData.generateChangesFromEmpty();

        EventTracker<WebComponentUI.WebComponentConnectEvent> eventTracker = new EventTracker<>();
        ComponentUtil.addListener(ui,
                WebComponentUI.WebComponentConnectEvent.class, eventTracker);

        ObjectNode eventData = JacksonUtils.createObjectNode();
        eventData.put("tag", "my-component");
        eventData.put("id", "id-1");
        eventData.put("userAssignedId", "user-id-1");
        eventData.set("attributeValues", JacksonUtils.createObjectNode());

        fireDomEvent(ui, "connect-web-component", eventData);

        assertEquals(1, eventTracker.getCalls(),
                "Connect event must be delivered even when the WebComponentUI is inert");
    }

    @Test
    void nonInertElement_domEventWithAllowInert_listenerCalled() {
        TestComponent component = new TestComponent();
        EventTracker<MappedToDomEventWithAllowInert> eventTracker = new EventTracker<>();
        component.addListener(MappedToDomEventWithAllowInert.class,
                eventTracker);

        // Element is not inert (default)

        // Fire event
        fireDomEvent(component, "dom-event", JacksonUtils.createObjectNode());

        // Listener should be called normally
        eventTracker.assertEventCalled(component, true);
    }
}
