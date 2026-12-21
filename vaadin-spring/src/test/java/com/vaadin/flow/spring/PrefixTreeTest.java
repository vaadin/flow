/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring;

import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrefixTreeTest {

    @Test
    void hasPrefix_containsPrefix_returnsTrue() {
        PrefixTree prefixTree = new PrefixTree(
                Arrays.asList("com/sun", "antlr", "ch/quos/logback"));
        assertTrue(prefixTree.hasPrefix("antlr"));
        assertTrue(prefixTree.hasPrefix("com/sun/test"));
        assertTrue(prefixTree.hasPrefix("com/sun"));
    }

    @Test
    void hasPrefix_doesNotContainPrefix_returnsFalse() {
        PrefixTree prefixTree = new PrefixTree(
                Arrays.asList("com/sun", "antlr", "ch/quos/logback"));
        assertFalse(prefixTree.hasPrefix(""));
        assertFalse(prefixTree.hasPrefix("a"));
        assertFalse(prefixTree.hasPrefix("test"));
        assertFalse(prefixTree.hasPrefix("com/su"));
    }

    @Test
    void hasPrefix_emptyTree_returnsFalse() {
        PrefixTree prefixTree = new PrefixTree(Collections.emptyList());
        assertFalse(prefixTree.hasPrefix("a"));
    }

}
