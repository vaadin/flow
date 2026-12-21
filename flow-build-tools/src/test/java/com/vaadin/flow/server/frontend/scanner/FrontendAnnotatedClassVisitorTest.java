/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.frontend.scanner;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontendAnnotatedClassVisitorTest {

    private FrontendAnnotatedClassVisitor visitor;

    @BeforeEach
    void setup() {
        ClassFinder finder = new ClassFinder.DefaultClassFinder(
                getClass().getClassLoader(), TestAnnotation.class,
                AnnotatedClass.class, ValuesForKey.class, DefaultValues.class);
        visitor = new FrontendAnnotatedClassVisitor(finder,
                TestAnnotation.class.getName());
    }

    @Test
    void getValues_noAnnotationsFound_returnEmptySet() {
        // No class visited yet, so no annotations processed
        Set<String> values = visitor.getValues("value");
        assertTrue(values.isEmpty(), "Values set should be empty");
        values = visitor.getValues("other");
        assertTrue(values.isEmpty(), "Others set should be empty");
    }

    @Test
    void getValuesForKey_noAnnotationsFound_returnEmptySet() {
        // No class visited yet, so no annotations processed
        Set<String> values = visitor.getValuesForKey("value", "Bar", "other");
        assertTrue(values.isEmpty(), "Values set should be empty");
    }

    @Test
    void getValue_noAnnotationsFound_shouldThrowException() {
        assertThrows(IllegalArgumentException.class, () -> {
            // No annotations found, so getValue should throw an exception
            visitor.getValue("value");
        });
    }

    @Test
    void getValue_multipleAnnotationsFound_shouldThrowException() {
        visitor.visitClass(AnnotatedClass.class.getName());
        assertThrows(IllegalArgumentException.class,
                () -> visitor.getValue("value"));
    }

    @Test
    void getValues_defaultValues_returnsEmptySet() {
        // Default values are ignored by getValues, only explicitly defined
        // attributes are returned
        visitor.visitClass(DefaultValues.class.getName());
        assertTrue(visitor.getValues("value").isEmpty());
        assertTrue(visitor.getValues("other").isEmpty());
    }

    @Test
    void getValues_returnsOrderedSet() {
        visitor.visitClass(AnnotatedClass.class.getName());

        List<String> values = new ArrayList<>(visitor.getValues("value"));
        assertEquals(List.of("Bar", "Baz", "OnlyValue"), values);

        values = new ArrayList<>(visitor.getValues("other"));
        assertEquals(List.of("aa", "bb", "OnlyOther"), values);

        visitor.visitClass(ValuesForKey.class.getName());

        values = new ArrayList<>(visitor.getValues("value"));
        assertEquals(List.of("Bar", "Baz", "OnlyValue", "Hey", "Ho"), values);

        values = new ArrayList<>(visitor.getValues("other"));
        assertEquals(
                List.of("aa", "bb", "OnlyOther", "zz", "11", "yy", "22", "xx"),
                values);
    }

    @Test
    void getValuesForKey_returnsMatchingValues() {
        visitor.visitClass(ValuesForKey.class.getName());

        List<String> values = new ArrayList<>(
                visitor.getValuesForKey("value", "Hey", "other"));
        assertEquals(List.of("zz", "yy", "xx"), values);
        values = new ArrayList<>(
                visitor.getValuesForKey("value", "Ho", "other"));
        assertEquals(List.of("11", "22"), values);
    }

    @Test
    void getValuesForKey_defaultValues_returnsEmptySet() {
        visitor.visitClass(DefaultValues.class.getName());
        assertTrue(
                visitor.getValuesForKey("value", "default", "other").isEmpty());
    }

    @Test
    void getValue_attributeNotDefined_returnsDefaultValue() {
        visitor.visitClass(DefaultValues.class.getName());
        assertEquals("default", visitor.getValue("value"));
        assertEquals("other", visitor.getValue("other"));
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @Inherited
    @Repeatable(TestAnnotation.Container.class)
    private @interface TestAnnotation {
        String value() default "default";

        String other() default "other";

        @Retention(RetentionPolicy.RUNTIME)
        @Target(ElementType.TYPE)
        @Inherited
        @Documented
        @interface Container {
            TestAnnotation[] value();
        }
    }

    @TestAnnotation(value = "Bar", other = "aa")
    @TestAnnotation(value = "Baz", other = "bb")
    @TestAnnotation(value = "OnlyValue")
    @TestAnnotation(other = "OnlyOther")
    @TestAnnotation
    private static class AnnotatedClass {
    }

    @TestAnnotation(value = "Hey", other = "zz")
    @TestAnnotation(value = "Ho", other = "11")
    @TestAnnotation(value = "Hey", other = "yy")
    @TestAnnotation(value = "Ho", other = "22")
    @TestAnnotation(value = "Hey", other = "xx")
    private static class ValuesForKey {
    }

    @TestAnnotation
    private static class DefaultValues {
    }

}
