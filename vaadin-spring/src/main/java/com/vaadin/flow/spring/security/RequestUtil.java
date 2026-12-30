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
import jakarta.servlet.http.HttpServletRequest;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthoritiesAuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.internal.VaadinServletRegistrationUtil;
import com.vaadin.flow.internal.hilla.EndpointRequestUtil;
import com.vaadin.flow.internal.hilla.FileRouterRequestUtil;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.router.Router;
import com.vaadin.flow.router.internal.NavigationRouteTarget;
import com.vaadin.flow.router.internal.RouteTarget;
import com.vaadin.flow.server.HandlerHelper;
import com.vaadin.flow.server.RouteRegistry;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.auth.AccessCheckDecision;
import com.vaadin.flow.server.auth.AccessCheckResult;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.server.auth.NavigationAccessControl;
import com.vaadin.flow.server.auth.NavigationContext;
import com.vaadin.flow.spring.RootMappedCondition;
import com.vaadin.flow.spring.VaadinConfigurationProperties;

/**
 * Contains utility methods related to request handling.
 * 
 * @since 17.0
 */
public class RequestUtil {

    private static final ThreadLocal<Boolean> ROUTE_PATH_MATCHER_RUNNING = new ThreadLocal<>();

    private final AuthenticatedAuthorizationManager<?> authenticatedAuthenticationManager = new AuthenticatedAuthorizationManager<>();

    private final AuthoritiesAuthorizationManager authoritiesAuthorizationManager = new AuthoritiesAuthorizationManager();

    @Autowired
    private ObjectProvider<NavigationAccessControl> accessControl;

    @Autowired
    private ObjectProvider<VaadinConfigurationProperties> configurationProperties;

    @Autowired
    private Environment environment;

    // Field injection like the other dependencies: constructor injection
    // would remove the public no-argument constructor
    @SuppressWarnings("java:S6813")
    @Autowired
    private ObjectProvider<ServletContext> servletContext;

    @Autowired(required = false)
    private EndpointRequestUtil endpointRequestUtil;

    @Autowired(required = false)
    private FileRouterRequestUtil fileRouterRequestUtil;

    private VaadinRolePrefixHolder rolePrefixHolder;

    private WebIconsRequestMatcher webIconsRequestMatcher;

    private PwaResourcesRequestMatcher pwaResourcesRequestMatcher;

    private volatile String servletUrlMapping;

    private volatile String propertyUrlMapping;

    /**
     * Creates the helper. Spring instantiates it as a bean.
     */
    public RequestUtil() {
        // Default constructor
    }

    /**
     * Checks whether the request is an internal request.
     * <p>
     * An internal request is one that is needed for all Vaadin applications to
     * function, e.g. UIDL or init requests.
     * <p>
     * Note that bootstrap requests for any route or static resource requests
     * are not internal, neither are resource requests for the JS bundle.
     *
     * @param request
     *            the servlet request
     * @return {@code true} if the request is Vaadin internal, {@code false}
     *         otherwise
     */
    public boolean isFrameworkInternalRequest(HttpServletRequest request) {
        String vaadinMapping = getUrlMapping();
        return HandlerHelper.isFrameworkInternalRequest(vaadinMapping, request);
    }

    /**
     * Checks whether the request targets an endpoint.
     *
     * @param request
     *            the servlet request
     * @return {@code true} if the request is targeting an enpoint,
     *         {@code false} otherwise
     */
    public boolean isEndpointRequest(HttpServletRequest request) {
        if (endpointRequestUtil != null) {
            return endpointRequestUtil.isEndpointRequest(request);
        }
        return false;
    }

    /**
     * Checks whether the request targets an endpoint that is public, i.e.
     * marked as @{@link AnonymousAllowed}.
     *
     * @param request
     *            the servlet request
     * @return {@code true} if the request is targeting an anonymous endpoint,
     *         {@code false} otherwise
     */
    public boolean isAnonymousEndpoint(HttpServletRequest request) {
        if (endpointRequestUtil != null) {
            return endpointRequestUtil.isAnonymousEndpoint(request);
        }
        return false;
    }

    /**
     * Checks if the request targets a Hilla view that is allowed according to
     * its configuration and the current user.
     *
     * @param request
     *            the HTTP request to check
     * @return {@code true} if the request corresponds to an accessible Hilla
     *         view, {@code false} otherwise
     * @deprecated use {@link #isAnonymousHillaRoute(HttpServletRequest)} to
     *             match requests to Hilla views that do not require
     *             authentication
     * @since 24.4
     */
    @Deprecated(since = "25.0", forRemoval = true)
    public boolean isAllowedHillaView(HttpServletRequest request) {
        if (fileRouterRequestUtil != null) {
            return fileRouterRequestUtil.isRouteAllowed(request);
        }
        return false;
    }

    /**
     * Checks whether the request targets a Flow route that is public, i.e.
     * marked as @{@link AnonymousAllowed}.
     *
     * @param request
     *            the servlet request
     * @return {@code true} if the request is targeting an anonymous route,
     *         {@code false} otherwise
     * @since 18.0
     */
    public boolean isAnonymousRoute(HttpServletRequest request) {
        if (ROUTE_PATH_MATCHER_RUNNING.get() == null) {
            ROUTE_PATH_MATCHER_RUNNING.set(Boolean.TRUE);
            try {
                return isAnonymousRouteInternal(request);
            } finally {
                ROUTE_PATH_MATCHER_RUNNING.remove();
            }
        }
        // A route path check is already in progress for the current request
        // this matcher should be considered only once, since for alias check
        // we are interested only in the other matchers
        return false;
    }

    /**
     * Checks whether the request targets a Flow route secured with navigation
     * access control.
     *
     * @param request
     *            the servlet request
     * @return {@code true} if the request is targeting a Flow route secured
     *         with navigation access control, {@code false} otherwise
     * @since 25.0
     */
    public boolean isSecuredFlowRoute(HttpServletRequest request) {
        return isSecuredFlowRouteInternal(request);
    }

    /**
     * Checks if the request targets a Hilla route that allows anonymous access.
     *
     * @param request
     *            the HTTP request to check
     * @return {@code true} if the request corresponds to a Hilla route that
     *         allows anonymous access, {@code false} otherwise
     * @since 25.0
     */
    public boolean isAnonymousHillaRoute(HttpServletRequest request) {
        if (fileRouterRequestUtil != null) {
            return fileRouterRequestUtil.isAnonymousRoute(request);
        }
        return false;
    }

    /**
     * Checks if the request targets a Hilla route that requires authentication.
     *
     * @param request
     *            the HTTP request to check
     * @return {@code true} if the request corresponds to a Hilla route that
     *         requires authentication, {@code false} otherwise
     * @since 25.0
     */
    public boolean isSecuredHillaRoute(HttpServletRequest request) {
        if (fileRouterRequestUtil != null) {
            return fileRouterRequestUtil.isSecuredRoute(request);
        }
        return false;
    }

    AuthorizationResult authorizeHillaRoute(
            Supplier<? extends Authentication> authenticationSupplier,
            RequestAuthorizationContext context) {
        var authorities = getHillaAllowedAuthorities(context.getRequest());
        if (authorities.isEmpty()) {
            return authenticatedAuthenticationManager
                    .authorize(authenticationSupplier, null);
        } else {
            return authoritiesAuthorizationManager
                    .authorize(authenticationSupplier, authorities);
        }
    }

    /**
     * Gets the authorities that grant access to the Hilla route of the request.
     * <p>
     * The route declares role names, like {@code @RolesAllowed} does, so they
     * are prefixed with the role prefix in the same way as
     * {@link HttpServletRequest#isUserInRole(String)} does in Spring Security.
     * This keeps the check consistent with the filtering of the client-side
     * routes, which uses {@code isUserInRole}.
     */
    private Set<String> getHillaAllowedAuthorities(HttpServletRequest request) {
        if (fileRouterRequestUtil == null) {
            return Collections.emptySet();
        }
        var roles = fileRouterRequestUtil.getAllowedAuthorities(request);
        if (roles.isEmpty()) {
            return roles;
        }
        var rolePrefix = getRolePrefix(request);
        if (rolePrefix == null || rolePrefix.isEmpty()) {
            return roles;
        }
        return roles.stream().map(role -> role.startsWith(rolePrefix) ? role
                : (rolePrefix + role)).collect(Collectors.toSet());
    }

    @Autowired(required = false)
    void setRolePrefixHolder(VaadinRolePrefixHolder rolePrefixHolder) {
        this.rolePrefixHolder = rolePrefixHolder;
    }

    private String getRolePrefix(HttpServletRequest request) {
        if (rolePrefixHolder == null) {
            return "ROLE_";
        }
        if (!rolePrefixHolder.isSet()) {
            // A prefix configured only on the filter chain is not known
            // before a Vaadin request has run, but the request being
            // authorized already carries it
            rolePrefixHolder.resetRolePrefixFromServletRequest(request);
        }
        if (rolePrefixHolder.isSet()) {
            return rolePrefixHolder.getRolePrefix();
        }
        // The default of SecurityContextHolderAwareRequestWrapper
        return "ROLE_";
    }

    /**
     * Checks whether the request targets a custom PWA icon or Favicon path.
     *
     * @param request
     *            the servlet request
     * @return {@code true} if the request is targeting a custom PWA icon or a
     *         custom favicon path, {@code false} otherwise
     * @since 24.3.3
     */
    public boolean isCustomWebIcon(HttpServletRequest request) {
        if (webIconsRequestMatcher == null) {
            VaadinServletService vaadinService = getVaadinService(request);
            if (vaadinService != null) {
                webIconsRequestMatcher = new WebIconsRequestMatcher(
                        vaadinService, getUrlMapping());
            } else {
                getLogger().debug(
                        "WebIconsRequestMatcher cannot be created because VaadinService is not yet available. "
                                + "This may happen after a hot-reload, or for a request without a servlet context, and can cause requests for icons to be blocked by Spring Security.");
                return false;
            }
        }
        return webIconsRequestMatcher.matches(request);
    }

    /**
     * Checks whether the request targets the PWA manifest, the offline page or
     * one of the additional offline resources configured by the application.
     * <p>
     * The default manifest and offline paths are not considered, as they are
     * already part of {@link HandlerHelper#getPublicResources()}.
     *
     * @param request
     *            the servlet request
     * @return {@code true} if the request is targeting a configured PWA
     *         resource, {@code false} otherwise
     * @since 25.2.9
     */
    public boolean isPwaResource(HttpServletRequest request) {
        if (pwaResourcesRequestMatcher == null) {
            VaadinServletService vaadinService = getVaadinService(request);
            if (vaadinService != null) {
                pwaResourcesRequestMatcher = new PwaResourcesRequestMatcher(
                        vaadinService, getUrlMapping());
            } else {
                getLogger().debug(
                        "PwaResourcesRequestMatcher cannot be created because VaadinService is not yet available. "
                                + "This may happen after a hot-reload, or for a request without a servlet context, and can cause requests for PWA resources to be blocked by Spring Security.");
                return false;
            }
        }
        return pwaResourcesRequestMatcher.matches(request);
    }

    /**
     * Utility to create {@link RequestMatcher}s from ant patterns.
     * <p>
     * Since org.springframework.security.web.util.matcher.AntPathRequestMatcher
     * is deprecated and will be removed, callers of this method should be
     * updated to use {@link PathPatternRequestMatcher} instead.
     *
     * <pre>
     * {@code
     *  var matcherBuilder = PathPatternRequestMatcher.withDefaults():
     *  var requestMatcher = matcherBuilder.match(path);
     * }
     * </pre>
     *
     * @param patterns
     *            and patterns
     * @return an array or {@link RequestMatcher} instances for the given
     *         patterns.
     * @deprecated {@code AntPathRequestMatcher} is deprecated and marked for
     *             removal. This method is deprecated without direct
     *             replacement; use {@code PathPatternRequestMatcher} instead.
     * @since 24.3
     */
    @Deprecated(since = "24.8", forRemoval = true)
    public static RequestMatcher[] antMatchers(String... patterns) {
        return Stream.of(patterns).map(PathPatternRequestMatcher::pathPattern)
                .toArray(RequestMatcher[]::new);
    }

    /**
     * Utility to create {@link RequestMatcher}s for a Vaadin routes, using ant
     * patterns and HTTP get method.
     * <p>
     * Since org.springframework.security.web.util.matcher.AntPathRequestMatcher
     * is deprecated and will be removed, callers of this method should be
     * updated to use {@link PathPatternRequestMatcher} instead.
     *
     * <pre>
     * {@code
     *  var matcherBuilder = PathPatternRequestMatcher.withDefaults():
     *  var requestMatcher = matcherBuilder.match(HttpMethod.GET, path);
     * }
     * </pre>
     *
     * @param patterns
     *            ANT patterns
     * @return an array or {@link RequestMatcher} instances for the given
     *         patterns.
     * @deprecated {@code AntPathRequestMatcher} is deprecated and marked for
     *             removal. This method is deprecated without direct
     *             replacement; use {@code PathPatternRequestMatcher} instead.
     * @since 24.3
     */
    @Deprecated(since = "24.8", forRemoval = true)
    public static RequestMatcher[] routeMatchers(String... patterns) {
        return Stream.of(patterns).map(
                p -> PathPatternRequestMatcher.pathPattern(HttpMethod.GET, p))
                .toArray(RequestMatcher[]::new);
    }

    private boolean isSecuredFlowRouteInternal(HttpServletRequest request) {
        NavigationAccessControl navigationAccessControl = accessControl
                .getObject();
        if (!navigationAccessControl.isEnabled()) {
            return false;
        }
        return isFlowRouteInternal(request);
    }

    private boolean isFlowRouteInternal(HttpServletRequest request) {
        String path = getRequestRoutePath(request);
        if (path == null) {
            return false;
        }

        VaadinService service = getVaadinService(request);
        if (service == null) {
            // The service has not yet been initialized. We cannot know if this
            // is an authenticated route, so better say it is not.
            return false;
        }
        Router router = service.getRouter();
        RouteRegistry routeRegistry = router.getRegistry();

        NavigationRouteTarget target = routeRegistry
                .getNavigationRouteTarget(path);
        if (target == null) {
            return false;
        }
        RouteTarget routeTarget = target.getRouteTarget();
        if (routeTarget == null) {
            return false;
        }
        Class<? extends Component> targetView = routeTarget.getTarget();
        return targetView != null;
    }

    private boolean isAnonymousRouteInternal(HttpServletRequest request) {
        String path = getRequestRoutePath(request);
        if (path == null) {
            return false;
        }

        VaadinService service = getVaadinService(request);
        if (service == null) {
            // The service has not yet been initialized. We cannot know if this
            // is an anonymous route, so better say it is not.
            return false;
        }
        Router router = service.getRouter();
        RouteRegistry routeRegistry = router.getRegistry();

        NavigationRouteTarget target = routeRegistry
                .getNavigationRouteTarget(path);
        if (target == null) {
            return false;
        }
        RouteTarget routeTarget = target.getRouteTarget();
        if (routeTarget == null) {
            return false;
        }
        Class<? extends Component> targetView = routeTarget.getTarget();
        if (targetView == null) {
            return false;
        }

        boolean productionMode = service.getDeploymentConfiguration()
                .isProductionMode();
        NavigationAccessControl navigationAccessControl = accessControl
                .getObject();
        if (!navigationAccessControl.isEnabled()) {
            String message = "Navigation Access Control is disabled. Cannot determine if {} refers to a public view, thus access is denied. Please add an explicit request matcher rule for this URL.";
            if (productionMode) {
                getLogger().debug(message, path);
            } else {
                getLogger().info(message, path);
            }
            return false;
        }

        Location location = new Location(path,
                QueryParameters.full(request.getParameterMap()));
        NavigationContext navigationContext = NavigationContext
                .forPublicRouteCheck(router, targetView, location,
                        target.getRouteParameters());

        AccessCheckResult result = navigationAccessControl
                .checkAccess(navigationContext, productionMode);
        boolean isAllowed = result.decision() == AccessCheckDecision.ALLOW;
        if (isAllowed) {
            getLogger().debug("{} refers to a public view", path);
        } else {
            getLogger().debug("{} is not a public view. {}", path,
                    result.reason());
        }
        return isAllowed;
    }

    private String getRequestRoutePath(HttpServletRequest request) {
        String vaadinMapping = getUrlMapping();
        String requestedPath = HandlerHelper
                .getRequestPathInsideContext(request);
        return HandlerHelper
                .getPathIfInsideServlet(vaadinMapping, requestedPath)
                // The path inside the servlet can start with "/", e.g. for
                // servlet path "/foo/" and path info "/", but route mapping is
                // done without one
                .map(path -> path.startsWith("/") ? path.substring(1) : path)
                .orElse(null);
    }

    /**
     * Gets the url mapping for the Vaadin servlet.
     * <p>
     * The mapping is the {@code vaadin.urlMapping} property when a Vaadin
     * servlet registered in the servlet context has that mapping. Without
     * Spring Boot the property defaults to {@literal "/*"} if it is not set. A
     * servlet mapped to {@literal "/vaadinServlet/*"} behind a root-mapped
     * {@code DispatcherServlet} counts as mapped to {@literal "/*"}.
     * <p>
     * The property is used in wildcard form: a root mapping such as
     * {@literal ""} or {@literal "/**"} becomes {@literal "/*"}, and
     * {@literal "/ui/"} becomes {@literal "/ui/*"}.
     * <p>
     * Otherwise the mapping is read from the registration of the Vaadin
     * servlet. If several Vaadin servlets are registered, the first one to be
     * initialized is used. If that servlet has several mappings, the first one
     * in alphabetical order is used.
     * <p>
     * Once found in the registrations, the mapping doesn't change. If the
     * property matches no registered servlet, it is used until the servlet
     * mapping is found: before the servlet is registered, or before one of
     * several Vaadin servlets is initialized.
     *
     * @return the url mapping
     * @see VaadinConfigurationProperties#getUrlMapping()
     * @see RootMappedCondition#getUrlMapping(Environment)
     * @since 25.0
     */
    public String getUrlMapping() {
        String mapping = servletUrlMapping;
        if (mapping == null) {
            mapping = findServletUrlMapping();
            if (mapping != null) {
                servletUrlMapping = mapping;
                warnIfPropertyMappingWasUsed(mapping);
            }
        }
        if (mapping != null) {
            return mapping;
        }
        mapping = getPropertyUrlMapping();
        propertyUrlMapping = mapping;
        return mapping;
    }

    private String getPropertyUrlMapping() {
        VaadinConfigurationProperties properties = configurationProperties
                .getIfAvailable();
        if (properties != null) {
            return toWildcardMapping(properties.getUrlMapping());
        }
        return toWildcardMapping(Objects.requireNonNullElse(
                RootMappedCondition.getUrlMapping(environment), "/*"));
    }

    // Puts the property in the form servlet registrations use, so that it can
    // be compared with them: Spring Boot maps every root mapping value to
    // the same servlet, and "/ui/" maps the same paths as "/ui/*"
    private static String toWildcardMapping(String mapping) {
        if (mapping == null) {
            return null;
        }
        if (RootMappedCondition.isRootMapping(mapping)) {
            return "/*";
        }
        return mapping.endsWith("/") ? (mapping + "*") : mapping;
    }

    private void warnIfPropertyMappingWasUsed(String mapping) {
        String usedMapping = propertyUrlMapping;
        if (usedMapping != null && !usedMapping.equals(mapping)) {
            // Matchers created before the servlet was registered, e.g. the
            // login page and permitted paths, use the property value
            getLogger().warn(
                    "The url mapping '{}' was used before the Vaadin servlet "
                            + "was registered, but the servlet is mapped to "
                            + "'{}'. Set the vaadin.urlMapping property to "
                            + "'{}' so that all security checks use the same "
                            + "mapping.",
                    usedMapping, mapping, mapping);
        }
    }

    private String findServletUrlMapping() {
        ServletContext context = servletContext.getIfAvailable();
        if (context == null) {
            return null;
        }
        return VaadinServletRegistrationUtil
                .findVaadinServletUrlMapping(context, getPropertyUrlMapping())
                .orElse(null);
    }

    /**
     * Prepends to the given {@code path} the url mapping of the Vaadin servlet,
     * as returned by {@link #getUrlMapping()}.
     * <p>
     * A {@literal null} path is treated as empty string; the same applies for
     * url mapping.
     *
     * @param path
     *            the path to prepend the url mapping to
     * @return the path with prepended url mapping.
     * @see VaadinConfigurationProperties#getUrlMapping()
     * @since 24.8
     */
    public String applyUrlMapping(String path) {
        return applyUrlMapping(getUrlMapping(), path);
    }

    /**
     * Prepends to the given {@code path} with the servlet path prefix from
     * input url mapping.
     * <p>
     * A {@literal null} path is treated as empty string; the same applies for
     * url mapping.
     *
     * @return the path with prepended url mapping.
     * @see VaadinConfigurationProperties#getUrlMapping()
     */
    static String applyUrlMapping(String urlMapping, String path) {
        if (urlMapping == null) {
            urlMapping = "";
        } else {
            // remove potential / or /* at the end of the mapping
            urlMapping = urlMapping.replaceFirst("/\\*?$", "");
        }
        if (path == null) {
            path = "";
        } else if (path.startsWith("/")) {
            path = path.substring(1);
        }
        return urlMapping + "/" + path;
    }

    private static VaadinServletService getVaadinService(
            HttpServletRequest request) {
        // Requests that Spring Security creates to check a path have no
        // servlet context when the privilege evaluator has none.
        ServletContext servletContext = request.getServletContext();
        if (servletContext == null) {
            return null;
        }
        // Read the servlet context directly: VaadinServletContext locks the
        // context on every read, and several matchers run for each request.
        Object servlet = servletContext
                .getAttribute(VaadinServlet.class.getName());
        return servlet instanceof VaadinServlet vaadinServlet
                ? vaadinServlet.getService()
                : null;
    }

    private Logger getLogger() {
        return LoggerFactory.getLogger(getClass());
    }

}
