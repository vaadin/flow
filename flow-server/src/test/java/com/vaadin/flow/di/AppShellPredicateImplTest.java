/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.di;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.di.LookupInitializer.AppShellPredicateImpl;
import com.vaadin.flow.server.startup.AppShellPredicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppShellPredicateImplTest {

    private AppShellPredicate predicate = new AppShellPredicateImpl();

    private static class TestAppShellPredicateConfig
            implements AppShellConfigurator {

    }

    @Test
    void isShell_isAppShellConfigurator_returnsTrue() {
        assertTrue(predicate.isShell(TestAppShellPredicateConfig.class));
    }

    @Test
    void isShell_isNotAppShellConfigurator_returnsFalse() {
        assertFalse(predicate.isShell(List.class));
    }
}
