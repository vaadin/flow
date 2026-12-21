/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.security;

import jakarta.servlet.http.HttpSession;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedHttpSession;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VaadinAwareSecurityContextHolderStrategyTest {

    private VaadinAwareSecurityContextHolderStrategy vaadinAwareSecurityContextHolderStrategy;

    @BeforeEach
    void setup() {
        vaadinAwareSecurityContextHolderStrategy = new VaadinAwareSecurityContextHolderStrategy();
        CurrentInstance.clearAll();
    }

    @AfterEach
    void teardown() {
        CurrentInstance.clearAll();
    }

    @Test
    void currentSessionOverrides() {
        VaadinSession vaadinSession = Mockito.mock(VaadinSession.class);
        HttpSession httpSession = Mockito.mock(HttpSession.class);
        Mockito.when(vaadinSession.getSession())
                .thenReturn(new WrappedHttpSession(httpSession));
        SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Mockito.when(httpSession.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY))
                .thenReturn(securityContext);
        VaadinSession.setCurrent(vaadinSession);

        vaadinAwareSecurityContextHolderStrategy
                .setContext(Mockito.mock(SecurityContext.class));
        assertEquals(securityContext,
                vaadinAwareSecurityContextHolderStrategy.getContext());
    }

    @Test
    void detachedSessionWorks() {
        VaadinSession vaadinSession = Mockito.mock(VaadinSession.class);
        Mockito.when(vaadinSession.getSession()).thenReturn(null);
        VaadinSession.setCurrent(vaadinSession);

        SecurityContext explicit = Mockito.mock(SecurityContext.class);
        vaadinAwareSecurityContextHolderStrategy.setContext(explicit);
        assertEquals(explicit,
                vaadinAwareSecurityContextHolderStrategy.getContext());
    }

    @Test
    void explicitUsedWhenNoSessionAvailable() {
        SecurityContext explicit = Mockito.mock(SecurityContext.class);
        vaadinAwareSecurityContextHolderStrategy.setContext(explicit);
        assertEquals(explicit,
                vaadinAwareSecurityContextHolderStrategy.getContext());
    }

    @Test
    void getContext_invalidateSession_getsThreadSecurityContext() {
        SecurityContext explicit = Mockito.mock(SecurityContext.class);
        vaadinAwareSecurityContextHolderStrategy.setContext(explicit);

        VaadinSession vaadinSession = Mockito.mock(VaadinSession.class);
        HttpSession httpSession = Mockito.mock(HttpSession.class);
        Mockito.when(vaadinSession.getSession())
                .thenReturn(new WrappedHttpSession(httpSession));
        Mockito.doThrow(IllegalStateException.class).when(httpSession)
                .getAttribute(
                        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        VaadinSession.setCurrent(vaadinSession);

        assertEquals(explicit,
                vaadinAwareSecurityContextHolderStrategy.getContext());
    }
}
