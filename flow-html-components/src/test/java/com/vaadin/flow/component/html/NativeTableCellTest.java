/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.html;

import org.junit.jupiter.api.Test;

import static com.vaadin.flow.component.html.AssertUtils.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NativeTableCellTest extends ComponentTest {
    // Actual test methods in super class

    @Override
    protected void addProperties() {
        addProperty("colspan", int.class, 1, 2, false, false);
        addProperty("rowspan", int.class, 1, 2, false, false);
    }

    @Test
    void colspanMustBeNonNegative() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        assertThrows(IllegalArgumentException.class, () -> cell.setColspan(-1));
    }

    @Test
    void setColspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        cell.setColspan(2);
        assertEquals("2", cell.getElement().getAttribute("colspan"),
                "Colspan should be 2");
    }

    @Test
    void getDefaultColspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        int colspan = cell.getColspan();
        assertEquals(1, colspan, "Default colspan should be 1");
    }

    @Test
    void getColspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        cell.getElement().setAttribute("colspan", "2");
        assertEquals(2, cell.getColspan(), "Colspan should be 2");
    }

    @Test
    void resetColspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        cell.getElement().setAttribute("colspan", "2");
        cell.resetColspan();
        assertNull(cell.getElement().getAttribute("colspan"),
                "Element should not have colspan attribute");
    }

    @Test
    void rowspanMustNonNegative() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        assertThrows(IllegalArgumentException.class, () -> cell.setRowspan(-1));
    }

    @Test
    void setRowspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        cell.setRowspan(2);
        assertEquals("2", cell.getElement().getAttribute("rowspan"),
                "Rowspan should be 2");
    }

    @Test
    void getDefaultRowspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        int rowspan = cell.getRowspan();
        assertEquals(1, rowspan, "Default rowspan should be 1");
    }

    @Test
    void getRowspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        cell.getElement().setAttribute("rowspan", "2");
        assertEquals(2, cell.getRowspan(), "Rowspan should be 2");
    }

    @Test
    void resetRowspan() {
        NativeTableCell cell = (NativeTableCell) getComponent();
        cell.setRowspan(2);
        cell.resetRowspan();
        assertNull(cell.getElement().getAttribute("rowspan"),
                "Element should not have rowspan attribute");
    }

}
