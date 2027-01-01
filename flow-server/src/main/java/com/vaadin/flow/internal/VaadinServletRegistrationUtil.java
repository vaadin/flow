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
package com.vaadin.flow.internal;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletRegistration;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletContext;

/**
 * Finds the registration of the Vaadin servlet in a servlet context.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
public final class VaadinServletRegistrationUtil {

    private static final String DISPATCHER_FORWARD_MAPPING = "/vaadinServlet/*";

    private static final String ROOT_MAPPING = "/*";

    private static final String VAADIN_RESOURCES_MAPPING = "/VAADIN/*";

    private VaadinServletRegistrationUtil() {
        // Utility class
    }

    /**
     * Checks whether the given registration is for a {@link VaadinServlet}.
     * <p>
     * A registration whose servlet class can't be loaded is not a Vaadin
     * servlet.
     *
     * @param servletRegistration
     *            the servlet registration to check
     * @param servletContext
     *            the servlet context whose class loader loads the servlet class
     * @return {@code true} if the registered servlet is a Vaadin servlet,
     *         {@code false} otherwise
     */
    public static boolean isVaadinServlet(
            ServletRegistration servletRegistration,
            ServletContext servletContext) {
        try {
            String servletClassName = servletRegistration.getClassName();
            // Must use servletContext class loader to load servlet class to
            // work correctly in an OSGi environment (#1311)
            Class<?> servletClass = servletContext.getClassLoader()
                    .loadClass(servletClassName);
            return VaadinServlet.class.isAssignableFrom(servletClass);
        } catch (Exception e) {
            // If the servlet class cannot be loaded or checked, it is not a
            // Vaadin servlet. Assuming it is caused Atmosphere to be
            // initialized for non-Vaadin servlets, e.g. on Liberty (#14889).
            getLogger().debug(
                    "Could not determine whether {} is a Vaadin servlet, "
                            + "assuming it is not",
                    servletRegistration.getName(), e);
            return false;
        }
    }

    /**
     * Finds the registration of the Vaadin servlet in the given context.
     * <p>
     * This is the registration of the first Vaadin servlet initialized in the
     * context. Before any is initialized, it is the only registered Vaadin
     * servlet. Nothing is found when several Vaadin servlets are registered and
     * none is initialized yet, or when the context doesn't allow reading its
     * servlet registrations.
     *
     * @param servletContext
     *            the servlet context to search
     * @return the registration of the Vaadin servlet, or an empty optional if
     *         it can't be determined
     */
    public static Optional<ServletRegistration> findVaadinServletRegistration(
            ServletContext servletContext) {
        VaadinServlet servlet = new VaadinServletContext(servletContext)
                .getAttribute(VaadinServlet.class);
        Optional<ServletRegistration> initializedServletRegistration = Optional
                .ofNullable(servlet).map(VaadinServlet::getServletConfig)
                .flatMap(BootstrapHandlerHelper::getServletRegistration);
        if (initializedServletRegistration.isPresent()) {
            return initializedServletRegistration;
        }
        List<? extends ServletRegistration> registrations = getVaadinServletRegistrations(
                servletContext);
        // Which of several servlets is used is only known once one of them
        // is initialized
        return registrations.size() == 1 ? Optional.of(registrations.get(0))
                : Optional.empty();
    }

    /**
     * Finds the url mapping of the Vaadin servlet in the given context, such as
     * {@literal "/*"} or {@literal "/ui/*"}.
     * <p>
     * The servlet is the one {@link #findVaadinServletRegistration} finds. A
     * servlet mapped to {@literal "/vaadinServlet/*"}, where a root-mapped
     * dispatcher servlet forwards to, has the mapping {@literal "/*"}.
     * Otherwise, of several mappings the first in alphabetical order is used,
     * ignoring {@literal "/VAADIN/*"}.
     *
     * @param servletContext
     *            the servlet context to search
     * @return the url mapping of the Vaadin servlet, or an empty optional if
     *         the servlet can't be determined
     */
    public static Optional<String> findVaadinServletUrlMapping(
            ServletContext servletContext) {
        return findVaadinServletRegistration(servletContext)
                .map(registration -> registration.getMappings()
                        .contains(DISPATCHER_FORWARD_MAPPING) ? ROOT_MAPPING
                                : toUrlMapping(BootstrapHandlerHelper
                                        .findFirstUrlMapping(registration)));
    }

    /**
     * Finds the url mapping of the Vaadin servlet in the given context,
     * preferring the given mapping when a Vaadin servlet has it.
     * <p>
     * The preferred mapping is returned when any registered Vaadin servlet has
     * it, whether that servlet is initialized or not. This keeps the intended
     * mapping when a servlet has several mappings, or when another Vaadin
     * servlet is initialized first. Otherwise the result is the same as
     * {@link #findVaadinServletUrlMapping(ServletContext)}.
     * <p>
     * Mappings are compared and returned in wildcard form: a mapping that ends
     * with {@literal "/"} is followed by {@literal "*"}, and
     * {@literal "/vaadinServlet/*"} counts as {@literal "/*"}.
     *
     * @param servletContext
     *            the servlet context to search
     * @param preferredUrlMapping
     *            the url mapping to prefer, such as {@literal "/ui/*"}, or
     *            {@code null} for none
     * @return the url mapping of the Vaadin servlet, or an empty optional if
     *         the servlet can't be determined
     */
    public static Optional<String> findVaadinServletUrlMapping(
            ServletContext servletContext, String preferredUrlMapping) {
        if (preferredUrlMapping != null) {
            String preferred = toUrlMapping(preferredUrlMapping);
            if (getVaadinServletRegistrations(servletContext).stream()
                    .flatMap(
                            registration -> registration.getMappings().stream())
                    .filter(mapping -> !VAADIN_RESOURCES_MAPPING
                            .equals(mapping))
                    .map(VaadinServletRegistrationUtil::toUrlMapping)
                    .anyMatch(preferred::equals)) {
                return Optional.of(preferred);
            }
        }
        return findVaadinServletUrlMapping(servletContext);
    }

    private static List<? extends ServletRegistration> getVaadinServletRegistrations(
            ServletContext servletContext) {
        try {
            return servletContext.getServletRegistrations().values().stream()
                    .filter(registration -> isVaadinServlet(registration,
                            servletContext))
                    .toList();
        } catch (UnsupportedOperationException e) {
            // The context handed to a listener that was added
            // programmatically, e.g. Spring's ContextLoaderListener, doesn't
            // allow reading servlet registrations
            getLogger().debug("Cannot read the servlet registrations", e);
            return List.of();
        }
    }

    private static String toUrlMapping(String mapping) {
        if (DISPATCHER_FORWARD_MAPPING.equals(mapping)) {
            return ROOT_MAPPING;
        }
        return mapping.endsWith("/") ? (mapping + "*") : mapping;
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(VaadinServletRegistrationUtil.class);
    }
}
