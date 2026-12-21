/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.internal.ComponentMetaData;
import com.vaadin.flow.component.internal.ComponentMetaData.SynchronizedPropertyInfo;
import com.vaadin.flow.dom.DisabledUpdateMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComponentMetaDataTest {

    @Tag(Tag.A)
    public static class Sample extends Component {

        @Synchronize(value = "bar", property = "baz")
        public String getFoo() {
            return null;
        }

        public String getBar() {
            return null;
        }
    }

    public interface HasFoo {
        @Synchronize(value = "bar", property = "baz", allowUpdates = DisabledUpdateMode.ALWAYS)
        String getFoo();
    }

    public static class SubClass extends Sample {

        @Override
        public String getFoo() {
            return null;
        }

        @Synchronize(value = "foo", property = "bar")
        public String getBaz() {
            return null;
        }
    }

    public static class ChangeSyncProperty extends Sample {

        @Override
        @Synchronize(value = "baz", property = "foo")
        public String getFoo() {
            return null;
        }
    }

    @Tag(Tag.A)
    public static class HasFooImpl extends Component implements HasFoo {

        @Override
        public String getFoo() {
            return null;
        }
    }

    public static class HasFooProtected extends Component {
        @Synchronize(value = "bar", property = "baz")
        protected String getFoo() {
            return null;
        }
    }

    public static class HasFooPackagePrivate extends Component {
        @Synchronize(value = "bar", property = "baz")
        String getFoo() {
            return null;
        }
    }

    public static class HasFooPrivate extends Component {
        @Synchronize(value = "bar", property = "baz")
        private String getFoo() {
            return null;
        }
    }

    @Test
    void synchronizedProperties_methodInClass() {
        assertFooProperty(Sample.class);
    }

    @Test
    void synchronizedProperties_methodInInterface() {
        assertFooProperty(HasFooImpl.class, DisabledUpdateMode.ALWAYS);
    }

    @Test
    void synchronizedProperties_protectedMethod() {
        assertFooProperty(HasFooProtected.class);
    }

    @Test
    void synchronizedProperties_packagePrivateMethod() {
        assertFooProperty(HasFooPackagePrivate.class);
    }

    @Test
    void synchronizedProperties_privateMethod() {
        assertFooProperty(HasFooPrivate.class);
    }

    @Test
    void synchronizedProperties_hasOverriddenMethod() {
        ComponentMetaData data = new ComponentMetaData(SubClass.class);

        Collection<SynchronizedPropertyInfo> props = data
                .getSynchronizedProperties();
        assertEquals(2, props.size());

        List<SynchronizedPropertyInfo> bazProps = props.stream()
                .filter(prop -> prop.getProperty().equals("baz"))
                .collect(Collectors.toList());
        assertEquals(1, bazProps.size());
        SynchronizedPropertyInfo info = bazProps.get(0);

        List<String> events = info.getEventNames().collect(Collectors.toList());
        assertEquals(1, events.size());
        assertEquals("bar", events.get(0));

        assertTrue(props.stream()
                .anyMatch(prop -> prop.getProperty().equals("bar")));
    }

    @Test
    void synchronizedProperties_overridesMethodAndProperty() {
        ComponentMetaData data = new ComponentMetaData(
                ChangeSyncProperty.class);

        Collection<SynchronizedPropertyInfo> props = data
                .getSynchronizedProperties();
        assertEquals(1, props.size());

        SynchronizedPropertyInfo info = props.iterator().next();
        assertEquals("foo", info.getProperty());

        List<String> events = info.getEventNames().collect(Collectors.toList());
        assertEquals(1, events.size());
        assertEquals("baz", events.get(0));
    }

    private void assertFooProperty(Class<? extends Component> clazz) {
        assertFooProperty(clazz, DisabledUpdateMode.ONLY_WHEN_ENABLED);
    }

    private void assertFooProperty(Class<? extends Component> clazz,
            DisabledUpdateMode mode) {
        ComponentMetaData data = new ComponentMetaData(clazz);

        Collection<SynchronizedPropertyInfo> props = data
                .getSynchronizedProperties();
        assertEquals(1, props.size());

        SynchronizedPropertyInfo info = props.iterator().next();
        assertEquals("baz", info.getProperty());

        assertEquals(mode, info.getUpdateMode());

        List<String> events = info.getEventNames().collect(Collectors.toList());
        assertEquals(1, events.size());
        assertEquals("bar", events.get(0));
    }
}
