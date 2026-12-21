/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.auth;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

import net.jcip.annotations.NotThreadSafe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;

import com.vaadin.flow.di.DefaultInstantiator;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.InvalidMenuAccessControlException;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.VaadinService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NotThreadSafe
class DefaultInstantiatorMenuAccessControlTest {
    private ClassLoader contextClassLoader;
    private ClassLoader classLoader;

    @BeforeEach
    void init() throws NoSuchFieldException, IllegalAccessException,
            ClassNotFoundException {
        clearMenuAccessControlField();
        contextClassLoader = Thread.currentThread().getContextClassLoader();

        classLoader = Mockito.mock(ClassLoader.class);
        Mockito.when(classLoader.loadClass(Mockito.any()))
                .thenAnswer(AdditionalAnswers.delegatesTo(contextClassLoader));
        Thread.currentThread().setContextClassLoader(classLoader);
    }

    @AfterEach
    void destroy() throws NoSuchFieldException, IllegalAccessException {
        Thread.currentThread().setContextClassLoader(contextClassLoader);
    }

    @Test
    void defaultInstantiator_getMenuAccessControl_defaultMenuAccessControl()
            throws ClassNotFoundException {
        VaadinService service = Mockito.mock(VaadinService.class);
        mockLookup(service);
        DefaultInstantiator defaultInstantiator = new DefaultInstantiator(
                service);
        MenuAccessControl menuAccessControl = defaultInstantiator
                .getMenuAccessControl();
        assertNotNull(menuAccessControl);
        assertTrue(menuAccessControl instanceof DefaultMenuAccessControl);
        assertSame(menuAccessControl.getPopulateClientSideMenu(),
                MenuAccessControl.PopulateClientMenu.AUTOMATIC);
    }

    @Test
    void defaultInstantiator_getMenuAccessControl_customMenuAccessControl()
            throws ClassNotFoundException {
        String customMenuAccessControlClassName = "com.vaadin.flow.server.auth.CustomMenuAccessControl";

        VaadinService service = Mockito.mock(VaadinService.class);
        mockLookup(service);
        DefaultInstantiator defaultInstantiator = new DefaultInstantiator(
                service) {
            @Override
            protected String getInitProperty(String propertyName) {
                return customMenuAccessControlClassName;
            }
        };
        MenuAccessControl menuAccessControl = defaultInstantiator
                .getMenuAccessControl();
        assertNotNull(menuAccessControl);
        assertTrue(menuAccessControl instanceof CustomMenuAccessControl);
        assertSame(menuAccessControl.getPopulateClientSideMenu(),
                MenuAccessControl.PopulateClientMenu.ALWAYS);

        Mockito.verify(classLoader).loadClass(customMenuAccessControlClassName);
    }

    @Test
    void defaultInstantiator_getMenuAccessControlWithInvalidType_throwException() {
        VaadinService service = Mockito.mock(VaadinService.class);
        mockLookup(service);
        DefaultInstantiator defaultInstantiator = new DefaultInstantiator(
                service) {
            @Override
            protected String getInitProperty(String propertyName) {
                return "com.vaadin.flow.server.auth.InvalidMenuAccessControl";
            }
        };
        String errorMessage = assertThrows(
                InvalidMenuAccessControlException.class,
                () -> defaultInstantiator.getMenuAccessControl()).getMessage();
        assertEquals("Menu access control implementation class property '"
                + InitParameters.MENU_ACCESS_CONTROL
                + "' is set to 'com.vaadin.flow.server.auth.InvalidMenuAccessControl' but it's not "
                + MenuAccessControl.class.getSimpleName() + " implementation",
                errorMessage);
    }

    public static void clearMenuAccessControlField()
            throws NoSuchFieldException, IllegalAccessException {
        Field field = DefaultInstantiator.class
                .getDeclaredField("menuAccessControl");
        field.setAccessible(true);
        ((AtomicReference<MenuAccessControl>) field.get(null)).set(null);
        field.setAccessible(false);
    }

    private Lookup mockLookup(VaadinService service) {
        VaadinContext context = Mockito.mock(VaadinContext.class);
        Mockito.when(service.getContext()).thenReturn(context);

        Lookup lookup = Mockito.mock(Lookup.class);
        Mockito.when(context.getAttribute(Lookup.class)).thenReturn(lookup);
        return lookup;
    }
}
