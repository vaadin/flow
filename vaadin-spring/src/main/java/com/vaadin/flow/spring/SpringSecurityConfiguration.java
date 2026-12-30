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

import jakarta.servlet.Filter;

import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Fallback;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.config.core.GrantedAuthorityDefaults;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.AuthorizationManagerWebInvocationPrivilegeEvaluator.HttpServletRequestTransformer;
import org.springframework.security.web.access.PathPatternRequestTransformer;
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator;
import org.springframework.security.web.context.AbstractSecurityWebApplicationInitializer;
import org.springframework.security.web.debug.DebugFilter;

import com.vaadin.flow.server.auth.AccessAnnotationChecker;
import com.vaadin.flow.server.auth.AccessPathChecker;
import com.vaadin.flow.server.auth.AnnotatedViewAccessChecker;
import com.vaadin.flow.server.auth.NavigationAccessChecker;
import com.vaadin.flow.server.auth.NavigationAccessControl;
import com.vaadin.flow.server.auth.RoutePathAccessChecker;
import com.vaadin.flow.spring.security.AuthenticationContext;
import com.vaadin.flow.spring.security.NavigationAccessControlConfigurer;
import com.vaadin.flow.spring.security.NavigationAccessControlInitializer;
import com.vaadin.flow.spring.security.RequestUtil;
import com.vaadin.flow.spring.security.SpringAccessPathChecker;
import com.vaadin.flow.spring.security.SpringNavigationAccessControl;
import com.vaadin.flow.spring.security.SpringSecurityContentSecurityPolicyNonceProvider;
import com.vaadin.flow.spring.security.VaadinAwareSecurityContextHolderStrategy;
import com.vaadin.flow.spring.security.VaadinDefaultRequestCache;
import com.vaadin.flow.spring.security.VaadinRolePrefixHolder;

/**
 * Registers the beans of the Flow Spring Security integration in a Spring
 * application that does not use Spring Boot, such as a Spring MVC application
 * set up with {@link VaadinMVCWebAppInitializer}.
 * <p>
 * Import it next to Spring Security's own configuration, and make sure
 * {@code spring-security-config} is on the classpath:
 *
 * <pre>
 * <code>
 * &#64;Configuration
 * &#64;EnableWebSecurity
 * &#64;Import(SpringSecurityConfiguration.class)
 * public class MyWebSecurity {
 *
 *     &#64;Bean
 *     SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
 *         return http.with(VaadinSecurityConfigurer.vaadin(), configurer -&gt; {
 *             configurer.loginView(MyLoginView.class);
 *         }).build();
 *     }
 * }
 * </code>
 * </pre>
 * <p>
 * An application can replace the {@link NavigationAccessControlConfigurer},
 * {@link AccessPathChecker}, {@link AccessAnnotationChecker},
 * {@link VaadinRolePrefixHolder}, {@link AuthenticationContext} and
 * {@link SecurityContextHolderStrategy} beans by defining its own bean of the
 * same type. The beans registered here are {@link Fallback} candidates, so the
 * application's bean is injected instead.
 * <p>
 * The application must also register the Spring Security filter, for example
 * with a class that extends {@link AbstractSecurityWebApplicationInitializer}.
 * Without the filter, Spring Security does not check any request.
 * <p>
 * A Spring Boot application must not import this class.
 * {@link SpringSecurityAutoConfiguration} registers the same beans under the
 * same names. With Spring Boot's default settings, the import makes startup
 * fail with a {@code BeanDefinitionOverrideException}.
 *
 * @author Vaadin Ltd
 */
@NullMarked
// Not a @Configuration, so that a component scan of this package does not
// register the beans a second time next to the auto-configuration.
// Field injection keeps the public no-argument constructor that
// SpringSecurityAutoConfiguration has always had; Spring sets the fields
// before any bean method runs.
@SuppressWarnings({ "java:S6813", "java:S2637" })
public class SpringSecurityConfiguration {

    @Autowired
    private ObjectProvider<SecurityContextHolderStrategy> securityContextHolderStrategy;

    /**
     * The transformer the privilege evaluator applies to the request built for
     * a path, when the application defines one.
     */
    @Autowired
    private ObjectProvider<HttpServletRequestTransformer> privilegeEvaluatorRequestTransformer;

    @Autowired
    private BeanFactory beanFactory;

    /**
     * Creates the configuration. Spring instantiates it.
     */
    public SpringSecurityConfiguration() {
        // Default constructor
    }

    /**
     * Makes the default request cache available for security configuration.
     *
     * @return the default request cache
     */
    @Bean
    public VaadinDefaultRequestCache vaadinDefaultRequestCache() {
        return new VaadinDefaultRequestCache();
    }

    /**
     * Makes Vaadin use the Content Security Policy nonce of Spring Security, in
     * every Content Security Policy mode of Vaadin, so that the policy
     * configured in Spring Security is sent with Vaadin pages. Vaadin finds it
     * through {@link com.vaadin.flow.di.Lookup}.
     *
     * @return the provider of the nonce of Spring Security
     * @since 25.4
     */
    @Bean
    public SpringSecurityContentSecurityPolicyNonceProvider springSecurityContentSecurityPolicyNonceProvider() {
        return new SpringSecurityContentSecurityPolicyNonceProvider();
    }

    /**
     * Makes the default navigation access control initializer available for
     * security configuration.
     *
     * @param accessControl
     *            the navigation access control
     * @return the default navigation access control initializer
     * @since 24.3
     */
    @Bean
    public NavigationAccessControlInitializer navigationAccessControlInitializer(
            NavigationAccessControl accessControl) {
        return new NavigationAccessControlInitializer(accessControl);
    }

    /**
     * Makes the default navigation access control available for security
     * configuration.
     *
     * @param accessCheckerList
     *            the list of navigation access checkers
     * @param configurer
     *            the navigation access control configurer
     * @return the default navigation access control.
     * @since 24.3
     */
    @Bean
    public NavigationAccessControl navigationAccessControl(
            List<NavigationAccessChecker> accessCheckerList,
            NavigationAccessControlConfigurer configurer) {
        return configurer.build(SpringNavigationAccessControl::new,
                accessCheckerList);
    }

    /**
     * Makes the default configurer for navigation access control available.
     * <p>
     * The default configurer only enables annotated view access checker. It is
     * disabled by default for backward compatibility, and it will be enabled by
     * {@link com.vaadin.flow.spring.security.VaadinSecurityConfigurer}.
     * <p>
     * A custom bean can be provided to override default configuration or to
     * configure navigation access control instance when used without
     * {@link com.vaadin.flow.spring.security.VaadinSecurityConfigurer},
     *
     * @return the default configurer for navigation access control.
     */
    @Bean
    @Fallback
    NavigationAccessControlConfigurer navigationAccessControlConfigurerCustomizer() {
        return new NavigationAccessControlConfigurer()
                .withAnnotatedViewAccessChecker().disabled();
    }

    /**
     * Makes the default annotation based view access checker available for
     * security configuration.
     *
     * @param accessAnnotationChecker
     *            the {@link AccessAnnotationChecker} bean to use
     * @return the default view access checker
     * @since 24.3
     */
    @Bean
    public AnnotatedViewAccessChecker annotatedViewAccessChecker(
            AccessAnnotationChecker accessAnnotationChecker) {
        return new AnnotatedViewAccessChecker(accessAnnotationChecker);
    }

    /**
     * Makes the default route path access checker available for security
     * configuration.
     *
     * @param accessPathChecker
     *            the {@link AccessPathChecker} bean to use
     * @return the default route path access checker
     * @since 24.3
     */
    @Bean
    public RoutePathAccessChecker routePathAccessChecker(
            AccessPathChecker accessPathChecker) {
        return new RoutePathAccessChecker(accessPathChecker);
    }

    /**
     * Makes the default route path access checker available for security
     * configuration.
     *
     * @param requestUtil
     *            the request util, for the URL mapping of the Vaadin servlet
     * @param evaluator
     *            URI privileges evaluator
     * @return the default route path access checker
     */
    @Bean
    @Fallback
    public AccessPathChecker accessPathChecker(RequestUtil requestUtil,
            @Lazy WebInvocationPrivilegeEvaluator evaluator) {
        return createAccessPathChecker(requestUtil.getUrlMapping(), evaluator);
    }

    AccessPathChecker createAccessPathChecker(String urlMapping,
            WebInvocationPrivilegeEvaluator evaluator) {
        return new SpringAccessPathChecker(evaluator, urlMapping,
                securityContextHolderStrategy.getObject(),
                this::getFilterChainProxy, privilegeEvaluatorRequestTransformer
                        .getIfUnique(PathPatternRequestTransformer::new));
    }

    /**
     * Gets the filter chain proxy behind the {@code springSecurityFilterChain}
     * bean. The bean is declared as a plain {@link Filter}: it is the proxy
     * itself, or a {@link DebugFilter} around it when security debugging is on.
     * It is looked up on first use, like the privilege evaluator, because the
     * filter chains depend on the navigation access control this configuration
     * creates.
     *
     * @return the filter chain proxy, or {@literal null} if the bean is of an
     *         unknown type
     */
    private @Nullable FilterChainProxy getFilterChainProxy() {
        Filter filter = beanFactory.getBean(
                AbstractSecurityWebApplicationInitializer.DEFAULT_FILTER_NAME,
                Filter.class);
        if (filter instanceof DebugFilter debugFilter) {
            return debugFilter.getFilterChainProxy();
        }
        return filter instanceof FilterChainProxy proxy ? proxy : null;
    }

    /**
     * Makes the default access annotation checker available for security
     * configuration.
     * <p>
     * Hilla makes this bean available by default but if Hilla is excluded from
     * the project, we make it available here
     *
     * @return the default access annotation checker
     * @since 18.0
     */
    @Bean
    @Fallback
    public AccessAnnotationChecker accessAnnotationChecker() {
        return new AccessAnnotationChecker();
    }

    /**
     * Makes the request util available.
     *
     * @return the request util
     * @since 18.0
     */
    @Bean
    public RequestUtil requestUtil() {
        return new RequestUtil();
    }

    /**
     * Makes role prefix holder available for security configuration.
     *
     * @param grantedAuthorityDefaults
     *            Optional granted authority defaults bean for the default role
     *            prefix
     * @return the role prefix holder
     * @since 24.3
     */
    // The Optional parameter is the existing signature of this method in
    // SpringSecurityAutoConfiguration, which overrides it
    @SuppressWarnings("java:S3553")
    @Bean
    @Fallback
    public VaadinRolePrefixHolder vaadinRolePrefixHolder(
            Optional<GrantedAuthorityDefaults> grantedAuthorityDefaults) {
        return new VaadinRolePrefixHolder(grantedAuthorityDefaults
                .map(GrantedAuthorityDefaults::getRolePrefix).orElse(null));
    }

    @Bean
    @Fallback
    AuthenticationContext authenticationContext() {
        return new AuthenticationContext(
                securityContextHolderStrategy.getObject());
    }

    @Bean
    @Fallback
    SecurityContextHolderStrategy vaadinAwareSecurityContextHolderStrategy() {
        return new VaadinAwareSecurityContextHolderStrategy();
    }

    @Bean
    SmartInitializingSingleton securityContextHolderStrategyInitializer(
            SecurityContextHolderStrategy strategy) {
        return () -> SecurityContextHolder.setContextHolderStrategy(strategy);
    }
}
