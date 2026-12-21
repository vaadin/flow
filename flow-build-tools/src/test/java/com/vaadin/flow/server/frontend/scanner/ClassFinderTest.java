/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.frontend.scanner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.server.frontend.NodeTestComponents;
import com.vaadin.flow.server.frontend.scanner.ClassFinder.DefaultClassFinder;
import com.vaadin.flow.server.frontend.scanner.ScannerTestComponents.Component1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClassFinderTest {

    private final class FakeClassLoader extends ClassLoader {
        private final ClassLoader realClassLoader;

        private FakeClassLoader(ClassLoader realClassLoader) {
            super(null);
            this.realClassLoader = realClassLoader;
        }

        protected Class<?> findClass(String name)
                throws ClassNotFoundException {
            try {
                byte[] bytes = IOUtils
                        .toByteArray(realClassLoader.getResourceAsStream(
                                name.replace(".", "/") + ".class"));
                return defineClass(name, bytes, 0, bytes.length);
            } catch (IOException e) {
                throw new ClassNotFoundException("Failed", e);
            }
        }
    }

    private static class TestList extends ArrayList<String> {

    }

    @Test
    void should_Fail_when_DifferentClasLoader() {
        ClassLoader loader = new ClassLoader() {
            @Override
            public Class<?> loadClass(String name)
                    throws ClassNotFoundException {
                throw new ClassNotFoundException();
            }
        };

        DefaultClassFinder finder = new DefaultClassFinder(loader,
                Component1.class);
        assertThrows(ClassNotFoundException.class,
                () -> finder.loadClass(Component1.class.getName()));
    }

    @Test
    void should_LoadClasses() throws Exception {
        DefaultClassFinder finder = new DefaultClassFinder(
                new HashSet<>(Arrays.asList(Component1.class)));
        assertNotNull(finder.loadClass(Component1.class.getName()));
    }

    @Test
    void should_LoadClasses_when_NoClassListProvided() throws Exception {
        DefaultClassFinder finder = new DefaultClassFinder(
                Collections.emptySet());
        assertNotNull(finder.loadClass(Component1.class.getName()));
    }

    @Test
    void getSubTypesOf_returnsPlainSubtypes() {
        DefaultClassFinder finder = new DefaultClassFinder(new HashSet<>(
                Arrays.asList(Double.class, Integer.class, String.class)));
        Set<Class<? extends Number>> subTypes = finder
                .getSubTypesOf(Number.class);
        assertEquals(2, subTypes.size());
        assertTrue(subTypes.contains(Double.class));
        assertTrue(subTypes.contains(Integer.class));
    }

    @Test
    void getSubTypesOf_returnsGenericSubtypes() {
        DefaultClassFinder finder = new DefaultClassFinder(new HashSet<>(
                Arrays.asList(ArrayList.class, TestList.class, String.class)));
        Set<Class<? extends List>> subTypes = finder.getSubTypesOf(List.class);
        assertEquals(2, subTypes.size());
        assertTrue(subTypes.contains(ArrayList.class));
        assertTrue(subTypes.contains(TestList.class));
    }

    @Test
    void orderIsDeterministic() {
        Set<Class<?>> testClasses = new HashSet<>();
        testClasses.add(NodeTestComponents.ExtraImport.class);
        testClasses.add(NodeTestComponents.VaadinBowerComponent.class);
        testClasses.add(NodeTestComponents.TranslatedImports.class);
        Set<Class<?>> allClasses = new DefaultClassFinder(testClasses)
                .getSubTypesOf(Object.class);
        LinkedHashSet<Class<?>> expected = new LinkedHashSet<>();
        expected.add(NodeTestComponents.ExtraImport.class);
        expected.add(NodeTestComponents.TranslatedImports.class);
        expected.add(NodeTestComponents.VaadinBowerComponent.class);
        assertEquals(expected, allClasses);
    }

    public static class TestClass1 {

    }

    @Test
    void defaultsToContextClassLoader() throws Exception {
        ClassLoader contextClassLoader = Thread.currentThread()
                .getContextClassLoader();

        ClassLoader loader1 = new FakeClassLoader(contextClassLoader);
        ClassLoader loader2 = new FakeClassLoader(contextClassLoader);
        Class<?> cls1 = loader1.loadClass(
                "com.vaadin.flow.server.frontend.scanner.ClassFinderTest$TestClass1");
        Class<?> cls2 = loader2.loadClass(
                "com.vaadin.flow.server.frontend.scanner.ClassFinderTest$TestClass1");

        assertEquals(loader1, cls1.getClassLoader());
        assertEquals(loader2, cls2.getClassLoader());

        DefaultClassFinder finder = new DefaultClassFinder(Set.of(cls1, cls2));
        assertEquals(contextClassLoader, finder.getClassLoader());
    }

}
