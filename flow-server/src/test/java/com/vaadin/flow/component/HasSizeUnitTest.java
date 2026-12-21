/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HasSizeUnitTest {

    @Tag("div")
    public static class HasSizeComponent extends Component implements HasSize {

    }

    @Test
    void setWidthFloat() {
        HasSizeComponent c = new HasSizeComponent();
        for (Unit unit : Unit.values()) {
            c.setWidth(100, unit);
            assertEquals("100.0" + unit.toString(), c.getWidth());
        }
    }

    @Test
    void setMinWidthFloat() {
        HasSizeComponent c = new HasSizeComponent();
        for (Unit unit : Unit.values()) {
            c.setMinWidth(100, unit);
            assertEquals("100.0" + unit.toString(), c.getMinWidth());
        }
    }

    @Test
    void setMaxWidthFloat() {
        HasSizeComponent c = new HasSizeComponent();
        for (Unit unit : Unit.values()) {
            c.setMaxWidth(100, unit);
            assertEquals("100.0" + unit.toString(), c.getMaxWidth());
        }
    }

    @Test
    void setHeightFloat() {
        HasSizeComponent c = new HasSizeComponent();
        for (Unit unit : Unit.values()) {
            c.setHeight(100, unit);
            assertEquals("100.0" + unit.toString(), c.getHeight());
        }
    }

    @Test
    void setMinHeightFloat() {
        HasSizeComponent c = new HasSizeComponent();
        for (Unit unit : Unit.values()) {
            c.setMinHeight(100, unit);
            assertEquals("100.0" + unit.toString(), c.getMinHeight());
        }
    }

    @Test
    void setMaxHeightFloat() {
        HasSizeComponent c = new HasSizeComponent();
        for (Unit unit : Unit.values()) {
            c.setMaxHeight(100, unit);
            assertEquals("100.0" + unit.toString(), c.getMaxHeight());
        }
    }

    @Test
    void getUnit() {
        for (Unit unit : Unit.values()) {
            String cssSize = 100f + unit.toString();
            Optional<Unit> theUnit = Unit.getUnit(cssSize);
            assertTrue(theUnit.isPresent());
            assertEquals(theUnit.get(), unit);
        }
    }

    @Test
    void getSize() {
        for (Unit unit : Unit.values()) {
            String cssSize = 100f + unit.toString();
            float size = Unit.getSize(cssSize);
            assertEquals(100f, size, 0.01);
        }
        for (Unit unit : Unit.values()) {
            String cssSize = unit.toString();
            float size = Unit.getSize(cssSize);
            assertEquals(0f, size, 0.01);
        }
    }

    @Test
    void getSizeException() {
        assertThrows(NumberFormatException.class, () -> {
            String cssSize = "10a0px";
            float size = Unit.getSize(cssSize);
        });
    }

    @Test
    void getSizeNoUnit() {
        assertThrows(IllegalArgumentException.class, () -> {
            String cssSize = "100";
            float size = Unit.getSize(cssSize);
        });
    }

    @Test
    void getSizeNoValidUnit() {
        assertThrows(IllegalArgumentException.class, () -> {
            String cssSize = "100p";
            float size = Unit.getSize(cssSize);
        });
    }

}
