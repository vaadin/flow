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
package com.vaadin.flow.spring;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import com.vaadin.flow.server.auth.AccessAnnotationChecker;
import com.vaadin.flow.server.auth.AccessPathChecker;
import com.vaadin.flow.server.auth.NavigationAccessControl;
import com.vaadin.flow.spring.security.AuthenticationContext;
import com.vaadin.flow.spring.security.NavigationAccessControlConfigurer;
import com.vaadin.flow.spring.security.NavigationAccessControlInitializer;
import com.vaadin.flow.spring.security.SpringAccessPathChecker;
import com.vaadin.flow.spring.security.SpringNavigationAccessControl;
import com.vaadin.flow.spring.security.SpringSecurityContentSecurityPolicyNonceProvider;
import com.vaadin.flow.spring.security.VaadinAwareSecurityContextHolderStrategy;
import com.vaadin.flow.spring.security.VaadinDefaultRequestCache;
import com.vaadin.flow.spring.security.VaadinRolePrefixHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SpringSecurityConfigurationTest {

    private final SecurityContextHolderStrategy installedStrategy = SecurityContextHolder
            .getContextHolderStrategy();

    @AfterEach
    void restoreStrategy() {
        SecurityContextHolder.setContextHolderStrategy(installedStrategy);
    }

    @Test
    void importWithoutSpringBoot_registersSecurityBeans() {
        try (AnnotationConfigWebApplicationContext context = createContext(
                SecurityConfig.class)) {
            assertThat(context.getBean(AccessPathChecker.class))
                    .isInstanceOf(SpringAccessPathChecker.class);
            assertThat(context.getBean(NavigationAccessControl.class))
                    .isInstanceOf(SpringNavigationAccessControl.class);
            assertThat(context.getBean(SecurityContextHolderStrategy.class))
                    .isInstanceOf(
                            VaadinAwareSecurityContextHolderStrategy.class);
            assertThat(context.getBeanNamesForType(AuthenticationContext.class))
                    .hasSize(1);
            assertThat(context
                    .getBeanNamesForType(VaadinDefaultRequestCache.class))
                    .hasSize(1);
            assertThat(context.getBeanNamesForType(
                    NavigationAccessControlInitializer.class)).hasSize(1);
            assertThat(context.getBeanNamesForType(
                    SpringSecurityContentSecurityPolicyNonceProvider.class))
                    .hasSize(1);
        }
    }

    @Test
    void applicationBeans_replaceDefaultBeans() {
        try (AnnotationConfigWebApplicationContext context = createContext(
                SecurityConfig.class, CustomBeans.class)) {
            CustomBeans custom = context.getBean(CustomBeans.class);
            assertThat(context.getBean(NavigationAccessControlConfigurer.class))
                    .isSameAs(custom.configurer);
            assertThat(context.getBean(AccessPathChecker.class))
                    .isSameAs(CustomBeans.PATH_CHECKER);
            assertThat(context.getBean(AccessAnnotationChecker.class))
                    .isSameAs(custom.annotationChecker);
            assertThat(context.getBean(VaadinRolePrefixHolder.class))
                    .isSameAs(custom.rolePrefixHolder);
            assertThat(context.getBean(AuthenticationContext.class))
                    .isSameAs(custom.authenticationContext);
            assertThat(context.getBean(SecurityContextHolderStrategy.class))
                    .isSameAs(custom.strategy);
            assertThat(SecurityContextHolder.getContextHolderStrategy())
                    .isSameAs(custom.strategy);
        }
    }

    @Test
    void accessPathChecker_appliesUrlMappingFromEnvironment() {
        AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty(RootMappedCondition.URL_MAPPING_PROPERTY,
                "/ui/*");
        context.setEnvironment(environment);
        context.register(SpringSecurityConfiguration.class,
                EvaluatorConfig.class);
        try (context) {
            context.refresh();
            WebInvocationPrivilegeEvaluator evaluator = context
                    .getBean(EvaluatorConfig.class).evaluator;
            Authentication user = new UsernamePasswordAuthenticationToken(
                    "user", "n/a",
                    AuthorityUtils.createAuthorityList("ROLE_USER"));

            context.getBean(AccessPathChecker.class).hasAccess("private", user,
                    role -> false);

            verify(evaluator).isAllowed(eq("/ui/private"), any());
        }
    }

    private static AnnotationConfigWebApplicationContext createContext(
            Class<?>... configurations) {
        AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(configurations);
        context.refresh();
        return context;
    }

    @Configuration
    @EnableWebSecurity
    @Import(SpringSecurityConfiguration.class)
    static class SecurityConfig {
    }

    @Configuration
    static class EvaluatorConfig {

        final WebInvocationPrivilegeEvaluator evaluator = mock(
                WebInvocationPrivilegeEvaluator.class);

        @Bean
        WebInvocationPrivilegeEvaluator evaluator() {
            return evaluator;
        }
    }

    @Configuration
    static class CustomBeans {

        static final AccessPathChecker PATH_CHECKER = (path, principal,
                roleChecker) -> true;

        final NavigationAccessControlConfigurer configurer = new NavigationAccessControlConfigurer();
        final AccessAnnotationChecker annotationChecker = new AccessAnnotationChecker();
        final VaadinRolePrefixHolder rolePrefixHolder = new VaadinRolePrefixHolder(
                "CUSTOM_");
        final SecurityContextHolderStrategy strategy = mock(
                SecurityContextHolderStrategy.class);
        final AuthenticationContext authenticationContext = new AuthenticationContext(
                strategy);

        @Bean
        NavigationAccessControlConfigurer customConfigurer() {
            return configurer;
        }

        @Bean
        AccessPathChecker customPathChecker() {
            return PATH_CHECKER;
        }

        @Bean
        AccessAnnotationChecker customAnnotationChecker() {
            return annotationChecker;
        }

        @Bean
        VaadinRolePrefixHolder customRolePrefixHolder() {
            return rolePrefixHolder;
        }

        @Bean
        AuthenticationContext customAuthenticationContext() {
            return authenticationContext;
        }

        @Bean
        SecurityContextHolderStrategy customStrategy() {
            return strategy;
        }
    }
}
