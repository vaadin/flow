/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.startup;

import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.server.VaadinContext;

import static org.junit.jupiter.api.Assertions.assertThrows;

class ApplicationConfigurationTest {

    @Test
    void get_contextHasNoLookup_iseIsThrown() {
        assertThrows(IllegalStateException.class, () -> {
            VaadinContext context = Mockito.spy(VaadinContext.class);
            Mockito.when(context.getAttribute(Lookup.class)).thenReturn(null);
            Mockito.doAnswer(invocation -> invocation
                    .getArgument(1, Supplier.class).get()).when(context)
                    .getAttribute(Mockito.any(), Mockito.any());
            ApplicationConfiguration.get(context);
        });
    }

}
