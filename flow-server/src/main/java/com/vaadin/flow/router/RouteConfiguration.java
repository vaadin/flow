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
package com.vaadin.flow.router;

import java.io.Serializable;
import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.router.internal.AbstractRouteRegistry;
import com.vaadin.flow.router.internal.BeforeEnterHandler;
import com.vaadin.flow.router.internal.HasUrlParameterFormat;
import com.vaadin.flow.router.internal.PathUtil;
import com.vaadin.flow.router.internal.RouteUtil;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.server.InvalidRouteConfigurationException;
import com.vaadin.flow.server.RouteRegistry;
import com.vaadin.flow.server.SessionRouteRegistry;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.server.startup.ApplicationRouteRegistry;
import com.vaadin.flow.shared.Registration;

/**
 * Route configuration helper class for adding, removing and reading routes from
 * the different registries.
 *
 * @since 1.3
 */
public class RouteConfiguration implements Serializable {

    private RouteRegistry handledRegistry;

    private RouteConfiguration(RouteRegistry registry) {
        handledRegistry = registry;
    }

    /**
     * Get a {@link RouteConfiguration} that edits the session scope routes.
     * This requires that {@link VaadinSession#getCurrent()} is populated.
     * <p>
     * Note! Session scoped registry sees also the application scope routes.
     *
     * @return configurator for session scope routes
     */
    public static RouteConfiguration forSessionScope() {
        return new RouteConfiguration(getSessionRegistry());
    }

    /**
     * Get a {@link RouteConfiguration} that edits the application scope routes.
     * This requires that {@link VaadinServlet#getCurrent()} is populated.
     *
     * @return configurator for application scope routes
     */
    public static RouteConfiguration forApplicationScope() {
        return new RouteConfiguration(getApplicationRegistry());
    }

    /**
     * Get a {@link RouteConfiguration} for editing the given RouteRegistry
     * implementation. This enables editing of registry when the required
     * {@link CurrentInstance} is not yet populated.
     *
     * @param registry
     *            registry to edit through the controller
     * @return configurator for editing given registry
     */
    public static RouteConfiguration forRegistry(RouteRegistry registry) {
        return new RouteConfiguration(registry);
    }

    /**
     * Resolves the logical parent of the given navigation target in this
     * configuration's registry, without instantiating the route or its parent.
     * <p>
     * The parent is resolved from a {@link RouteParent} annotation (its dynamic
     * {@link RouteParent#resolver()} or static {@link RouteParent#value()}),
     * or, when none is declared, derived from the route URL by walking up to
     * the registered route serving the nearest ancestor path.
     *
     * @param navigationTarget
     *            the navigation target to resolve the logical parent for, not
     *            {@code null}
     * @param parameters
     *            the route parameters the navigation target is resolved with,
     *            not {@code null}
     * @return the logical parent reference, or an empty {@link Optional} if the
     *         target has no logical parent
     * @throws InvalidRouteConfigurationException
     *             if a parent declared through {@link RouteParent} is not a
     *             registered route
     * @since 25.2
     */
    public Optional<RouteReference> getRouteParent(
            Class<? extends Component> navigationTarget,
            RouteParameters parameters) {
        return RouteUtil.getRouteParent(handledRegistry, navigationTarget,
                parameters);
    }

    /**
     * Resolves the logical route hierarchy of the given navigation target in
     * this configuration's registry, without instantiating any of the routes.
     * <p>
     * The returned list is the chain of the target and all its logical
     * ancestors (resolved through
     * {@link #getRouteParent(Class, RouteParameters)}), ordered from the
     * hierarchy root to the given navigation target, which is the last element.
     * Each entry carries the route parameters it should be resolved with, so it
     * can be used to build a breadcrumb trail or a hierarchical menu.
     *
     * @param navigationTarget
     *            the navigation target to resolve the hierarchy for, not
     *            {@code null}
     * @param parameters
     *            the route parameters the navigation target is resolved with,
     *            not {@code null}
     * @return the chain of the target and its logical ancestors, ordered from
     *         root to the navigation target, never empty
     * @throws InvalidRouteConfigurationException
     *             if a parent declared through {@link RouteParent} is not a
     *             registered route
     * @since 25.2
     */
    public List<RouteReference> getRouteHierarchy(
            Class<? extends Component> navigationTarget,
            RouteParameters parameters) {
        return RouteUtil.getRouteHierarchy(handledRegistry, navigationTarget,
                parameters);
    }

    /* Static getters for getting information on registered routes */

    /**
     * Get the {@link RouteData} for all registered navigation targets.
     * <p>
     * Note! This would be best to request for session scope registry as it will
     * then contain the actual currently visible routes from both the session
     * and application scopes.
     * <p>
     * Note! Size of the list is only main routes as RouteData will contain a
     * list of alias route registrations.
     *
     * @return list of all routes available
     */
    public List<RouteData> getAvailableRoutes() {
        return handledRegistry.getRegisteredRoutes();
    }

    /**
     * Check if the given path is available.
     *
     * @param path
     *            path to check for availability
     * @return true if there exists a route for the given path
     * @since 4.0
     */
    public boolean isPathAvailable(String path) {
        if (handledRegistry instanceof AbstractRouteRegistry) {
            return ((AbstractRouteRegistry) handledRegistry).getConfiguration()
                    .hasTemplate(path);
        }
        return getAvailableRoutes().stream()
                .anyMatch(routeData -> routeData.getTemplate().equals(path)
                        || routeData.getRouteAliases().stream()
                                .anyMatch(routeAliasData -> routeAliasData
                                        .getTemplate().equals(path)));
    }

    /**
     * Check if the route is available as a registered target.
     *
     * @param route
     *            target class to check for registration
     * @return true if class is registered
     */
    public boolean isRouteRegistered(Class<? extends Component> route) {
        return handledRegistry.getTemplate(route).isPresent();
    }

    /**
     * Gets the registered route class for a given path. Returns an empty
     * optional if no navigation target corresponds to the given path.
     *
     * @param path
     *            path to get route for
     * @return optional containing the path component or empty if not found
     */
    public Optional<Class<? extends Component>> getRoute(String path) {
        return getRoute(path, Collections.emptyList());
    }

    /**
     * Gets the optional navigation target class for a given Location matching
     * with path segments.
     *
     * @param path
     *            path to get navigation target for, not {@code null}
     * @param segments
     *            segments given for path
     * @return optional navigation target corresponding to the given path and
     *         segments
     */
    public Optional<Class<? extends Component>> getRoute(String path,
            List<String> segments) {
        return handledRegistry
                .getNavigationTarget(PathUtil.getPath(path, segments));
    }

    /**
     * Add a listener that is notified when routes change for the registry.
     *
     * @param listener
     *            listener to add
     * @return registration for removing the listener
     */
    public Registration addRoutesChangeListener(
            RoutesChangedListener listener) {
        return handledRegistry.addRoutesChangeListener(listener);
    }

    /* edit methods */

    /**
     * Block updates to the registry configuration from other threads until
     * update command has completed.
     * <p>
     * Using this method makes the registry changes made inside the command
     * atomic for the registry as no one else can change the state during the
     * duration of the command.
     * <p>
     * Any other configuration thread for the same registry will be blocked
     * until all the update locks have been released.
     * <p>
     * Note! During an update other threads will get the pre-update state of the
     * registry until the update has fully completed.
     *
     * @param command
     *            command to execute for the update
     */
    public void update(Command command) {
        handledRegistry.update(command);
    }

    /**
     * Giving a navigation target here will handle the {@link Route} annotation
     * to get the path and also register any {@link RouteAlias} that may be on
     * the class.
     * <p>
     * A navigation target with {@link Route#developmentOnly()} set is not
     * registered when the application runs in production mode.
     *
     * @param navigationTarget
     *            navigation target to register
     * @throws InvalidRouteConfigurationException
     *             thrown if exact route already defined in this scope
     */
    public void setAnnotatedRoute(Class<? extends Component> navigationTarget) {
        Route routeAnnotation = navigationTarget.getAnnotation(Route.class);
        if (routeAnnotation == null) {
            String message = String.format(
                    "Given navigationTarget %s is missing the '@Route' annotation.",
                    navigationTarget.getName());
            throw new InvalidRouteConfigurationException(message);
        }
        if (routeAnnotation.developmentOnly() && ApplicationConfiguration
                .get(handledRegistry.getContext()).isProductionMode()) {
            LoggerFactory.getLogger(RouteConfiguration.class).debug(
                    "Not registering route {} because it is development only and the application runs in production mode.",
                    navigationTarget.getName());
            return;
        }
        String route = RouteUtil.getRoutePath(handledRegistry.getContext(),
                navigationTarget);
        handledRegistry.setRoute(route, navigationTarget, RouteUtil
                .getParentLayouts(handledRegistry, navigationTarget, route));

        for (RouteAlias alias : navigationTarget
                .getAnnotationsByType(RouteAlias.class)) {
            String path = RouteUtil.getRouteAliasPath(navigationTarget, alias);
            handledRegistry.setRoute(path, navigationTarget, RouteUtil
                    .getParentLayouts(handledRegistry, navigationTarget, path));
        }
    }

    /**
     * Register a navigation target on the specified path. Any
     * {@link ParentLayout} annotation on class will be used to populate layout
     * chain, but {@link Route} and {@link RouteAlias} will not be taken into
     * consideration.
     *
     * @param path
     *            path to register navigation target to
     * @param navigationTarget
     *            navigation target to register
     * @throws InvalidRouteConfigurationException
     *             thrown if exact route already defined in this scope
     */
    public void setParentAnnotatedRoute(String path,
            Class<? extends Component> navigationTarget) {
        handledRegistry.setRoute(path, navigationTarget,
                RouteUtil.getParentLayoutsForNonRouteTarget(navigationTarget));
    }

    /**
     * Register a navigation target with specified path and with no parent
     * layouts.
     * <p>
     * Note! Any {@link ParentLayout}, {@link Route} or {@link RouteAlias} will
     * be ignored in route handling.
     *
     * @param path
     *            path to register navigation target to
     * @param navigationTarget
     *            navigation target to register
     * @throws InvalidRouteConfigurationException
     *             thrown if exact route already defined in this scope
     */
    public void setRoute(String path,
            Class<? extends Component> navigationTarget) {
        setRoute(path, navigationTarget, Collections.emptyList());
    }

    /**
     * Register a navigation target with specified path and given parent layout
     * chain.
     * <p>
     * Note! Any {@link ParentLayout}, {@link Route} or {@link RouteAlias} will
     * be ignored in route handling.
     *
     * @param path
     *            path to register navigation target to
     * @param navigationTarget
     *            navigation target to register
     * @param parentChain
     *            chain of parent layouts that should be used with this target
     * @throws InvalidRouteConfigurationException
     *             thrown if exact route already defined in this scope
     */
    public void setRoute(String path,
            Class<? extends Component> navigationTarget,
            List<Class<? extends RouterLayout>> parentChain) {
        handledRegistry.setRoute(path, navigationTarget, parentChain);
    }

    /**
     * Register a navigation target with specified path and given parent layout
     * chain.
     * <p>
     * Note! Any {@link ParentLayout}, {@link Route} or {@link RouteAlias} will
     * be ignored in route handling.
     *
     * @param path
     *            path to register navigation target to
     * @param navigationTarget
     *            navigation target to register
     * @param parentChain
     *            chain of parent layouts that should be used with this target
     * @throws InvalidRouteConfigurationException
     *             thrown if exact route already defined in this scope
     */
    public void setRoute(String path,
            Class<? extends Component> navigationTarget,
            Class<? extends RouterLayout>... parentChain) {
        // This method is unchecked for the type due to varargs
        handledRegistry.setRoute(path, navigationTarget,
                Arrays.asList(parentChain));
    }

    /**
     * Remove the given navigation target route registration. Path where the
     * navigation target was may still be usable, e.g. we remove target with url
     * param and there is left a non param target, but will not return the
     * removed target.
     * <p>
     * Note! this will remove target route and if possible any
     * {@link RouteAlias} route that can be found for the class.
     *
     * @param navigationTarget
     *            navigation target class to remove
     */
    public void removeRoute(Class<? extends Component> navigationTarget) {
        handledRegistry.removeRoute(navigationTarget);
    }

    /**
     * Remove all registrations for given path. This means that any navigation
     * target registered on the given path will be removed. But if a removed
     * navigationTarget for the path exists it is then stored with a new main
     * path so it can still get a resolved url.
     * <p>
     * E.g. path "home" contains HomeView and DetailsView[String path param]
     * both will be removed.
     * <p>
     * Note! The restored path will be the first found match for all paths that
     * are registered.
     * <p>
     * In case navigationTarget is a
     * {@link com.vaadin.flow.router.HasUrlParameter}, path argument needs to
     * include the parameter placeholder which is added automatically.
     * Otherwise, using {@link #removeRoute(String, Class)} is preferred in such
     * a case.
     *
     * @param path
     *            path for which to remove all navigation targets
     */
    public void removeRoute(String path) {
        handledRegistry.removeRoute(path);
    }

    /**
     * Remove only the specified navigationTarget from the path and not other
     * targets if they exist for the same path.
     * <p>
     * Note! If another path exists for the removed navigation target it will
     * get a new main path so it can still get a resolved url. The restored path
     * will be the first found match for all paths that are registered.
     *
     * @param path
     *            path to remove from registry
     * @param navigationTarget
     *            path navigation target to remove
     */
    public void removeRoute(String path,
            Class<? extends Component> navigationTarget) {
        handledRegistry.removeRoute(path, navigationTarget);
    }

    /**
     * Get the registry that this configuration is working with.
     *
     * @return handled RouteRegistry
     */
    public RouteRegistry getHandledRegistry() {
        return handledRegistry;
    }

    /**
     * Get the registered url string for given navigation target.
     * <p>
     * Note! If the navigation target has a url parameter that is required then
     * this method will throw an IllegalArgumentException.
     *
     * @param navigationTarget
     *            navigation target to get url for
     * @return url for the navigation target
     * @throws IllegalArgumentException
     *             if the navigation target requires a parameter
     */
    public String getUrl(Class<? extends Component> navigationTarget) {
        return getUrl(navigationTarget, RouteParameters.empty());
    }

    /**
     * Return the url base without any route parameters.
     *
     * @param navigationTarget
     *            navigation target to get url for
     * @return optional url base without route parameters or empty if there is
     *         no registered route for {@code navigationTarget}, not
     *         {@code null}
     */
    public Optional<String> getUrlBase(
            Class<? extends Component> navigationTarget) {
        final Optional<String> template = getTemplate(navigationTarget);
        if (template.isPresent()) {
            return Optional
                    .of(HasUrlParameterFormat.getUrlBase(template.get()));
        } else {
            return Optional.empty();
        }
    }

    /**
     * Gets the route template for the given target.
     *
     * @param navigationTarget
     *            target class.
     * @return main template for the given target.
     * @since 4.0
     */
    public Optional<String> getTemplate(
            Class<? extends Component> navigationTarget) {
        return handledRegistry.getTemplate(navigationTarget);
    }

    /**
     * Get the url string for given navigation target with the parameter in the
     * url.
     * <p>
     * Note! Given parameter is checked for correct class type. This means that
     * if the navigation target defined parameter is of type {@code Boolean}
     * then calling getUrl with a {@code String} will fail.
     *
     * @param navigationTarget
     *            navigation target to get url for
     * @param parameter
     *            parameter to embed into the generated url
     * @param <T>
     *            url parameter type
     * @param <C>
     *            navigation target type
     * @return url for the navigation target with parameter
     */
    public <T, C extends Component & HasUrlParameter<T>> String getUrl(
            Class<? extends C> navigationTarget, T parameter) {
        return getUrl(navigationTarget,
                HasUrlParameterFormat.getParameters(parameter));
    }

    /**
     * Get the url string for given navigation target with the parameters in the
     * url.
     * <p>
     * Note! Given parameters are checked for correct class type. This means
     * that if the navigation target defined parameter is of type
     * {@code Boolean} then calling getUrl with a {@code String} will fail.
     *
     * @param navigationTarget
     *            navigation target to get url for
     * @param parameters
     *            parameters to embed into the generated url, not null
     * @param <T>
     *            url parameter type
     * @param <C>
     *            navigation target type
     * @return url for the navigation target with parameter
     */
    public <T, C extends Component & HasUrlParameter<T>> String getUrl(
            Class<? extends C> navigationTarget, List<T> parameters) {
        return getUrl(navigationTarget,
                HasUrlParameterFormat.getParameters(parameters));
    }

    /**
     * Gets the url which navigates to given navigationTarget using given
     * parameters.
     * <p>
     * The url carries no query string; use
     * {@link #getUrl(Class, RouteParameters, QueryParameters)} to append one.
     *
     * @param navigationTarget
     *            navigation target.
     * @param parameters
     *            route parameters.
     * @return the url which navigates to given navigationTarget using given
     *         parameters.
     * @throws NotFoundException
     *             in case the navigationTarget is not registered with a url
     *             template matching the given parameters.
     * @since 4.0
     */
    public String getUrl(Class<? extends Component> navigationTarget,
            RouteParameters parameters) {

        Optional<String> targetUrl = handledRegistry
                .getTargetUrl(navigationTarget, parameters);
        if (!targetUrl.isPresent()) {
            throw new NotFoundException(String.format(
                    "No route found for the given navigation target '%s' and parameters '%s'",
                    navigationTarget.getName(), parameters.toString()));
        }
        return targetUrl.get();
    }

    /**
     * Gets the url which navigates to given navigationTarget using given route
     * parameters, followed by the query string of given query parameters.
     *
     * <pre>{@code
     * // => "orders/1001?tab=items"
     * config.getUrl(OrderView.class, new RouteParameters("orderId", "1001"),
     *         QueryParameters.of("tab", "items"));
     * }</pre>
     *
     * The {@code ?} is only added when there are query parameters, so for
     * {@link QueryParameters#empty()} this returns the same url as
     * {@link #getUrl(Class, RouteParameters)}.
     *
     * @param navigationTarget
     *            navigation target.
     * @param parameters
     *            route parameters.
     * @param queryParameters
     *            query parameters to append to the url.
     * @return the url which navigates to given navigationTarget with given
     *         query parameters.
     * @throws NotFoundException
     *             in case the navigationTarget is not registered with a url
     *             template matching the given parameters.
     * @since 25.4
     */
    public String getUrl(Class<? extends Component> navigationTarget,
            RouteParameters parameters, QueryParameters queryParameters) {
        String url = getUrl(navigationTarget, parameters);
        String queryString = queryParameters.getQueryString();
        return queryString.isEmpty() ? url : url + "?" + queryString;
    }

    /* Private methods */

    private static RouteRegistry getApplicationRegistry() {
        return ApplicationRouteRegistry
                .getInstance(VaadinService.getCurrentOrThrow().getContext());
    }

    private static RouteRegistry getSessionRegistry() {
        return SessionRouteRegistry
                .getSessionRegistry(VaadinSession.getCurrentOrThrow());
    }

    @SafeVarargs
    private final boolean isAnnotatedParameter(
            Class<? extends Component> navigationTarget,
            Class<? extends Annotation>... parameterAnnotations) {
        for (Class<? extends Annotation> annotation : parameterAnnotations) {
            if (ParameterDeserializer.isAnnotatedParameter(navigationTarget,
                    annotation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Get the {@link RouteData} for all accessible registered navigation
     * targets with a menu information. Access checking depends on the active
     * {@link VaadinService} and {@link VaadinRequest}.
     * <p>
     * Automatically adds access controls from UI if available. Returns an empty
     * list if there is neither a current UI nor a current request, as the
     * access controls are then unknown. With a current UI but no request, e.g.
     * in {@code UI.access}, the access controls check access without a request.
     * The default {@code NavigationAccessControl} treats the user as anonymous.
     * The Spring integration finds the logged-in user through the session.
     *
     * @return list of accessible menu routes available for handled registry
     * @since 24.5
     */
    public List<RouteData> getRegisteredAccessibleMenuRoutes() {
        UI ui = UI.getCurrent();
        if (ui != null) {
            List<BeforeEnterListener> accessControls = ui.getInternals()
                    .getListeners(BeforeEnterHandler.class).stream()
                    .filter(BeforeEnterListener.class::isInstance)
                    .map(BeforeEnterListener.class::cast).toList();
            return getRegisteredAccessibleMenuRoutes(accessControls);
        }
        // Without a UI there are no access controls, and the registry would
        // then return all menu routes unfiltered, also in background threads
        if (VaadinRequest.getCurrent() == null) {
            return Collections.emptyList();
        }

        return getRegisteredAccessibleMenuRoutes(Collections.emptyList());
    }

    /**
     * Get the {@link RouteData} for all accessible registered navigation
     * targets with a menu information. Access checking depends on the active
     * {@link VaadinService} and {@link VaadinRequest} and the given collection
     * of access controls.
     * <p>
     * If the given collection has no {@code NavigationAccessControl}, all menu
     * routes are returned unfiltered.
     * <p>
     * Without a current request, e.g. in {@code UI.access}, the current
     * {@link VaadinService} is used, and an empty list is returned if there is
     * none. The access controls then check access without a request. The
     * default {@code NavigationAccessControl} treats the user as anonymous. The
     * Spring integration finds the logged-in user through the session.
     *
     * @param accessControls
     *            the access controls to use for checking access
     * @return list of accessible menu routes available for handled registry
     * @since 24.5
     */
    public List<RouteData> getRegisteredAccessibleMenuRoutes(
            Collection<BeforeEnterListener> accessControls) {
        return getHandledRegistry().getRegisteredAccessibleMenuRoutes(
                VaadinRequest.getCurrent(), accessControls);
    }
}
