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

import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRegistration;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.Closeable;
import java.io.IOException;
import java.util.List;
import java.util.Properties;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.PropertyDeploymentConfiguration;
import com.vaadin.flow.server.RuntimeParameterNames;
import com.vaadin.flow.server.ServiceException;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletService;

/**
 * Spring application context aware Vaadin servlet implementation.
 * <p>
 * This class is not intended to be used directly. It's instantiated
 * automatically by the Spring add-on:
 * <ul>
 * <li>Spring boot does this via {@link SpringBootAutoConfiguration}.
 * <li>In case of using Spring MVC just extends
 * {@link VaadinMVCWebAppInitializer}.
 * </ul>
 *
 * @author Vaadin Ltd
 *
 * @since 10.0
 */
public class SpringServlet extends VaadinServlet {

    /**
     * Property names that are read from the application.properties file
     *
     * @since 12.0.2
     * @deprecated not meant for application code; it will be removed. There is
     *             no public replacement; Vaadin reads these names itself. The
     *             list cannot be modified.
     */
    @Deprecated(since = "25.5", forRemoval = true)
    protected static final List<String> PROPERTY_NAMES = RuntimeParameterNames
            .getAll();

    /** The application context the servlet and its service are wired to. */
    private final ApplicationContext context;

    /** Whether the servlet is mapped to the context root. */
    private final boolean rootMapping;

    /**
     * Creates a new Vaadin servlet instance with the application
     * {@code context} provided.
     * <p>
     * Use {@code true} as a value for {@code rootMapping} if your servlet is
     * mapped to the root ({@code "/*"}). In the case of root mapping a
     * {@link RootMappedCondition} is checked and
     * {@link VaadinServletConfiguration} is applied conditionally. The servlet
     * is then registered at another path. Spring MVC passes it every request
     * that no other Spring handler takes, so other Spring endpoints can
     * co-exist with it. This is not needed if you are using non-root mapping
     * since you are free to use a mapping which doesn't overlap with any
     * endpoint mapping. In this case use {@code false} for the
     * {@code rootMapping} parameter.
     *
     * @param context
     *            the Spring application context
     * @param rootMapping
     *            {@code true} if the servlet serves the context root through
     *            Spring MVC
     * @since 11.0
     */
    public SpringServlet(ApplicationContext context, boolean rootMapping) {
        this.context = context;
        this.rootMapping = rootMapping;
    }

    @Override
    public void init(ServletConfig servletConfig) throws ServletException {
        super.init(servletConfig);
        if (rootMapping && isMappedForSpringMvc()) {
            SpringServletController.register(this);
        }
    }

    /**
     * Checks whether this servlet has the registration that root mapping sets
     * up for Spring MVC. A servlet created with {@code rootMapping} but mapped
     * by the application itself, for example to {@code /*} next to a
     * {@code DispatcherServlet} for {@code /api/*}, must not receive the
     * requests that Spring MVC handlers leave unhandled.
     * <p>
     * This is tracked apart from the servlet that {@code VaadinServlet} stores
     * on init, which is the first Vaadin servlet initialized and need not be
     * the root mapped one.
     */
    private boolean isMappedForSpringMvc() {
        ServletRegistration registration = getServletContext()
                .getServletRegistration(getServletName());
        return registration != null && registration.getMappings()
                .contains(VaadinServletConfiguration.VAADIN_SERVLET_MAPPING);
    }

    @Override
    public void destroy() {
        if (rootMapping) {
            SpringServletController.unregister(this);
        }
        super.destroy();
    }

    @Override
    protected void service(HttpServletRequest request,
            HttpServletResponse response) throws ServletException, IOException {
        super.service(wrapRequest(request), response);
        closeResponseAfterForward(request, response);
    }

    /**
     * Closes the response at the end of a forward through the response the
     * servlet was given, as the container ends the response once the forward
     * returns anyway. Wrappers of filters earlier in the chain, such as the one
     * Spring Security writes its headers with, only see the response being
     * committed when it happens through them. Tomcat 11 by default
     * ({@code suspendWrappedResponseAfterForward}) ends a forwarded response on
     * the innermost response, past those wrappers, so their headers would be
     * dropped. Spring MVC forwards to a root mapped servlet until the container
     * has initialized it. Does nothing for a request that was not forwarded or
     * that started asynchronous processing.
     *
     * @param request
     *            the request the servlet handled
     * @param response
     *            the response the servlet was given
     */
    static void closeResponseAfterForward(HttpServletRequest request,
            HttpServletResponse response) {
        if (request.getDispatcherType() != DispatcherType.FORWARD
                || request.isAsyncStarted()) {
            return;
        }
        Closeable output;
        try {
            output = response.getOutputStream();
        } catch (IllegalStateException e) {
            getLogger().trace(
                    "The forwarded response was written through the writer", e);
            try {
                output = response.getWriter();
            } catch (IOException | IllegalStateException writerException) {
                logIgnoredCloseFailure(writerException);
                return;
            }
        } catch (IOException e) {
            logIgnoredCloseFailure(e);
            return;
        }
        try {
            output.close();
        } catch (IOException | IllegalStateException e) {
            logIgnoredCloseFailure(e);
        }
    }

    private static void logIgnoredCloseFailure(Exception e) {
        // The container ignores a failed close too, typically a client that
        // went away
        getLogger().debug("Unable to close the forwarded response", e);
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(SpringServlet.class);
    }

    @Override
    protected VaadinServletService createServletService(
            DeploymentConfiguration deploymentConfiguration)
            throws ServiceException {
        SpringVaadinServletService service = new SpringVaadinServletService(
                this, deploymentConfiguration, context);
        service.init();
        return service;
    }

    @Override
    protected DeploymentConfiguration createDeploymentConfiguration(
            Properties initParameters) {
        Properties properties = config(initParameters);
        return super.createDeploymentConfiguration(properties);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reads the system properties first, then the {@code vaadin.}-prefixed
     * property from the Spring {@link Environment}, and then the servlet init
     * parameter.
     * 
     * @since 25.5
     */
    @Override
    protected @Nullable String getRuntimeValue(String name) {
        String value = PropertyDeploymentConfiguration
                .getSystemProperty(getClass(), name);
        if (value == null) {
            value = SpringUtil.getVaadinProperty(
                    context.getBean(Environment.class), name);
        }
        return value != null ? value : super.getRuntimeValue(name);
    }

    private HttpServletRequest wrapRequest(HttpServletRequest request) {
        if (rootMapping && request.getPathInfo() == null) {
            /*
             * The DispatcherServlet mapped to "/" reports the whole path as the
             * servlet path, see https://jira.spring.io/browse/SPR-17457
             */
            return new ForwardingRequestWrapper(request);
        }
        return request;
    }

    private Properties config(Properties initParameters) {
        Properties properties = new Properties();
        properties.putAll(initParameters);
        RuntimeParameterNames.getAll()
                .forEach(property -> setProperty(property, properties));
        return properties;
    }

    private void setProperty(String property, Properties properties) {
        Environment env = context.getBean(Environment.class);
        String value = SpringUtil.getVaadinProperty(env, property);
        if (value != null) {
            properties.put(property, value);
        }
    }

}
