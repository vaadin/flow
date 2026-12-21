/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.dom.impl;

import java.util.LinkedHashMap;
import java.util.stream.Collectors;

import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.Style;
import com.vaadin.flow.dom.StyleUtil;

/**
 * Emulates the <code>style</code> attribute by delegating to
 * {@link Element#getStyle()}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 1.0
 */
public class StyleAttributeHandler extends CustomAttribute {

    private static final String ERROR_PARSING_STYLE = "Error parsing style '%s': %s";

    @Override
    public boolean hasAttribute(Element element) {
        return element.getStyle().getNames().findAny().isPresent();
    }

    @Override
    public String getAttribute(Element element) {
        if (!hasAttribute(element)) {
            return null;
        }
        Style style = element.getStyle();

        return style.getNames().map(styleName -> {
            return StyleUtil.stylePropertyToAttribute(styleName) + ":"
                    + style.get(styleName);
        }).collect(Collectors.joining(";"));
    }

    @Override
    public void setAttribute(Element element, String attributeValue) {
        Style style = element.getStyle();
        style.clear();
        parseStyles(attributeValue).forEach(style::set);
    }

    private static final char COLON = ':';
    private static final char SEMICOLON = ';';
    private static final char PARENTHESIS_OPEN = '(';
    private static final char PARENTHESIS_CLOSED = ')';

    /**
     * Parses the given style string and populates the given style object with
     * the found styles.
     *
     * @param styleString
     *            the string to parse
     * @return a map containing the found style rules
     */
    public static LinkedHashMap<String, String> parseStyles(
            String styleString) {
        try {
            LinkedHashMap<String, String> parsedStyles = new LinkedHashMap<>();
            StringBuilder nameBuffer = new StringBuilder();
            StringBuilder valueBuffer = new StringBuilder();
            boolean nameRead = false;
            int parenthesisOpen = 0;
            for (int i = 0; i < styleString.length(); i++) {
                char c = styleString.charAt(i);
                if (nameRead) {
                    boolean valueTerminated = false;
                    if (c == PARENTHESIS_OPEN) {
                        parenthesisOpen++;
                    } else if (c == PARENTHESIS_CLOSED) {
                        parenthesisOpen--;
                    } else if (parenthesisOpen == 0 && c == SEMICOLON) {
                        valueTerminated = true;
                    }
                    if (valueTerminated) {
                        addRule(nameBuffer, valueBuffer, parsedStyles);
                        nameBuffer = new StringBuilder();
                        valueBuffer = new StringBuilder();
                        nameRead = false;
                    } else {
                        valueBuffer.append(c);
                    }
                } else {
                    if (c == COLON) {
                        nameRead = true;
                    } else {
                        nameBuffer.append(c);
                    }
                }
            }
            if (nameRead) {
                addRule(nameBuffer, valueBuffer, parsedStyles);
            } else if (!nameBuffer.isEmpty()) {
                throw new IllegalArgumentException(
                        "Value for CSS rule was not found.");
            }
            return parsedStyles;
        } catch (Exception ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    protected static void addRule(StringBuilder nameBuffer,
            StringBuilder valueBuffer,
            LinkedHashMap<String, String> parsedStyles)
            throws IllegalArgumentException {
        var name = nameBuffer.toString().trim();
        var value = valueBuffer.toString().trim();
        if (name.isEmpty() || value.isEmpty()) {
            throw new IllegalArgumentException(
                    "Style rule must contain name and value");
        }
        parsedStyles.put(name, value);
    }

    @Override
    public void removeAttribute(Element element) {
        element.getStyle().clear();
    }
}
