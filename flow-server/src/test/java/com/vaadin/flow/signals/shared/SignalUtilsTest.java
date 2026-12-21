/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.signals.shared;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.TestUtil;
import com.vaadin.flow.signals.shared.impl.SignalTree;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

class SignalUtilsTest {

    @Test
    void treeOf_returnsSignalsUnderlyingTree() {
        SignalTree tree = Mockito.mock(SignalTree.class);
        AbstractSharedSignal<?> signal = Mockito
                .mock(AbstractSharedSignal.class);
        Mockito.when(signal.tree()).thenReturn(tree);
        assertSame(tree, SignalUtils.treeOf(signal));
        Mockito.verify(signal, Mockito.times(1)).tree();

    }

    @Test
    void isValid_callsSignalsIsValid() {
        AbstractSharedSignal<?> signal = Mockito
                .mock(AbstractSharedSignal.class);
        SignalCommand command = TestUtil.writeRootValueCommand();
        Mockito.when(signal.isValid(any())).thenReturn(true);
        assertTrue(SignalUtils.isValid(signal, command));
        Mockito.verify(signal, Mockito.times(1)).isValid(command);
    }
}
