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

import jakarta.servlet.http.HttpServletRequest;

import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.ClassUtils;
import org.springframework.web.context.support.ServletContextResource;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.servlet.mvc.Controller;
import org.springframework.web.servlet.mvc.ServletForwardingController;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;
import org.springframework.web.util.UrlPathHelper;

import com.vaadin.flow.server.VaadinServlet;

/**
 * Vaadin servlet configuration.
 * <p>
 * The configuration is used only when the Vaadin servlet is mapped to the root
 * ({@literal "/*"}) because in this case the servlet is mapped to
 * {@literal "/vaadinServlet/*"} instead of ({@literal "/*"}). It's done to make
 * possible to configure other Spring services (like endpoints) which have
 * overlapping path.
 *
 *
 * @author Vaadin Ltd
 *
 * @since 10.0
 */
@AutoConfiguration(before = WebMvcAutoConfiguration.class)
@Conditional(RootMappedCondition.class)
public class VaadinServletConfiguration {

    static final String VAADIN_SERVLET_MAPPING = "/vaadinServlet/*";

    /** Name of the property that holds the URLs excluded from Vaadin. */
    public static final String EXCLUDED_URLS_PROPERTY = "vaadin.excludeUrls";

    /**
     * Creates the configuration. Spring instantiates it.
     */
    public VaadinServletConfiguration() {
        // Default constructor
    }

    /**
     * Gets the excluded URLs in a way compatible with both plain Spring and
     * Spring Boot.
     *
     * @param environment
     *            the application environment
     * @return the excluded URLs or null if none is defined
     */
    private static List<String> getExcludedUrls(Environment environment) {
        if (SpringUtil.isSpringBoot()) {
            try {
                return (List<String>) Class.forName(
                        "com.vaadin.flow.spring.VaadinConfigurationProperties")
                        .getMethod("getExcludedUrls", Environment.class)
                        .invoke(null, environment);
            } catch (IllegalAccessException | IllegalArgumentException
                    | InvocationTargetException | NoSuchMethodException
                    | SecurityException | ClassNotFoundException e) {
                LoggerFactory.getLogger(RootMappedCondition.class).error(
                        "Unable to find excluded URLs from properties", e);
                return null;
            }
        } else {
            String value = environment.getProperty(EXCLUDED_URLS_PROPERTY);
            if (value == null || value.isEmpty()) {
                return Collections.emptyList();
            } else {
                return Arrays.stream(value.split(",")).map(url -> url.trim())
                        .toList();
            }
        }
    }

    /**
     * Handler mapping that forwards everything to Vaadin except the URLs the
     * application excluded and the requests a static resource handler answers.
     * <p>
     * Unless the application replaced the forwarding controller, nothing is
     * forwarded to Vaadin when no servlet is registered under the name that
     * requests are forwarded to. A request that no other handler takes then
     * gets a not-found response instead of a server error.
     *
     * @since 24.0
     */
    public static class RootExcludeHandler extends SimpleUrlHandlerMapping {
        private final List<String> excludeUrls;
        private final AntPathMatcher matcher;
        private final UrlPathHelper urlPathHelper = new UrlPathHelper();
        private final HandlerMapping resourceHandlerMapping;
        private final String forwardingServletName;
        private volatile boolean missingServletLogged;

        /**
         * Creates the handler mapping.
         *
         * @param excludeUrls
         *            the URL patterns that must not be forwarded to Vaadin, or
         *            {@code null} to forward everything
         * @param vaadinForwardingController
         *            the controller that forwards a request to Vaadin
         * @param resourceHandlerMapping
         *            the mapping consulted for static resources before
         *            forwarding, or {@code null} to skip that check
         * @since 24.8.1
         */
        public RootExcludeHandler(List<String> excludeUrls,
                Controller vaadinForwardingController,
                HandlerMapping resourceHandlerMapping) {
            this.excludeUrls = excludeUrls;
            this.resourceHandlerMapping = resourceHandlerMapping;
            forwardingServletName = vaadinForwardingController instanceof VaadinForwardingController forwardingController
                    ? forwardingController.servletName
                    : null;
            matcher = new AntPathMatcher();

            setOrder(Ordered.LOWEST_PRECEDENCE - 1);

            // This is /** and not /* so that it is not interpreted as a
            // "default handler"
            // and we can override the behavior in getHandlerInternal
            setUrlMap(Collections.singletonMap("/**",
                    vaadinForwardingController));
        }

        @Override
        protected Object getHandlerInternal(HttpServletRequest request)
                throws Exception {
            // Decides whether the request goes to the Vaadin servlet. Requests
            // that must not go there return null, which leaves them to other
            // handlers or a not-found response. Static resources served by a
            // handler that is not mapped to the root return that handler. All
            // other requests get the forwarding controller from super.
            if (forwardingServletName != null && request.getServletContext()
                    .getNamedDispatcher(forwardingServletName) == null) {
                if (!missingServletLogged) {
                    missingServletLogged = true;
                    getLogger().debug(
                            "No servlet named '{}' is registered, so requests are not forwarded to Vaadin",
                            forwardingServletName);
                }
                // Forwarding would fail with a server error
                return null;
            }
            if (excludeUrls != null && !excludeUrls.isEmpty()) {
                String requestPath = urlPathHelper
                        .getPathWithinApplication(request);
                for (String pattern : excludeUrls) {
                    if (matcher.match(pattern, requestPath)) {
                        getLogger().debug(
                                "Ignoring request to {} excluded by {}",
                                requestPath, pattern);
                        return null;
                    }
                }
            }
            if (resourceHandlerMapping != null) {
                // Check if the request is for a static resource
                HandlerExecutionChain handler = resourceHandlerMapping
                        .getHandler(request);
                if (handler != null) {
                    Object innerHandler = handler.getHandler();
                    if (innerHandler instanceof ResourceHttpRequestHandler resourceHttpRequestHandler) {
                        if (!mapsToRoot(resourceHttpRequestHandler)) {
                            // We cannot use the context resource mapped to / as
                            // it would overwrite all
                            // routes. Anything mapped to only a certain part of
                            // the app is okay to use.
                            return handler;
                        }
                    }
                }
            }
            return super.getHandlerInternal(request);
        }

        private boolean mapsToRoot(
                ResourceHttpRequestHandler resourceHttpRequestHandler) {
            return resourceHttpRequestHandler.getLocations().stream()
                    .anyMatch(location -> {
                        return location instanceof ServletContextResource servletContextResource
                                && "/".equals(servletContextResource.getPath());
                    });
        }

        /**
         * Gets the logger of the concrete handler class.
         *
         * @return the logger to use
         */
        protected Logger getLogger() {
            return LoggerFactory.getLogger(getClass());
        }

    }

    /**
     * Makes an url handler mapping allowing to forward requests from a
     * {@link DispatcherServlet} to {@link VaadinServlet}.
     *
     * @param environment
     *            the application environment
     * @param vaadinForwardingController
     *            the controller forwarding requests to the Vaadin servlet
     * @param resourceHandlerMapping
     *            the resource handler mapping, if available
     * @return an url handler mapping instance which forwards requests to vaadin
     *         servlet
     * @since 25.3
     */
    @Bean
    public RootExcludeHandler vaadinRootMapping(Environment environment,
            @Qualifier("vaadinForwardingController") Controller vaadinForwardingController,
            @Autowired(required = false) @Qualifier("resourceHandlerMapping") HandlerMapping resourceHandlerMapping) {
        return new RootExcludeHandler(getExcludedUrls(environment),
                vaadinForwardingController, resourceHandlerMapping);
    }

    /**
     * Makes a forwarding controller.
     *
     * @return a forwarding controller
     */
    @Bean(name = "vaadinForwardingController")
    public Controller vaadinForwardingController() {
        return new VaadinForwardingController(
                ClassUtils.getShortNameAsProperty(SpringServlet.class));
    }

    private static final class VaadinForwardingController
            extends ServletForwardingController {
        private final String servletName;

        private VaadinForwardingController(String servletName) {
            this.servletName = servletName;
            setServletName(servletName);
        }
    }

}
