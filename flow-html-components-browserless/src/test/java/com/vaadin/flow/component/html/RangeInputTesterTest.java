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
package com.vaadin.flow.component.html;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.browserless.ViewPackages;
import com.vaadin.flow.component.UI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ViewPackages
class RangeInputTesterTest extends AbstractHtmlTesterTest {

    private RangeInput component;
    private RangeInputTester tester;

    @BeforeEach
    void init() {
        component = new RangeInput();
        component.setMin(-20);
        component.setMax(20);
        UI.getCurrent().add(component);
        tester = new RangeInputTester(component);
    }

    @Test
    void setValue_validValues_setAndFireFromClient() {
        List<Boolean> fromClient = new ArrayList<>();
        component.addValueChangeListener(
                event -> fromClient.add(event.isFromClient()));

        tester.setValue(12.0);
        assertEquals(12.0, component.getValue());
        assertEquals(12.0, tester.getValue());

        tester.setValue(-20.0);
        assertEquals(-20.0, component.getValue());

        tester.setValue(20.0);
        assertEquals(20.0, component.getValue());

        assertEquals(List.of(true, true, true), fromClient);
    }

    @Test
    void setValue_outOfRange_throws() {
        IllegalArgumentException belowMin = assertThrows(
                IllegalArgumentException.class, () -> tester.setValue(-21.0));
        assertTrue(belowMin.getMessage().contains("-21.0"),
                belowMin.getMessage());

        IllegalArgumentException aboveMax = assertThrows(
                IllegalArgumentException.class, () -> tester.setValue(21.0));
        assertTrue(aboveMax.getMessage().contains("21.0"),
                aboveMax.getMessage());

        assertEquals(0.0, component.getValue());
    }

    @Test
    void setValue_null_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> tester.setValue(null));
    }

    @Test
    void setValue_notMatchingStep_throws() {
        component.setStep(3.0);
        component.setValue(1.0);

        tester.setValue(7.0);
        assertEquals(7.0, component.getValue());

        assertThrows(IllegalArgumentException.class,
                () -> tester.setValue(8.0));
        assertEquals(7.0, component.getValue());
    }

    @Test
    void setValue_undefinedStep_anyValueAccepted() {
        component.setStep(null);

        tester.setValue(12.3);

        assertEquals(12.3, component.getValue());
    }

    @Test
    void getValue_disabled_returnsValue() {
        component.setValue(4.0);
        component.setEnabled(false);

        assertEquals(4.0, tester.getValue());
    }

    @Test
    void getValue_hidden_throws() {
        component.setVisible(false);

        assertThrows(IllegalStateException.class, tester::getValue);
    }

    @Test
    void changeValue_disabledOrHidden_throws() {
        component.setEnabled(false);
        assertThrows(IllegalStateException.class, () -> tester.setValue(12.0));
        assertThrows(IllegalStateException.class, tester::increase);
        assertThrows(IllegalStateException.class, tester::decrease);

        component.setEnabled(true);
        component.setVisible(false);
        assertThrows(IllegalStateException.class, () -> tester.setValue(12.0));

        assertEquals(0.0, component.getValue());
    }

    @Test
    void increaseAndDecrease_moveByStep() {
        tester.increase();
        assertEquals(1.0, component.getValue());
        tester.increase(5);
        assertEquals(6.0, component.getValue());

        tester.decrease();
        assertEquals(5.0, component.getValue());
        tester.decrease(10);
        assertEquals(-5.0, component.getValue());
    }

    @Test
    void increaseAndDecrease_fractionalStep_keepPrecision() {
        component.setStep(0.1);
        component.setValue(0.2);

        tester.increase();
        assertEquals(0.3, component.getValue());

        tester.decrease(2);
        assertEquals(0.1, component.getValue());

        tester.setValue(0.4);
        assertEquals(0.4, component.getValue());
    }

    @Test
    void increaseAndDecrease_beyondRange_throws() {
        assertThrows(IllegalArgumentException.class, () -> tester.increase(21));
        assertThrows(IllegalArgumentException.class, () -> tester.decrease(21));
        assertEquals(0.0, component.getValue());
    }

    @Test
    void increaseAndDecrease_negativeTimes_throws() {
        assertThrows(IllegalArgumentException.class, () -> tester.increase(-1));
        assertThrows(IllegalArgumentException.class, () -> tester.decrease(-1));
    }

    @Test
    void increaseAndDecrease_undefinedStep_throws() {
        component.setStep(null);

        assertThrows(IllegalStateException.class, tester::increase);
        assertThrows(IllegalStateException.class, tester::decrease);
    }
}
