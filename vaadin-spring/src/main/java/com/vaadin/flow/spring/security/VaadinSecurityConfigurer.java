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
package com.vaadin.flow.spring.security;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletRegistration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.SecurityConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer.AuthorizedUrl;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.config.annotation.web.configurers.FormLoginConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.annotation.web.configurers.LogoutConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.annotation.web.configurers.SessionManagementConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.client.OAuth2LoginConfigurer;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.access.DelegatingAccessDeniedHandler;
import org.springframework.security.web.access.RequestMatcherDelegatingAccessDeniedHandler;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.servletapi.SecurityContextHolderAwareRequestFilter;
import org.springframework.security.web.session.SessionInformationExpiredStrategy;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatchers;
import org.springframework.web.context.WebApplicationContext;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.internal.AnnotationReader;
import com.vaadin.flow.internal.StrictContentSecurityPolicy;
import com.vaadin.flow.internal.hilla.EndpointRequestUtil;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.internal.RouteUtil;
import com.vaadin.flow.server.ContentSecurityPolicy;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.HandlerHelper;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletContext;
import com.vaadin.flow.server.auth.NavigationAccessControl;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.shared.util.SharedUtil;

/**
 * A {@link SecurityConfigurer} specifically designed for Vaadin applications.
 * <p>
 * Provides built-in customizers to configure the security settings for Flow and
 * Hilla by integrating with Spring Security and specialized methods to handle
 * view access control and default security workflows in Vaadin applications.
 * <p>
 * Usage example:
 *
 * <pre>
 * <code>
 * &#64;Configuration
 * &#64;EnableWebSecurity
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
 *
 * <h2>Configurers</h2>
 * <p>
 * This configurer applies other configurers to set up the security filter chain
 * properly for Vaadin applications. The following configurers may be applied:
 * <ul>
 * <li>{@link FormLoginConfigurer} if a login view is set with
 * {@link #loginView(Class)} (or overloads)</li>
 * <li>{@link OAuth2LoginConfigurer} if a login page for OAuth2 authentication
 * is set with {@link #oauth2LoginPage(String)} (or overloads)</li>
 * <li>{@link CsrfConfigurer} to allow internal framework requests (can be
 * disabled with {@link #enableCsrfConfiguration(boolean)})</li>
 * <li>{@link LogoutConfigurer} to configure logout handlers for Vaadin
 * applications (can be disabled with
 * {@link #enableLogoutConfiguration(boolean)})</li>
 * <li>{@link RequestCacheConfigurer} to set a request cache designed for Vaadin
 * applications (can be disabled with
 * {@link #enableRequestCacheConfiguration(boolean)})</li>
 * <li>{@link ExceptionHandlingConfigurer} to configure proper exception
 * handling for Vaadin applications (can be disabled with
 * {@link #enableExceptionHandlingConfiguration(boolean)})</li>
 * <li>{@link AuthorizeHttpRequestsConfigurer} to permit internal framework
 * requests and other public endpoints (can be disabled with
 * {@link #enableAuthorizedRequestsConfiguration(boolean)})</li>
 * <li>{@link SessionManagementConfigurer} to handle expired sessions in a way
 * the Vaadin client understands (can be disabled with
 * {@link #enableSessionManagementConfiguration(boolean)})</li>
 * </ul>
 *
 * <h2>Shared Objects</h2>
 * <p>
 * The following beans are shared by this configurer (if not already shared):
 * <ul>
 * <li>{@link RequestUtil}</li>
 * <li>{@link AuthenticationContext}</li>
 * <li>{@link NavigationAccessControl}</li>
 * <li>{@link VaadinRolePrefixHolder}</li>
 * <li>{@link VaadinDefaultRequestCache}</li>
 * <li>{@link VaadinSavedRequestAwareAuthenticationSuccessHandler}</li>
 * <li>{@link ClientRegistrationRepository}</li>
 * <li>{@code OidcUserService}, when Keycloak role mapping is enabled with
 * {@link #keycloakRoleMapping()}</li>
 * </ul>
 * 
 * @since 24.8
 */
public final class VaadinSecurityConfigurer
        extends AbstractHttpConfigurer<VaadinSecurityConfigurer, HttpSecurity> {

    private static final Logger LOGGER = LoggerFactory
            .getLogger(VaadinSecurityConfigurer.class);

    private final List<LogoutHandler> logoutHandlers = new ArrayList<>();

    private Class<? extends Component> loginView;

    private String formLoginPage;

    private String oauth2LoginPage;

    private String defaultSuccessUrl;

    private boolean alwaysUseDefaultSuccessUrl;

    private VaadinSavedRequestAwareAuthenticationSuccessHandler.SuccessUrlResolver successUrlResolver;

    private AuthenticationFailureHandler failureHandler;

    private String logoutSuccessUrl;

    private String postLogoutRedirectUri;

    private boolean keycloakRoleMapping = false;

    private boolean enableCsrfConfiguration = true;

    private boolean enableLogoutConfiguration = true;

    private boolean enableRequestCacheConfiguration = true;

    private boolean enableExceptionHandlingConfiguration = true;

    private boolean enableAuthorizedRequestsConfiguration = true;

    private boolean enableSessionManagementConfiguration = true;

    private SessionInformationExpiredStrategy expiredSessionStrategy;

    private Consumer<AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizedUrl> anyRequestAuthorizeRule = AuthorizedUrl::denyAll;

    private boolean enableNavigationAccessControl = true;

    private Consumer<ContentSecurityPolicy> contentSecurityPolicyCustomizer;

    private Customizer<HeadersConfigurer<HttpSecurity>.ContentSecurityPolicyConfig> contentSecurityPolicyConfigCustomizer;

    private boolean alreadyInitializedOnce = false;

    /**
     * Creates a new instance the {@code VaadinSecurityConfigurer} that can be
     * used to configure security settings for Vaadin applications.
     *
     * @return a new instance of {@code VaadinSecurityConfigurer}
     */
    public static VaadinSecurityConfigurer vaadin() {
        return new VaadinSecurityConfigurer();
    }

    private VaadinSecurityConfigurer() {
        // Instance creation is handled by the static factory method.
    }

    /**
     * Configures the login view for use in a Flow application.
     * <p>
     * This method ensures that the provided login view class is annotated with
     * {@code @Route}, retrieves the route path for the login view, and sets up
     * the necessary configurations for login and logout paths.
     *
     * @param loginView
     *            the component class to be used as the login view
     * @return the current configurer instance for method chaining
     * @throws IllegalArgumentException
     *             if the provided class is not annotated with {@code @Route}
     */
    public VaadinSecurityConfigurer loginView(
            Class<? extends Component> loginView) {
        return loginView(loginView, getDefaultLogoutSuccessUrl());
    }

    /**
     * Configures the login view for use in a Flow application and the logout
     * success URL.
     * <p>
     * This method ensures that the provided login view class is annotated with
     * {@code @Route}, retrieves the route path for the login view, and sets up
     * the necessary configurations for login and logout paths.
     *
     * @param loginView
     *            the component class to be used as the login view
     * @param logoutSuccessUrl
     *            the URL to redirect to upon a successful logout
     * @return the current configurer instance for method chaining
     * @throws IllegalArgumentException
     *             if the provided class is not annotated with {@code @Route}
     */
    public VaadinSecurityConfigurer loginView(
            Class<? extends Component> loginView, String logoutSuccessUrl) {
        this.loginView = loginView;
        var loginViewPath = getLoginViewPath(loginView);
        this.formLoginPage = getRequestUtil().applyUrlMapping(loginViewPath);
        this.logoutSuccessUrl = logoutSuccessUrl;
        return this;
    }

    /**
     * Configures the login view for use in a Hilla application.
     * <p>
     * This is used when your application uses a Hilla-based login view that is
     * available at the given path.
     * <p>
     * If the path points to a Flow view, the corresponding Java class must be
     * annotated with {@link com.vaadin.flow.server.auth.AnonymousAllowed} to
     * ensure that the view is always accessible.
     *
     * @param loginView
     *            the path to the login view
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer loginView(String loginView) {
        return loginView(loginView, getDefaultLogoutSuccessUrl());
    }

    /**
     * Configures the login view for use in a Hilla application and the logout
     * success URL.
     * <p>
     * This is used when your application uses a Hilla-based login view that is
     * available at the given path.
     * <p>
     * If the path points to a Flow view, the corresponding Java class must be
     * annotated with {@link com.vaadin.flow.server.auth.AnonymousAllowed} to
     * ensure that the view is always accessible.
     *
     * @param loginView
     *            the path to the login view
     * @param logoutSuccessUrl
     *            the URL to redirect to upon a successful logout
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer loginView(String loginView,
            String logoutSuccessUrl) {
        this.formLoginPage = getRequestUtil().applyUrlMapping(loginView);
        this.logoutSuccessUrl = logoutSuccessUrl;
        return this;
    }

    /**
     * Configures the login page for OAuth2 authentication.
     * <p>
     * If using Spring's OAuth2 client, this should be set to Spring's internal
     * redirect endpoint {@code /oauth2/authorization/{registrationId}} where
     * {@code registrationId} is the ID of the OAuth2 client registration.
     * <p>
     * This method also configures a logout success handler that redirects to
     * the application base URL after logout.
     *
     * @param oauth2LoginPage
     *            the login page for OAuth2 authentication
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer oauth2LoginPage(String oauth2LoginPage) {
        return oauth2LoginPage(oauth2LoginPage, "{baseUrl}");
    }

    /**
     * Configures the login page for OAuth2 authentication and the post-logout
     * redirect URI.
     * <p>
     * If using Spring's OAuth2 client, this should be set to Spring's internal
     * redirect endpoint {@code /oauth2/authorization/{registrationId}} where
     * {@code registrationId} is the ID of the OAuth2 client registration.
     * <p>
     * The {@code {baseUrl}} placeholder is also supported, which is the same as
     * {@code {baseScheme}://{baseHost}{basePort}{basePath}}.
     *
     * @param oauth2LoginPage
     *            the login page for OAuth2 authentication
     * @param postLogoutRedirectUri
     *            the URI to redirect to after the user logs out
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer oauth2LoginPage(String oauth2LoginPage,
            String postLogoutRedirectUri) {
        this.oauth2LoginPage = oauth2LoginPage;
        this.postLogoutRedirectUri = postLogoutRedirectUri;
        return this;
    }

    /**
     * Enables mapping of Keycloak realm and client roles to Spring Security
     * granted authorities (disabled by default).
     * <p>
     * Keycloak puts the roles of a user into the access token, so they are not
     * part of the authenticated user by default. This opts in to decoding the
     * access token and mapping its roles, which makes
     * {@code @RolesAllowed("admin")} and {@code hasRole("admin")} match a
     * Keycloak role named {@code admin}. See {@link KeycloakOidcUserMapper} for
     * what exactly is mapped.
     * <p>
     * Works only together with {@link #oauth2LoginPage(String)} and its
     * overloads, and sets the {@code OidcUserService} that this security filter
     * chain uses to load the authenticated user. An application that has its
     * own {@code OidcUserService} should leave this off and install the mapper
     * on that service instead, as {@link KeycloakOidcUserMapper} shows.
     *
     * @return the current configurer instance for method chaining
     * @see KeycloakOidcUserMapper
     * @since 25.4
     */
    public VaadinSecurityConfigurer keycloakRoleMapping() {
        this.keycloakRoleMapping = true;
        return this;
    }

    /**
     * Sets the default success URL after authentication. Redirected only when
     * no protected page was previously accessed. Works only together with
     * {@link #loginView(String)} or {@link #oauth2LoginPage(String)} and their
     * variants.
     * 
     * @param defaultSuccessUrl
     *            the default success url
     * @return the current configurer instance for method chaining
     * @see #defaultSuccessUrl(String, boolean)
     * @since 24.9.8
     */
    public VaadinSecurityConfigurer defaultSuccessUrl(
            String defaultSuccessUrl) {
        return defaultSuccessUrl(defaultSuccessUrl, false);
    }

    /**
     * Sets the default success URL after authentication. If alwaysUse is true,
     * always redirects to this URL; otherwise, only when no protected page was
     * previously accessed. Works only together with {@link #loginView(String)}
     * or {@link #oauth2LoginPage(String)} and their variants.
     * 
     * @param defaultSuccessUrl
     *            the default success url
     * @param alwaysUse
     *            if true, always redirect to {@code defaultSuccessUrl} after
     *            authentication, even when a protected page was previously
     *            accessed
     * @return the current configurer instance for method chaining
     * @since 24.9.8
     */
    public VaadinSecurityConfigurer defaultSuccessUrl(String defaultSuccessUrl,
            boolean alwaysUse) {
        this.defaultSuccessUrl = defaultSuccessUrl;
        this.alwaysUseDefaultSuccessUrl = alwaysUse;
        return this;
    }

    /**
     * Sets the resolver for the URL to redirect to after authentication, for
     * example to send users to a landing page that depends on their roles. When
     * the resolver returns a URL, it takes precedence over both the previously
     * accessed page and the {@link #defaultSuccessUrl(String) default success
     * URL}. When it returns {@code null}, the user is redirected as if no
     * resolver was set. Works only together with {@link #loginView(String)} or
     * {@link #oauth2LoginPage(String)} and their variants.
     * <p>
     * Usage example:
     *
     * <pre>
     * <code>
     * configurer.loginView(LoginView.class).successUrlResolver(
     *         (request, authentication, savedUrl) -&gt; authentication
     *                 .getAuthorities().stream()
     *                 .anyMatch(a -&gt; "ROLE_ADMIN".equals(a.getAuthority()))
     *                         ? "/admin"
     *                         : null);
     * </code>
     * </pre>
     *
     * @param successUrlResolver
     *            the resolver for the URL to redirect to after authentication
     * @return the current configurer instance for method chaining
     * @see VaadinSavedRequestAwareAuthenticationSuccessHandler#setSuccessUrlResolver(VaadinSavedRequestAwareAuthenticationSuccessHandler.SuccessUrlResolver)
     * @since 25.4
     */
    public VaadinSecurityConfigurer successUrlResolver(
            VaadinSavedRequestAwareAuthenticationSuccessHandler.SuccessUrlResolver successUrlResolver) {
        this.successUrlResolver = successUrlResolver;
        return this;
    }

    /**
     * Configures the handler for a failed authentication, for example to audit
     * failed login attempts or to redirect to a custom error page.
     * <p>
     * This overrides the default behavior of redirecting back to the login view
     * with an {@code error} parameter. Works only together with
     * {@link #loginView(String)} or {@link #oauth2LoginPage(String)} and their
     * variants.
     * <p>
     * If the handler redirects to a URL other than the login view, access to
     * that URL must be permitted explicitly, as it is otherwise denied by the
     * default authorization rules and the user ends up back on the login view
     * without seeing the error.
     * <p>
     * For auditing only, listening to Spring Security's
     * {@code AbstractAuthenticationFailureEvent} is an alternative that keeps
     * the default behavior.
     *
     * @param failureHandler
     *            the authentication failure handler
     * @return the current configurer instance for method chaining
     * @since 25.4
     */
    public VaadinSecurityConfigurer failureHandler(
            AuthenticationFailureHandler failureHandler) {
        this.failureHandler = failureHandler;
        return this;
    }

    /**
     * Configures the handler for a successful logout.
     * <p>
     * This overrides the default handler configured automatically with either
     * {@link #loginView(Class)} or {@link #oauth2LoginPage(String)} (and their
     * overloads).
     *
     * @param logoutSuccessHandler
     *            the logout success handler
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer logoutSuccessHandler(
            LogoutSuccessHandler logoutSuccessHandler) {
        setSharedObject(LogoutSuccessHandler.class, logoutSuccessHandler);
        return this;
    }

    /**
     * Adds a {@link LogoutHandler} to the list of logout handlers.
     *
     * @param logoutHandler
     *            the logout handler to be added
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer addLogoutHandler(
            LogoutHandler logoutHandler) {
        logoutHandlers.add(logoutHandler);
        return this;
    }

    /**
     * Enables or disables automatic CSRF configuration (enabled by default).
     * <p>
     * This configurer will automatically configure Spring's CSRF filter to
     * allow Vaadin internal framework requests to be properly processed.
     *
     * @param enableCsrfConfiguration
     *            whether CSRF configuration should be enabled
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer enableCsrfConfiguration(
            boolean enableCsrfConfiguration) {
        this.enableCsrfConfiguration = enableCsrfConfiguration;
        return this;
    }

    /**
     * Enables or disables automatic logout configuration (enabled by default).
     * <p>
     * This configurer will automatically configure logout behavior to work
     * properly with Flow and Hilla.
     *
     * @param enableLogoutConfiguration
     *            whether logout configuration should be enabled
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer enableLogoutConfiguration(
            boolean enableLogoutConfiguration) {
        this.enableLogoutConfiguration = enableLogoutConfiguration;
        return this;
    }

    /**
     * Enables or disables automatic configuration of the request cache (enabled
     * by default).
     * <p>
     * This configurer will automatically configure the request cache to work
     * properly with Vaadin's internal framework requests.
     *
     * @param enableRequestCacheConfiguration
     *            whether configuration of the request cache should be enabled
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer enableRequestCacheConfiguration(
            boolean enableRequestCacheConfiguration) {
        this.enableRequestCacheConfiguration = enableRequestCacheConfiguration;
        return this;
    }

    /**
     * Enables or disables automatic configuration of exception handling
     * (enabled by default).
     * <p>
     * This configurer will automatically configure exception handling to work
     * properly with Flow and Hilla.
     *
     * @param enableExceptionHandlingConfiguration
     *            whether configuration of exception handling should be enabled
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer enableExceptionHandlingConfiguration(
            boolean enableExceptionHandlingConfiguration) {
        this.enableExceptionHandlingConfiguration = enableExceptionHandlingConfiguration;
        return this;
    }

    /**
     * Enables or disables automatic configuration of authorized requests
     * (enabled by default).
     * <p>
     * This configurer will automatically configure authorized requests to
     * permit requests to anonymous Flow and Hilla views, and static assets.
     *
     * @param enableAuthorizedRequestsConfiguration
     *            whether configuration of authorized requests should be enabled
     * @return the current configurer instance for method chaining
     * @see #defaultPermitMatcher()
     */
    public VaadinSecurityConfigurer enableAuthorizedRequestsConfiguration(
            boolean enableAuthorizedRequestsConfiguration) {
        this.enableAuthorizedRequestsConfiguration = enableAuthorizedRequestsConfiguration;
        return this;
    }

    /**
     * Enables or disables automatic configuration of session management
     * (enabled by default).
     * <p>
     * This configurer will automatically configure a
     * {@link VaadinExpiredSessionStrategy}, so that a session expired by Spring
     * Security concurrency control is handled in a way the Vaadin client
     * understands. The strategy is only used by Spring Security when
     * concurrency control is active, i.e. when the application sets a maximum
     * number of sessions.
     * <p>
     * The strategy is only configured if the application has session management
     * configured, which {@code @EnableWebSecurity} does by default through
     * Spring Security's {@code HttpSecurityConfiguration}.
     * <p>
     * Note that the configured strategy replaces both a strategy and an expired
     * URL set directly on {@link HttpSecurity}, since Spring Security uses the
     * expired URL only when no strategy is set. Use
     * {@link #expiredSessionStrategy(SessionInformationExpiredStrategy)} to
     * configure a custom strategy, or disable this configuration.
     *
     * @param enableSessionManagementConfiguration
     *            whether configuration of session management should be enabled
     * @return the current configurer instance for method chaining
     * @since 25.4
     */
    public VaadinSecurityConfigurer enableSessionManagementConfiguration(
            boolean enableSessionManagementConfiguration) {
        this.enableSessionManagementConfiguration = enableSessionManagementConfiguration;
        return this;
    }

    /**
     * Sets the strategy used when Spring Security concurrency control detects
     * an expired session.
     * <p>
     * Defaults to {@link VaadinExpiredSessionStrategy}.
     *
     * @param expiredSessionStrategy
     *            the strategy to use, or {@code null} to use the default one
     * @return the current configurer instance for method chaining
     * @see #enableSessionManagementConfiguration(boolean)
     * @since 25.4
     */
    public VaadinSecurityConfigurer expiredSessionStrategy(
            SessionInformationExpiredStrategy expiredSessionStrategy) {
        this.expiredSessionStrategy = expiredSessionStrategy;
        return this;
    }

    /**
     * Configures the access rule for any request not matching other configured
     * rules.
     * <p>
     * The default rule is to restrict access, which is the equivalent of
     * passing {@link AuthorizedUrl#denyAll()} to this method.
     *
     * @param anyRequestAuthorizeRule
     *            the access rule for any request not matching other rules, or
     *            {@code null} to disable automatic configuration
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer anyRequest(
            Consumer<AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizedUrl> anyRequestAuthorizeRule) {
        this.anyRequestAuthorizeRule = anyRequestAuthorizeRule;
        return this;
    }

    /**
     * Enables or disables configuration of {@link NavigationAccessControl}.
     * <p>
     * {@link NavigationAccessControl} is enabled by default.
     *
     * @param enableNavigationAccessControl
     *            a boolean flag indicating whether
     *            {@link NavigationAccessControl} should be enabled or disabled
     * @return the current configurer instance for method chaining
     */
    public VaadinSecurityConfigurer enableNavigationAccessControl(
            boolean enableNavigationAccessControl) {
        this.enableNavigationAccessControl = enableNavigationAccessControl;
        return this;
    }

    /**
     * Configures Spring Security to send the Content Security Policy that a
     * Vaadin page needs when the application runs with
     * {@code vaadin.contentSecurityPolicy=strict}.
     * <p>
     * The policy is the one Vaadin sends in the strict mode when Spring
     * Security has none. Its {@code script-src} directive allows scripts by the
     * nonce that Spring Security creates for each request, which Vaadin puts on
     * the scripts of its pages. Spring Security sends the policy with every
     * response of the filter chain, also in development mode.
     * <p>
     * This replaces a Content Security Policy configured with
     * {@code HttpSecurity.headers()} for the same filter chain. When the
     * headers of Spring Security are disabled for the filter chain, only the
     * policy is added and the default headers stay off.
     * <p>
     * Spring Security only enforces the policy, with a
     * {@code Content-Security-Policy} header, in production mode with
     * {@code vaadin.contentSecurityPolicy=strict}. In development mode and with
     * {@code vaadin.contentSecurityPolicy=warn}, it is sent as a
     * {@code Content-Security-Policy-Report-Only} header. Vaadin then runs
     * JavaScript in ways the policy blocks, so the browser only reports them.
     * With {@code vaadin.contentSecurityPolicy=off}, which is the default, the
     * policy is report-only too, and a warning is logged when the filter chain
     * is built. When the filter chain is built before Vaadin knows whether it
     * runs in production mode, as in a war deployment, the policy of the strict
     * mode is enforced.
     *
     * @return this configurer, for chaining
     * @see #contentSecurityPolicy(Consumer)
     * @see #contentSecurityPolicy(Consumer, Customizer)
     * @since 25.4
     */
    public VaadinSecurityConfigurer contentSecurityPolicy() {
        return contentSecurityPolicy(policy -> {
        });
    }

    /**
     * Configures Spring Security to send the Content Security Policy that a
     * Vaadin page needs when the application runs with
     * {@code vaadin.contentSecurityPolicy=strict}, with the changes of the
     * given customizer.
     * <p>
     * The customizer gets the policy described in
     * {@link #contentSecurityPolicy()} and adds what the application needs:
     *
     * <pre>
     * http.with(vaadin(),
     *         vaadin -&gt; vaadin.contentSecurityPolicy(policy -&gt; policy
     *                 .addSources("img-src", "https://cdn.example.com")
     *                 .setDirective("form-action", "'self'")));
     * </pre>
     *
     * The {@code script-src} directive of the policy has the
     * {@code 'nonce-{nonce}'} source, where Spring Security puts the nonce of
     * the request. No script of a Vaadin page runs without it.
     *
     * @param policyCustomizer
     *            changes the policy before it is given to Spring Security, not
     *            null
     * @return this configurer, for chaining
     * @since 25.4
     */
    public VaadinSecurityConfigurer contentSecurityPolicy(
            Consumer<ContentSecurityPolicy> policyCustomizer) {
        return contentSecurityPolicy(policyCustomizer, config -> {
        });
    }

    /**
     * Configures Spring Security to send the Content Security Policy that a
     * Vaadin page needs when the application runs with
     * {@code vaadin.contentSecurityPolicy=strict}, with the changes of the
     * given customizers. The policy is enforced or report-only as described in
     * {@link #contentSecurityPolicy()}.
     * <p>
     * The second customizer sets the other options of the Content Security
     * Policy of Spring Security, such as the requests the policy is sent for:
     *
     * <pre>
     * http.with(vaadin(), vaadin -&gt; vaadin.contentSecurityPolicy(policy -&gt; {
     * }, config -&gt; config.requestMatchers("/app/**")));
     * </pre>
     *
     * It runs after the policy directives are set, so directives it sets
     * replace the policy. It can make an enforced policy report-only with
     * {@code config.reportOnly()}, but it cannot enforce a policy that is sent
     * as report-only.
     * <p>
     * These options can leave Vaadin pages without the protection of the strict
     * mode, and nothing reports it: a Vaadin page of a request that the request
     * matcher does not match is sent without any policy, and a report-only
     * policy is not enforced.
     *
     * @param policyCustomizer
     *            changes the policy described in
     *            {@link #contentSecurityPolicy()} before it is given to Spring
     *            Security, not null
     * @param configCustomizer
     *            sets other options of the Content Security Policy
     *            configuration of Spring Security, not null
     * @return this configurer, for chaining
     * @since 25.4
     */
    public VaadinSecurityConfigurer contentSecurityPolicy(
            Consumer<ContentSecurityPolicy> policyCustomizer,
            Customizer<HeadersConfigurer<HttpSecurity>.ContentSecurityPolicyConfig> configCustomizer) {
        this.contentSecurityPolicyCustomizer = Objects.requireNonNull(
                policyCustomizer, "policyCustomizer must not be null");
        this.contentSecurityPolicyConfigCustomizer = Objects.requireNonNull(
                configCustomizer, "configCustomizer must not be null");
        return this;
    }

    /**
     * Creates and returns a composite {@link RequestMatcher} for identifying
     * requests that should be permitted without authentication within a Vaadin
     * application.
     * <p>
     * This matcher combines multiple specific matchers, including those for
     * framework internal requests, anonymous endpoints, allowed Hilla views,
     * anonymous routes, custom web icons, PWA resources, and default security
     * configurations.
     *
     * @return a {@link RequestMatcher} that matches requests to be allowed
     *         without authentication
     */
    public RequestMatcher defaultPermitMatcher() {
        var urlMapping = getRequestUtil().getUrlMapping();
        var baseMatcher = RequestMatchers.anyOf(
                // Vaadin internal requests must always be permitted to allow
                // public Flow assets and/or the Flow login view
                getRequestUtil()::isFrameworkInternalRequest,
                // Public routes are permitted
                getRequestUtil()::isAnonymousRoute,
                // Custom web icons (and favicons) are permitted
                getRequestUtil()::isCustomWebIcon,
                // Configured PWA resources are permitted, so that the
                // service worker can install and precache them
                getRequestUtil()::isPwaResource,
                // Matchers for Vaadin static resources
                getDefaultHttpSecurityPermitMatcher(urlMapping),
                getDefaultWebSecurityIgnoreMatcher(urlMapping));
        if (EndpointRequestUtil.isHillaAvailable()) {
            return RequestMatchers.anyOf(baseMatcher,
                    // Matchers for anonymous Hilla views
                    getRequestUtil()::isAnonymousHillaRoute,
                    // Matcher for public Hilla endpoints
                    getRequestUtil()::isAnonymousEndpoint);
        }
        return baseMatcher;
    }

    @Override
    public void init(HttpSecurity http) {
        if (formLoginPage != null) {
            http.formLogin(configurer -> {
                configurer.loginPage(formLoginPage).permitAll();
                configurer.successHandler(getAuthenticationSuccessHandler());
                if (failureHandler != null) {
                    configurer.failureHandler(failureHandler);
                }
            });
        } else if (oauth2LoginPage != null) {
            http.oauth2Login(configurer -> {
                configurer.loginPage(oauth2LoginPage).permitAll();
                configurer.successHandler(getAuthenticationSuccessHandler());
                if (failureHandler != null) {
                    configurer.failureHandler(failureHandler);
                }
                if (keycloakRoleMapping) {
                    // The role prefix holder is only populated with the prefix
                    // of the filter chain in configure(), which runs after
                    // this, so the prefix is resolved when a user is mapped
                    var rolePrefixHolder = getVaadinRolePrefixHolder();
                    KeycloakRoleMapping.apply(configurer, getBuilder(),
                            rolePrefixHolder != null
                                    ? rolePrefixHolder::getRolePrefix
                                    : () -> null);
                }
            });
        } else if (keycloakRoleMapping) {
            LOGGER.warn(
                    "Keycloak role mapping is enabled but no OAuth2 login page "
                            + "is configured, so it has no effect. Configure "
                            + "one with VaadinSecurityConfigurer.oauth2LoginPage().");
        }
        if (contentSecurityPolicyCustomizer != null
                && !alreadyInitializedOnce) {
            ContentSecurityPolicy policy = StrictContentSecurityPolicy
                    .create("{nonce}");
            contentSecurityPolicyCustomizer.accept(policy);
            boolean reportOnly = isContentSecurityPolicyReportOnly();
            // HttpSecurity.headers() adds the configurer again when the
            // application has disabled it, which would bring back the default
            // headers: only the policy is asked for here
            boolean headersDisabled = http
                    .getConfigurer(HeadersConfigurer.class) == null;
            http.headers(headers -> {
                if (headersDisabled) {
                    headers.defaultsDisabled();
                }
                headers.contentSecurityPolicy(config -> {
                    config.policyDirectives(policy.toHeaderValue());
                    if (reportOnly) {
                        config.reportOnly();
                    }
                    contentSecurityPolicyConfigCustomizer.customize(config);
                });
            });
        }
        if (enableCsrfConfiguration) {
            http.csrf(this::customizeCsrf);
        }
        if (enableLogoutConfiguration) {
            http.logout(this::customizeLogout);
        }
        if (enableRequestCacheConfiguration) {
            http.requestCache(this::customizeRequestCache);
        }
        if (enableExceptionHandlingConfiguration) {
            http.exceptionHandling(this::customizeExceptionHandling);
        }
        if (enableAuthorizedRequestsConfiguration && !alreadyInitializedOnce) {
            http.authorizeHttpRequests(this::customizeAuthorizeHttpRequests);
        }
        if (enableSessionManagementConfiguration && !alreadyInitializedOnce
                && http.getConfigurer(
                        SessionManagementConfigurer.class) != null) {
            // Session management is only customized when the application has
            // it configured, which @EnableWebSecurity does by default through
            // Spring Security's HttpSecurityConfiguration. Otherwise the
            // filter chain has no session management at all, and there is no
            // expired session to handle.
            http.sessionManagement(this::customizeSessionManagement);
        }

        // The init method might be called multiple times if the configurer is
        // added during initialization of another configurer. This flag allows
        // tracking whether initialization has already happened once to avoid
        // redundant configuration (e.g., adding request matchers twice).
        alreadyInitializedOnce = true;

    }

    @Override
    public void configure(HttpSecurity http) {
        var rolePrefixHolder = getVaadinRolePrefixHolder();
        if (rolePrefixHolder != null) {
            getAuthenticationContext().setRolePrefixHolder(rolePrefixHolder);
            getSharedObject(SecurityContextHolderAwareRequestFilter.class)
                    .ifPresent(rolePrefixHolder::resetRolePrefix);
        }
        getNavigationAccessControl().setEnabled(enableNavigationAccessControl);
        if (enableNavigationAccessControl) {
            if (loginView != null) {
                getNavigationAccessControl().setLoginView(loginView);
            } else if (formLoginPage != null) {
                getNavigationAccessControl().setLoginView(formLoginPage);
            } else if (oauth2LoginPage != null) {
                getNavigationAccessControl().setLoginView(oauth2LoginPage);
            }
        }
        // Configuring the authorized requests here allows other configurers to
        // customize the authorized requests during their own initialization.
        // Also, it ensures that the anyRequest authorize-rule is configured as
        // late as possible, since it must be the last authorize-rule to be set.
        if (enableAuthorizedRequestsConfiguration
                && anyRequestAuthorizeRule != null) {
            http.authorizeHttpRequests(registry -> {
                anyRequestAuthorizeRule.accept(registry.anyRequest());
            });
        }
    }

    /**
     * Matcher for framework internal requests.
     *
     * Assumes Vaadin servlet to be mapped on root path ({@literal /*}).
     *
     * @return default {@link HttpSecurity} bypass matcher
     * @since 25.0
     */
    public static RequestMatcher getDefaultHttpSecurityPermitMatcher() {
        return getDefaultHttpSecurityPermitMatcher("/*");
    }

    /**
     * Matcher for framework internal requests, with Vaadin servlet mapped on
     * the given path.
     *
     * @param urlMapping
     *            url mapping for the Vaadin servlet.
     * @return default {@link HttpSecurity} bypass matcher
     * @since 25.0
     */
    public static RequestMatcher getDefaultHttpSecurityPermitMatcher(
            String urlMapping) {
        Objects.requireNonNull(urlMapping,
                "Vaadin servlet url mapping is required");
        PathPatternRequestMatcher.Builder builder = PathPatternRequestMatcher
                .withDefaults();
        String[] paths = HandlerHelper
                .getPublicResourcesRequiringSecurityContext();
        assert paths.length > 0;
        return new OrRequestMatcher(Stream.of(paths)
                .map(path -> RequestUtil.applyUrlMapping(urlMapping, path))
                .map(builder::matcher).toArray(RequestMatcher[]::new));
    }

    /**
     * Matcher for Vaadin static (public) resources.
     *
     * Assumes Vaadin servlet to be mapped on root path ({@literal /*}).
     *
     * @return default matcher for Vaadin static (public) resources.
     * @since 25.0
     */
    public static RequestMatcher getDefaultWebSecurityIgnoreMatcher() {
        return getDefaultWebSecurityIgnoreMatcher("/*");
    }

    /**
     * Matcher for Vaadin static (public) resources, with Vaadin servlet mapped
     * on the given path.
     *
     * Assumes Vaadin servlet to be mapped on root path ({@literal /*}).
     *
     * @param urlMapping
     *            the url mapping for the Vaadin servlet
     * @return default matcher for Vaadin static (public) resources.
     * @since 25.0
     */
    public static RequestMatcher getDefaultWebSecurityIgnoreMatcher(
            String urlMapping) {
        Objects.requireNonNull(urlMapping,
                "Vaadin servlet url mapping is required");

        List<RequestMatcher> matchers = new ArrayList<>();
        PathPatternRequestMatcher.Builder builder = PathPatternRequestMatcher
                .withDefaults();

        String[] publicResources = HandlerHelper.getPublicResources();
        assert publicResources.length > 0;

        Stream.of(publicResources)
                .map(path -> RequestUtil.applyUrlMapping(urlMapping, path))
                .map(builder::matcher).forEach(matchers::add);

        String[] publicResourcesRoot = HandlerHelper.getPublicResourcesRoot();
        assert publicResourcesRoot.length > 0;

        Stream.of(publicResourcesRoot).map(builder::matcher)
                .forEach(matchers::add);

        return new OrRequestMatcher(matchers);
    }

    private String getLoginViewPath(Class<? extends Component> loginView) {
        var route = AnnotationReader.getAnnotationFor(loginView, Route.class);
        if (route.isEmpty()) {
            throw new IllegalArgumentException("Unable find a @Route annotation"
                    + " on the login view " + loginView.getName());
        }
        if (getApplicationContext() instanceof WebApplicationContext wac) {
            var vaadinCtx = new VaadinServletContext(wac.getServletContext());
            var loginPath = RouteUtil.getRoutePath(vaadinCtx, loginView);
            if (!loginPath.startsWith("/")) {
                loginPath = "/" + loginPath;
            }
            return loginPath;
        }
        throw new IllegalStateException("VaadinSecurityConfigurer cannot be "
                + "used without WebApplicationContext.");
    }

    /**
     * Tells whether the Content Security Policy is sent as report-only, as
     * Vaadin sends its own policy: it is only enforced in production mode with
     * {@code vaadin.contentSecurityPolicy=strict}.
     */
    private boolean isContentSecurityPolicyReportOnly() {
        ApplicationConfiguration config = getApplicationConfiguration();
        String value = getContentSecurityPolicyModeValue(config);
        ContentSecurityPolicyMode mode = value == null
                ? ContentSecurityPolicyMode.OFF
                : Stream.of(ContentSecurityPolicyMode.values()).filter(
                        constant -> constant.name().equalsIgnoreCase(value))
                        .findFirst().orElse(null);
        if (mode == null) {
            // Vaadin refuses to start with an unknown mode, and says why
            return false;
        }
        if (mode == ContentSecurityPolicyMode.OFF) {
            LOGGER.warn("VaadinSecurityConfigurer.contentSecurityPolicy() is "
                    + "used while vaadin.contentSecurityPolicy is 'off', so "
                    + "the policy is sent as report-only. Set "
                    + "vaadin.contentSecurityPolicy to 'warn' to find what "
                    + "the policy would block, and to 'strict' to enforce "
                    + "it in production mode.");
            return true;
        }
        if (mode == ContentSecurityPolicyMode.WARN) {
            return true;
        }
        String name = InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE;
        String productionMode = getServletSetting(name);
        if (productionMode == null && config != null) {
            return !config.isProductionMode();
        }
        if (productionMode == null) {
            // A context parameter of the servlet context has no prefix
            productionMode = getApplicationContext().getEnvironment()
                    .getProperty(name);
        }
        if (productionMode == null) {
            // Without the Vaadin configuration, production mode is not
            // known, since a production build sets it in a file that is read
            // with the configuration. That happens in a war deployment, which
            // is meant for production, where the strict mode is enforced.
            return false;
        }
        // An empty value enables the parameter, as in Vaadin
        return !productionMode.isEmpty()
                && !Boolean.parseBoolean(productionMode);
    }

    private String getContentSecurityPolicyModeValue(
            ApplicationConfiguration config) {
        return getVaadinSetting(InitParameters.CONTENT_SECURITY_POLICY, config);
    }

    /**
     * Gets a Vaadin parameter in the order the deployment configuration of the
     * Vaadin servlet reads it: Spring or system property, servlet init
     * parameter, then the application configuration, or the servlet context
     * parameter when that configuration is not created yet.
     */
    private String getVaadinSetting(String name,
            ApplicationConfiguration config) {
        String value = getServletSetting(name);
        if (value != null) {
            return value;
        }
        if (config != null) {
            return config.getStringProperty(name, null);
        }
        // A context parameter of the servlet context has no prefix
        return getApplicationContext().getEnvironment().getProperty(name);
    }

    /**
     * Gets a Vaadin parameter that the deployment configuration of the Vaadin
     * servlet reads before the application configuration: a {@code vaadin.}
     * Spring property or system property, then a servlet init parameter.
     */
    private String getServletSetting(String name) {
        Environment env = getApplicationContext().getEnvironment();
        // Both spellings of the Spring property, as SpringUtil reads them
        String value = env.getProperty(
                "vaadin." + SharedUtil.camelCaseToDashSeparated(name));
        if (value == null) {
            value = env.getProperty("vaadin." + name);
        }
        return value != null ? value : getVaadinServletInitParameter(name);
    }

    /**
     * Gets an init parameter of a registered Vaadin servlet. Such a parameter
     * only reaches the deployment configuration of the servlet, which is
     * created after the filter chain is built.
     */
    private String getVaadinServletInitParameter(String name) {
        ServletContext servletContext = getSharedObjectOrBean(
                ServletContext.class);
        Map<String, ? extends ServletRegistration> registrations;
        try {
            registrations = servletContext.getServletRegistrations();
        } catch (UnsupportedOperationException e) {
            // A servlet context given to a listener that is added
            // programmatically, such as the ContextLoaderListener of Spring,
            // does not list the servlets
            return null;
        }
        for (ServletRegistration registration : registrations.values()) {
            String value = registration.getInitParameter(name);
            if (value != null && isVaadinServlet(servletContext,
                    registration.getClassName())) {
                return value;
            }
        }
        return null;
    }

    private static boolean isVaadinServlet(ServletContext servletContext,
            String className) {
        if (className == null) {
            return false;
        }
        try {
            return VaadinServlet.class.isAssignableFrom(
                    servletContext.getClassLoader().loadClass(className));
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /**
     * Gets the Vaadin configuration, which is created when the servlet context
     * starts. In a war deployment, that happens after the filter chain is
     * built.
     */
    private ApplicationConfiguration getApplicationConfiguration() {
        try {
            return ApplicationConfiguration.get(new VaadinServletContext(
                    getSharedObjectOrBean(ServletContext.class)));
        } catch (IllegalStateException e) {
            LOGGER.debug("The Vaadin configuration is not created yet", e);
            return null;
        }
    }

    private String getServletContextPath() {
        return getSharedObjectOrBean(ServletContext.class).getContextPath();
    }

    private String getDefaultLogoutSuccessUrl() {
        var servletContextPath = getServletContextPath();
        if (!servletContextPath.startsWith("/")) {
            servletContextPath = "/" + servletContextPath;
        }
        return servletContextPath;
    }

    private RequestUtil getRequestUtil() {
        return getSharedObjectOrBean(RequestUtil.class);
    }

    private AuthenticationContext getAuthenticationContext() {
        return getSharedObjectOrBean(AuthenticationContext.class);
    }

    private NavigationAccessControl getNavigationAccessControl() {
        return getSharedObjectOrBean(NavigationAccessControl.class);
    }

    private VaadinRolePrefixHolder getVaadinRolePrefixHolder() {
        return getSharedObjectOrBean(VaadinRolePrefixHolder.class);
    }

    private VaadinDefaultRequestCache getVaadinDefaultRequestCache() {
        return getSharedObjectOrBean(VaadinDefaultRequestCache.class);
    }

    private VaadinSavedRequestAwareAuthenticationSuccessHandler getAuthenticationSuccessHandler() {
        return getSharedObject(
                VaadinSavedRequestAwareAuthenticationSuccessHandler.class)
                .orElseGet(this::createAuthenticationSuccessHandler);
    }

    private VaadinSavedRequestAwareAuthenticationSuccessHandler createAuthenticationSuccessHandler() {
        var handler = new VaadinSavedRequestAwareAuthenticationSuccessHandler();
        if (defaultSuccessUrl != null) {
            handler.setDefaultTargetUrl(defaultSuccessUrl);
            handler.setAlwaysUseDefaultTargetUrl(alwaysUseDefaultSuccessUrl);
        } else {
            handler.setDefaultTargetUrl(getRequestUtil().applyUrlMapping(""));
        }
        handler.setSuccessUrlResolver(successUrlResolver);
        getSharedObject(RequestCache.class).ifPresent(handler::setRequestCache);
        getBuilder().setSharedObject(
                VaadinSavedRequestAwareAuthenticationSuccessHandler.class,
                handler);
        return handler;
    }

    private void customizeCsrf(CsrfConfigurer<HttpSecurity> configurer) {
        if (!alreadyInitializedOnce) {
            configurer.ignoringRequestMatchers(
                    getRequestUtil()::isFrameworkInternalRequest);
        }
        if (formLoginPage != null) {
            configurer.ignoringRequestMatchers(PathPatternRequestMatcher
                    .withDefaults().matcher(formLoginPage));
        }
    }

    private void customizeLogout(LogoutConfigurer<HttpSecurity> configurer) {
        getSharedObject(LogoutSuccessHandler.class).or(() -> {
            if (logoutSuccessUrl != null) {
                return createSimpleUrlLogoutSuccessHandler(logoutSuccessUrl);
            } else if (postLogoutRedirectUri != null) {
                return createOidcLogoutSuccessHandler(postLogoutRedirectUri);
            }
            return Optional.empty();
        }).ifPresent(configurer::logoutSuccessHandler);
        var existingHandlers = configurer.getLogoutHandlers();
        logoutHandlers.stream()
                .filter(handler -> !existingHandlers.contains(handler))
                .forEach(configurer::addLogoutHandler);
        if (!alreadyInitializedOnce) {
            // Allows setting logout handlers on the AuthenticationContext at
            // the right time, i.e., during the logout configuration phase.
            var postProcessor = new ObjectPostProcessor<LogoutFilter>() {
                @Override
                public <O extends LogoutFilter> O postProcess(O filter) {
                    getAuthenticationContext().setLogoutHandlers(
                            configurer.getLogoutSuccessHandler(),
                            configurer.getLogoutHandlers());
                    return filter;
                }
            };
            configurer.withObjectPostProcessor(postProcessor);
        }
    }

    private Optional<LogoutSuccessHandler> createSimpleUrlLogoutSuccessHandler(
            String logoutSuccessUrl) {
        var handler = new VaadinSimpleUrlLogoutSuccessHandler();
        handler.setRedirectStrategy(new UidlRedirectStrategy());
        handler.setDefaultTargetUrl(logoutSuccessUrl);
        return Optional.of(handler);
    }

    private Optional<LogoutSuccessHandler> createOidcLogoutSuccessHandler(
            String postLogoutRedirectUri) {
        var crr = getSharedObjectOrBean(ClientRegistrationRepository.class);
        if (crr != null) {
            var handler = new OidcClientInitiatedLogoutSuccessHandler(crr);
            handler.setRedirectStrategy(new UidlRedirectStrategy());
            handler.setPostLogoutRedirectUri(postLogoutRedirectUri);
            return Optional.of(handler);
        }
        LOGGER.warn("Cannot create OidcClientInitiatedLogoutSuccessHandler "
                + "because ClientRegistrationRepository bean is not available.");
        return Optional.empty();
    }

    private void customizeRequestCache(
            RequestCacheConfigurer<HttpSecurity> configurer) {
        var vaadinDefaultRequestCache = getVaadinDefaultRequestCache();
        if (vaadinDefaultRequestCache == null) {
            throw new IllegalStateException("No VaadinDefaultRequestCache bean "
                    + "or shared object found. Please make sure that either a "
                    + "bean or shared object of type VaadinDefaultRequestCache "
                    + "is available.");
        }
        // If there is an existing RequestCache shared object, use that as the
        // delegate cache for requests not saved by VaadinDefaultRequestCache.
        getSharedObject(RequestCache.class)
                .filter(cache -> !(cache instanceof VaadinDefaultRequestCache))
                .ifPresent(vaadinDefaultRequestCache::setDelegateRequestCache);
        // VaadinSavedRequestAwareAuthenticationSuccessHandler
        // uses RequestCache for client-side redirects after TypeScript login
        getSharedObject(
                VaadinSavedRequestAwareAuthenticationSuccessHandler.class)
                .ifPresent(
                        vaadinSavedRequestAwareAuthenticationSuccessHandler -> {
                            vaadinSavedRequestAwareAuthenticationSuccessHandler
                                    .setRequestCache(vaadinDefaultRequestCache);
                        });
        configurer.requestCache(vaadinDefaultRequestCache);
    }

    private void customizeExceptionHandling(
            ExceptionHandlingConfigurer<HttpSecurity> configurer) {
        if (EndpointRequestUtil.isHillaAvailable()) {
            // Respond with 401 Unauthorized HTTP status code for unauthorized
            // requests for protected Hilla endpoints, so that the response
            // could be handled on the client side using, for example, Hilla's
            // `InvalidSessionMiddleware`.
            configurer.accessDeniedHandler(createAccessDeniedHandler())
                    .defaultAuthenticationEntryPointFor(
                            new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                            getRequestUtil()::isEndpointRequest);
        }
        if (formLoginPage != null) {
            // Requests the browser makes for a sub-resource, e.g. a
            // stylesheet, a script or an image, cannot render a login view, so
            // redirecting them is pointless. Worse, the redirected request is
            // not an HTML request either, so the login view is not served for
            // it and the request is denied and redirected again, ending in a
            // redirect loop that hides the resource that was actually blocked.
            // Respond with 401 Unauthorized instead, so that the browser
            // reports the failing resource.
            //
            // The status is 401 and not 404: this entry point is reached from
            // the authorization decision, before any resource lookup, so a
            // denied path answers the same whether the resource exists or not,
            // and reporting it as missing would name the wrong cause.
            configurer.defaultAuthenticationEntryPointFor(
                    new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                    HandlerHelper::isNonHtmlInitiatedRequest);
            configurer.defaultAuthenticationEntryPointFor(
                    new LoginUrlAuthenticationEntryPoint(formLoginPage),
                    AnyRequestMatcher.INSTANCE);
        }
    }

    private AccessDeniedHandler createAccessDeniedHandler() {
        var exceptionHandlers = new LinkedHashMap<Class<? extends AccessDeniedException>, AccessDeniedHandler>();
        exceptionHandlers.put(CsrfException.class, (req, res, exc) -> res
                .setStatus(HttpStatus.UNAUTHORIZED.value()));
        var requestHandlers = new LinkedHashMap<RequestMatcher, AccessDeniedHandler>();
        requestHandlers.put(getRequestUtil()::isEndpointRequest,
                new DelegatingAccessDeniedHandler(exceptionHandlers,
                        new AccessDeniedHandlerImpl()));
        return new RequestMatcherDelegatingAccessDeniedHandler(requestHandlers,
                new AccessDeniedHandlerImpl());
    }

    private void customizeSessionManagement(
            SessionManagementConfigurer<HttpSecurity> configurer) {
        configurer.sessionConcurrency(
                concurrency -> concurrency.expiredSessionStrategy(
                        Objects.requireNonNullElseGet(expiredSessionStrategy,
                                VaadinExpiredSessionStrategy::new)));
    }

    private void customizeAuthorizeHttpRequests(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry registry) {
        registry.requestMatchers(defaultPermitMatcher()).permitAll()
                .requestMatchers(getRequestUtil()::isSecuredFlowRoute)
                .authenticated();
        if (EndpointRequestUtil.isHillaAvailable()) {
            registry.requestMatchers(getRequestUtil()::isSecuredHillaRoute)
                    .access(getRequestUtil()::authorizeHillaRoute);
            registry.requestMatchers(getRequestUtil()::isEndpointRequest)
                    .authenticated();
        }
    }

    private ApplicationContext getApplicationContext() {
        return getBuilder().getSharedObject(ApplicationContext.class);
    }

    private <T> void setSharedObject(Class<T> type, T object) {
        getBuilder().setSharedObject(type, object);
    }

    private <T> Optional<T> getSharedObject(Class<T> type) {
        return Optional.ofNullable(getBuilder().getSharedObject(type));
    }

    private <T> T getSharedObjectOrBean(Class<T> type) {
        return getSharedObject(type).orElseGet(() -> {
            var provider = getApplicationContext().getBeanProvider(type);
            T bean = provider.getIfAvailable();
            if (bean != null) {
                getBuilder().setSharedObject(type, bean);
            }
            return bean;
        });
    }

}
