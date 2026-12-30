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

import java.util.Optional;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.core.GrantedAuthorityDefaults;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator;

import com.vaadin.flow.server.auth.AccessAnnotationChecker;
import com.vaadin.flow.server.auth.AccessPathChecker;
import com.vaadin.flow.spring.security.AuthenticationContext;
import com.vaadin.flow.spring.security.NavigationAccessControlConfigurer;
import com.vaadin.flow.spring.security.RequestUtil;
import com.vaadin.flow.spring.security.VaadinRolePrefixHolder;

/**
 * Spring Boot auto-configuration class for the Flow Spring Security
 * integration.
 * <p>
 * This configuration, together with the beans it exposes (such as
 * {@link RequestUtil}), is only applied when Spring Security is on the
 * classpath, as required by the {@link ConditionalOnClass} on
 * {@link WebSecurityCustomizer}. The {@code spring-security-config} dependency
 * is optional in the Vaadin Spring support, so an application that relies on
 * these beans has to add it explicitly; otherwise the whole configuration is
 * skipped and the beans are not created.
 * <p>
 * In a Spring Boot application this class is registered automatically through
 * the auto-configuration import mechanism. A Spring application without Spring
 * Boot imports {@link SpringSecurityConfiguration} instead, which registers the
 * same beans.
 *
 * @author Vaadin Ltd
 *
 * @since 17.0
 */
@AutoConfiguration
@ConditionalOnClass(WebSecurityCustomizer.class)
@EnableConfigurationProperties(VaadinConfigurationProperties.class)
public class SpringSecurityAutoConfiguration
        extends SpringSecurityConfiguration {

    /**
     * Creates the auto configuration. Spring instantiates it.
     */
    public SpringSecurityAutoConfiguration() {
        // Default constructor
    }

    @Bean
    @ConditionalOnMissingBean
    @Override
    NavigationAccessControlConfigurer navigationAccessControlConfigurerCustomizer() {
        return super.navigationAccessControlConfigurerCustomizer();
    }

    @Bean
    @ConditionalOnMissingBean
    @Override
    public AccessPathChecker accessPathChecker(RequestUtil requestUtil,
            @Lazy WebInvocationPrivilegeEvaluator evaluator) {
        return super.accessPathChecker(requestUtil, evaluator);
    }

    /**
     * Creates the default route path access checker.
     *
     * @param vaadinProperties
     *            vaadin configuration properties
     * @param evaluator
     *            URI privileges evaluator
     * @return the default route path access checker
     * @since 24.3
     * @deprecated the bean is registered by
     *             {@link #accessPathChecker(RequestUtil, WebInvocationPrivilegeEvaluator)}
     *             instead; this method is no longer called by Spring
     */
    @Deprecated(since = "25.5", forRemoval = true)
    public AccessPathChecker accessPatchChecker(
            VaadinConfigurationProperties vaadinProperties,
            WebInvocationPrivilegeEvaluator evaluator) {
        return createAccessPathChecker(vaadinProperties.getUrlMapping(),
                evaluator);
    }

    @Bean
    @ConditionalOnMissingBean
    @Override
    public AccessAnnotationChecker accessAnnotationChecker() {
        return super.accessAnnotationChecker();
    }

    @Bean
    @ConditionalOnMissingBean
    @Override
    public VaadinRolePrefixHolder vaadinRolePrefixHolder(
            Optional<GrantedAuthorityDefaults> grantedAuthorityDefaults) {
        return super.vaadinRolePrefixHolder(grantedAuthorityDefaults);
    }

    @Bean
    @ConditionalOnMissingBean
    @Override
    AuthenticationContext authenticationContext() {
        return super.authenticationContext();
    }

    @Bean
    @ConditionalOnMissingBean
    @Override
    SecurityContextHolderStrategy vaadinAwareSecurityContextHolderStrategy() {
        return super.vaadinAwareSecurityContextHolderStrategy();
    }
}
