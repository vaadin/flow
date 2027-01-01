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

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRegistration.Dynamic;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.atmosphere.cpr.ApplicationConfig;
import org.springframework.core.convert.ConversionFailedException;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;
import org.springframework.web.WebApplicationInitializer;
import org.springframework.web.context.ContextLoaderListener;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;

import com.vaadin.flow.server.Constants;

/**
 * Abstract Vaadin Spring MVC {@link WebApplicationInitializer}.
 * <p>
 * Extend this class in your Spring MVC application and provide your
 * configuration classes via the {@link #getConfigurationClasses()} method.
 * <p>
 * The Vaadin servlet is loaded when the application starts, so that the Spring
 * Security integration can find it before the first request. Set the
 * {@code vaadin.load-on-startup} property to {@code false} to load it on the
 * first request instead.
 *
 * @author Vaadin Ltd
 *
 * @since 10.0
 */
public abstract class VaadinMVCWebAppInitializer
        implements WebApplicationInitializer {

    /**
     * Creates the initializer.
     */
    public VaadinMVCWebAppInitializer() {
        // Default constructor
    }

    @Override
    public void onStartup(ServletContext servletContext)
            throws ServletException {
        AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(servletContext);
        registerConfiguration(context);
        servletContext.addListener(new ContextLoaderListener(context));
        context.refresh();
        Environment env = context.getBean(Environment.class);
        String mapping = RootMappedCondition.getUrlMapping(env);
        if (mapping == null) {
            mapping = "/*";
        }

        boolean rootMapping = RootMappedCondition.isRootMapping(mapping);
        boolean asyncSupported = isEnabled(env, "asyncSupported");
        Dynamic registration = servletContext.addServlet(
                ClassUtils.getShortNameAsProperty(SpringServlet.class),
                new SpringServlet(context, rootMapping));
        Map<String, String> initParameters = new HashMap<>();
        if (rootMapping) {
            Dynamic dispatcherRegistration = servletContext
                    .addServlet("dispatcher", new DispatcherServlet(context));
            dispatcherRegistration.addMapping("/*");
            // The Vaadin servlet runs within the dispatch of this servlet
            dispatcherRegistration.setAsyncSupported(asyncSupported);
            mapping = VaadinServletConfiguration.VAADIN_SERVLET_MAPPING;
        }
        registration.addMapping(mapping);

        String pushUrl = rootMapping ? "" : mapping.replace("/*", "");
        pushUrl += "/" + Constants.PUSH_MAPPING;

        initParameters.put(ApplicationConfig.JSR356_MAPPING_PATH, pushUrl);

        registration.setInitParameters(initParameters);

        registration.setAsyncSupported(asyncSupported);
        // Spring Security checks need the initialized servlet, also before
        // the first request reaches it
        registration.setLoadOnStartup(isEnabled(env, "loadOnStartup") ? 1 : -1);
    }

    /**
     * Reads a boolean Vaadin property with the same value conversion as Spring
     * Boot, so {@code TRUE}, {@code on} or {@code yes} also count as true. A
     * missing or empty value counts as true.
     *
     * @throws IllegalArgumentException
     *             if the value is not a boolean
     */
    private static boolean isEnabled(Environment env, String parameterName) {
        String value = SpringUtil.getVaadinProperty(env, parameterName);
        try {
            return !Boolean.FALSE.equals(DefaultConversionService
                    .getSharedInstance().convert(value, Boolean.class));
        } catch (ConversionFailedException e) {
            throw new IllegalArgumentException(String.format(
                    "Invalid value '%s' for the property '%s', expected a boolean value such as 'true' or 'false'",
                    value,
                    SpringUtil.getVaadinPropertyName(env, parameterName)), e);
        }
    }

    static String makeContextRelative(String url) {
        // / -> context://
        // foo -> context://foo
        // /foo -> context://foo
        if (url.startsWith("/")) {
            url = url.substring(1);
        }
        return "context://" + url;
    }

    /**
     * Registers application configuration classes.
     * <p>
     * Uses developer defined configuration classes via the
     * {@link #getConfigurationClasses()} method. Also register Vaadin
     * configuration from the add-on.
     * <p>
     * Override this method if you want to register configuration classes in a
     * totally different way or just provide implementation for
     * {@link #getConfigurationClasses()} method.
     *
     * @see #getConfigurationClasses()
     *
     * @param context
     *            web application context, not {@code null}
     */
    protected void registerConfiguration(
            AnnotationConfigWebApplicationContext context) {
        Stream<Class<? extends Object>> configs = Stream.concat(
                Stream.of(VaadinScopesConfig.class,
                        VaadinServletConfiguration.class,
                        VaadinApplicationConfiguration.class),
                getConfigurationClasses().stream());
        context.register(configs.toArray(Class<?>[]::new));
    }

    /**
     * Gets the application configuration classes.
     *
     * @return a collection of configuration classes
     */
    protected abstract Collection<Class<?>> getConfigurationClasses();

}
