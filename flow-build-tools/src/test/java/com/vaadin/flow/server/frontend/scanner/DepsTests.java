/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.frontend.scanner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dependency.JsModule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DepsTests {

    public static final List<String> UI_IMPORTS;

    static {
        JsModule[] annotations = UI.class.getAnnotationsByType(JsModule.class);
        UI_IMPORTS = Arrays.stream(annotations).map(JsModule::value).toList();
    }

    public static <T> List<T> merge(Map<ChunkInfo, List<T>> values) {
        LinkedHashSet<T> result = new LinkedHashSet<>();
        values.forEach((key, value) -> result.addAll(value));
        return new ArrayList<>(result);
    }

    /**
     * Checks that all urls are imported in the given order and that nothing
     * else is imported.
     */
    public static void assertImports(Map<ChunkInfo, List<String>> actualUrls,
            String... expectedUrls) {
        List<String> actual = merge(actualUrls);
        assertEquals(List.of(expectedUrls), actual);
    }

    /**
     * Checks whether a given import line originates from a UI annotation.
     * Handles both raw annotation values and resolved paths (e.g.
     * {@code ./geolocation.js} resolving to
     * {@code Frontend/generated/jar-resources/geolocation.js}).
     */
    public static boolean isUiImport(String importLine) {
        return UI_IMPORTS.stream().anyMatch(uiImport -> {
            String match = uiImport.startsWith("./") ? uiImport.substring(2)
                    : uiImport;
            return importLine.contains(match);
        });
    }

    public static void assertImportsExcludingUI(
            Map<ChunkInfo, List<String>> actualUrls, String... expectedUrls) {
        for (ChunkInfo key : actualUrls.keySet()) {
            actualUrls.get(key).removeIf(DepsTests::isUiImport);
        }
        assertImports(actualUrls, expectedUrls);
    }

    public static void assertImportsWithFilter(
            Map<ChunkInfo, List<String>> actualUrls, Predicate<String> filter,
            String... expectedUrls) {
        assertEquals(List.of(expectedUrls), merge(actualUrls).stream()
                .filter(filter).collect(Collectors.toList()));
    }

    /**
     * Checks that all urls are imported, does not care if something else also
     * is imported.
     */
    public static void assertHasImports(Map<ChunkInfo, List<String>> modules,
            String... urls) {
        List<String> all = merge(modules);
        assertTrue(all.containsAll(List.of(urls)));
    }

    static void assertCss(Map<ChunkInfo, List<CssData>> actual,
            List<CssData> expected) {
        Collection<CssData> all = merge(actual);
        assertEquals(expected, all);
    }

    public static <T> void assertImportCount(int expected,
            Map<ChunkInfo, List<T>> imports) {
        assertEquals(expected, merge(imports).size());
    }

}
