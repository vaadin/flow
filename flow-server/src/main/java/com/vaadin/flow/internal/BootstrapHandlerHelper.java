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

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletRegistration;
import jakarta.servlet.http.HttpServletRequest;

import java.io.Serializable;
import java.util.Map;
import java.util.Optional;

import org.slf4j.LoggerFactory;

import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.HandlerHelper;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.VaadinSession;

/**
 * Helper methods for use in bootstrapping.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 4.0
 */
public final class BootstrapHandlerHelper implements Serializable {

    private BootstrapHandlerHelper() {
        // Only utility methods
    }

    /**
     * Gets the service URL as a URL relative to the request URI.
     *
     * @param vaadinRequest
     *            the request
     * @return the relative service URL
     */
    public static String getServiceUrl(VaadinRequest vaadinRequest) {
        String pathInfo = vaadinRequest.getPathInfo();
        if (pathInfo == null) {
            return ".";
        } else {
            /*
             * Make a relative URL to the servlet by adding one ../ for each
             * path segment in pathInfo (i.e. the part of the requested path
             * that comes after the servlet mapping).
             *
             * Use the raw (percent-encoded) path from the request URI to count
             * segments so that encoded slashes (%2F) in wildcard route
             * parameters are not mistaken for path separators.
             */
            String rawPathInfo = getRawPathInfo(vaadinRequest);
            return HandlerHelper.getCancelingRelativePath(
                    rawPathInfo != null ? rawPathInfo : pathInfo);
        }
    }

    /**
     * Returns the raw (percent-encoded) path info by stripping the context path
     * and servlet path from the request URI. This preserves encoded characters
     * like {@code %2F} that would be decoded in
     * {@link HttpServletRequest#getPathInfo()}.
     *
     * @param vaadinRequest
     *            the request
     * @return the raw path info, or {@code null} if it cannot be determined
     */
    private static String getRawPathInfo(VaadinRequest vaadinRequest) {
        if (vaadinRequest instanceof VaadinServletRequest servletRequest) {
            HttpServletRequest httpRequest = servletRequest
                    .getHttpServletRequest();
            String requestURI = httpRequest.getRequestURI();
            String contextPath = httpRequest.getContextPath();
            String servletPath = httpRequest.getServletPath();
            if (requestURI != null && contextPath != null
                    && servletPath != null) {
                int prefixLength = contextPath.length() + servletPath.length();
                if (requestURI.length() >= prefixLength) {
                    return requestURI.substring(prefixLength);
                }
            }
        }
        return null;
    }

    /**
     * Gets the push URL as a URL relative to the request URI.
     *
     * @param vaadinSession
     *            the session
     * @param vaadinRequest
     *            the request
     * @return the relative push URL
     */
    public static String getPushURL(VaadinSession vaadinSession,
            VaadinRequest vaadinRequest) {
        String pushServletMapping = determinePushServletMapping(vaadinSession);

        String pushURL = pushServletMapping + Constants.PUSH_MAPPING;

        String contextPath = vaadinRequest.getService()
                .getContextRootRelativePath(vaadinRequest);

        if (contextPath.endsWith("/") && pushURL.startsWith("/")) {
            pushURL = pushURL.substring(1);
        }
        return contextPath + pushURL;
    }

    public static String determinePushServletMapping(
            VaadinSession vaadinSession) {
        String pushServletMapping = getCleanedPushServletMapping(
                vaadinSession.getConfiguration().getPushServletMapping());
        // If no explicit pushServletMapping is defined, check for potential
        // multiple servlet mappings
        if (pushServletMapping == null
                && vaadinSession.getService() instanceof VaadinServletService) {
            Optional<ServletRegistration> servletRegistration = getServletRegistration(
                    ((VaadinServletService) vaadinSession.getService())
                            .getServlet());
            if (servletRegistration.isPresent()) {
                pushServletMapping = findFirstUrlMapping(
                        servletRegistration.get());
            }
        }
        return pushServletMapping;
    }

    /**
     * Cleans up the given push servlet mapping value for proper use.
     * Effectively makes sure it starts and ends with a '/', and removes
     * possible '/*' at the end.
     *
     * @param pushServletMapping
     *            Original pushServletMapping value
     * @return cleaned-up value, or null if the original value is blank.
     * @since 23.3.5
     */
    public static String getCleanedPushServletMapping(
            String pushServletMapping) {
        if (pushServletMapping == null || pushServletMapping.trim().isEmpty()) {
            return null;
        } else {
            if (!pushServletMapping.startsWith("/")) {
                pushServletMapping = "/" + pushServletMapping;
            }
            if (pushServletMapping.endsWith("/*")) {
                pushServletMapping = pushServletMapping.replace("/*", "/");
            }
            if (!pushServletMapping.endsWith("/")) {
                pushServletMapping += "/";
            }
            return pushServletMapping;
        }
    }

    /**
     * Returns a {@link ServletRegistration} for the given
     * {@link ServletConfig}, if available.
     *
     * @param servletConfig
     *            {@link ServletConfig} to find the registration for.
     * @return an optional {@link ServletRegistration}, or an empty optional if
     *         a registration is not available.
     * @since 23.3.5
     */
    public static Optional<ServletRegistration> getServletRegistration(
            ServletConfig servletConfig) {
        String name = servletConfig.getServletName();
        if (name != null) {
            Map<String, ? extends ServletRegistration> regs = servletConfig
                    .getServletContext().getServletRegistrations();
            if (regs != null) {
                return Optional.ofNullable(servletConfig.getServletContext()
                        .getServletRegistrations().get(name));
            }
        }
        return Optional.empty();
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
            LoggerFactory.getLogger(BootstrapHandlerHelper.class).debug(
                    "Could not determine whether {} is a Vaadin servlet, "
                            + "assuming it is not",
                    servletRegistration.getName(), e);
            return false;
        }
    }

    /**
     * Returns the first of sorted URL mappings of the given
     * {@link ServletRegistration}, ignoring '/VAADIN/*' and '/vaadinServlet/*'
     * mapping.
     *
     * @param registration
     *            {@link ServletRegistration} from which to look up the
     *            mappings.
     * @return first URL mapping, ignoring '/VAADIN/*' and '/vaadinServlet/*'
     * @since 23.3.5
     */
    public static String findFirstUrlMapping(ServletRegistration registration) {
        String firstMapping = registration.getMappings().stream()
                .filter(mapping -> !mapping.equals("/VAADIN/*")
                        && !mapping.equals("/vaadinServlet/*"))
                .sorted().findFirst().orElse("/");
        return firstMapping.replace("/*", "/");
    }

    /**
     * Gets the path that the push WebSocket endpoint of the given servlet is
     * registered at.
     * <p>
     * The path is the push servlet mapping init parameter of the servlet, or
     * the first URL mapping of the servlet if the parameter is not set,
     * followed by {@link Constants#PUSH_MAPPING}.
     *
     * @param servletConfig
     *            the configuration of the servlet
     * @return the path of the push WebSocket endpoint, or {@code null} if the
     *         servlet has neither the init parameter nor a registration to read
     *         the URL mapping from
     * @since 25.4
     */
    public static String getPushEndpointPath(ServletConfig servletConfig) {
        String pushServletMapping = getCleanedPushServletMapping(
                servletConfig.getInitParameter(
                        InitParameters.SERVLET_PARAMETER_PUSH_SERVLET_MAPPING));
        if (pushServletMapping == null) {
            pushServletMapping = getServletRegistration(servletConfig)
                    .map(BootstrapHandlerHelper::findFirstUrlMapping)
                    .orElse(null);
        }
        if (pushServletMapping == null) {
            return null;
        }
        return pushServletMapping + Constants.PUSH_MAPPING;
    }
}
