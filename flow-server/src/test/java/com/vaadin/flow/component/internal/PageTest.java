/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.internal;

import java.util.Collection;

import net.jcip.annotations.NotThreadSafe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.shared.ui.Dependency;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotThreadSafe
class PageTest {
    private MockUI ui = new MockUI();
    private Page page = ui.getPage();

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
    }

    @Test
    void testAddNullStyleSheet() {
        assertThrows(IllegalArgumentException.class, () -> {
            page.addStyleSheet(null);
        });
    }

    @Test
    void testAddNullJavaScript() {
        assertThrows(IllegalArgumentException.class, () -> {
            page.addJavaScript(null);
        });
    }

    @Test
    void testJavasScriptExecutionCancel() {
        assertEquals(0, countPendingInvocations());

        PendingJavaScriptResult executeJavaScript = page
                .executeJs("window.alert('$0');", "foobar");

        assertEquals(1, countPendingInvocations());

        assertTrue(executeJavaScript.cancelExecution());

        assertEquals(0, countPendingInvocations());
    }

    @Test
    void testJavaScriptExecutionTooLateCancel() {
        assertEquals(0, countPendingInvocations());

        PendingJavaScriptResult executeJavaScript = page
                .executeJs("window.alert('$0');", "foobar");

        assertEquals(1, countPendingInvocations());

        assertEquals(1,
                ui.getInternals().dumpPendingJavaScriptInvocations().size());

        assertEquals(0, countPendingInvocations());

        assertFalse(executeJavaScript.cancelExecution());
    }

    @Test
    void addDynamicImport_dynamicDependencyIsAvaialbleViaGetPendingSendToClient() {
        page.addDynamicImport("foo");

        DependencyList list = ui.getInternals().getDependencyList();
        Collection<Dependency> dependencies = list.getPendingSendToClient();
        assertEquals(1, dependencies.size());
        Dependency dependency = dependencies.iterator().next();
        assertEquals("foo", dependency.getUrl());
    }

    private long countPendingInvocations() {
        return ui.getInternals().getPendingJavaScriptInvocations().count();
    }

}
