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
package com.vaadin.flow.server;

import java.io.Serializable;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.server.BuildTimeProperties.BuildValues;
import com.vaadin.flow.server.startup.AbstractConfigurationFactory;
import com.vaadin.flow.server.startup.ApplicationConfiguration;

/**
 * Creates {@link DeploymentConfiguration} filled with all parameters specified
 * by the framework users.
 *
 * @since 1.2
 */
public class DeploymentConfigurationFactory extends AbstractConfigurationFactory
        implements Serializable {

    /**
     * Creates a {@link DeploymentConfiguration} instance that is filled with
     * all parameters, specified for the current app.
     *
     * @param systemPropertyBaseClass
     *            the class to look for properties defined with annotations
     * @param vaadinConfig
     *            the config to get the rest of the properties from
     * @return {@link DeploymentConfiguration} instance
     * @since 2.2
     */
    public DeploymentConfiguration createDeploymentConfiguration(
            Class<?> systemPropertyBaseClass, VaadinConfig vaadinConfig) {
        return new DefaultDeploymentConfiguration(
                ApplicationConfiguration.get(vaadinConfig.getVaadinContext()),
                systemPropertyBaseClass,
                createInitParameters(systemPropertyBaseClass, vaadinConfig));
    }

    /**
     * Creates a {@link DeploymentConfiguration} instance that has all
     * parameters, specified for the current app without doing checks so
     * property states and only returns default.
     * <p>
     * A runtime value of a property that the build decides, such as
     * {@code productionMode}, is not reported here. It is reported when the
     * servlet creates its own configuration.
     *
     * @param systemPropertyBaseClass
     *            the class to look for properties defined with annotations
     * @param vaadinConfig
     *            the config to get the rest of the properties from
     * @return {@link DeploymentConfiguration} instance
     * @since 2.2
     */
    public DeploymentConfiguration createPropertyDeploymentConfiguration(
            Class<?> systemPropertyBaseClass, VaadinConfig vaadinConfig) {
        return new PropertyDeploymentConfiguration(
                ApplicationConfiguration.get(vaadinConfig.getVaadinContext()),
                systemPropertyBaseClass, createInitParameters(
                        systemPropertyBaseClass, vaadinConfig, false));
    }

    /**
     * Generate Property containing parameters for with all parameters contained
     * in current application.
     *
     * @param systemPropertyBaseClass
     *            the class to look for properties defined with annotations
     * @param vaadinConfig
     *            the config to get the rest of the properties from
     * @return {@link Properties} instance
     * @since 2.2
     */
    protected Properties createInitParameters(Class<?> systemPropertyBaseClass,
            VaadinConfig vaadinConfig) {
        return createInitParameters(systemPropertyBaseClass, vaadinConfig,
                true);
    }

    private Properties createInitParameters(Class<?> systemPropertyBaseClass,
            VaadinConfig vaadinConfig, boolean report) {
        Properties initParameters = new Properties();
        readUiFromEnclosingClass(systemPropertyBaseClass, initParameters);

        // Override with application config from web.xml
        for (final Enumeration<String> e = vaadinConfig
                .getConfigParameterNames(); e.hasMoreElements();) {
            final String name = e.nextElement();
            String value = vaadinConfig.getConfigParameter(name);
            if (value != null) {
                initParameters.setProperty(name, value);
            } else {
                LoggerFactory.getLogger(DeploymentConfigurationFactory.class)
                        .debug("Ignoring NULL init parameter {}", name);
            }
        }

        Map<String, String> buildInfo = readBuildInfo(initParameters);
        if (buildInfo == null) {
            buildInfo = getApplicationBuildValues(
                    vaadinConfig.getVaadinContext());
        }
        Map<String, String> servletBuildInfo = buildInfo;
        Function<String, @Nullable String> runtimeValues = name -> getServletRuntimeValue(
                systemPropertyBaseClass, vaadinConfig, name,
                servletBuildInfo.containsKey(name));
        Map<String, String> values = report
                ? BuildTimeProperties.check(buildInfo, runtimeValues)
                : BuildTimeProperties.resolve(buildInfo, runtimeValues);
        // Without a value of its own, the servlet uses the application value
        BuildTimeProperties.getNamesDecidedByBuild().forEach(name -> {
            initParameters.remove(name);
            initParameters.remove(name.toLowerCase(Locale.ENGLISH));
        });
        initParameters.putAll(values);
        return initParameters;
    }

    /**
     * Reads the build info file that the servlet parameters point to, and adds
     * its parameters that the servlet parameters do not set.
     *
     * @return the parameters read from the build info file, or {@code null} if
     *         the servlet parameters point to no build info file
     */
    private @Nullable Map<String, String> readBuildInfo(
            Properties initParameters) {
        String json = getTokenFileContent(initParameters::getProperty);
        if (json == null) {
            return null;
        }
        JsonNode buildInfo = JacksonUtils.readTree(json);
        Map<String, String> properties = getConfigParametersUsingTokenData(
                buildInfo);
        // only insert properties that haven't been defined
        for (Map.Entry<String, String> entry : properties.entrySet()) {
            if (!initParameters.containsKey(entry.getKey())) {
                initParameters.put(entry.getKey(), entry.getValue());
            }
        }
        return properties;
    }

    private static Map<String, String> getApplicationBuildValues(
            VaadinContext context) {
        // Creating the application configuration reads the build info file of
        // the application and stores its build values in the context. A
        // custom application configuration factory may not store them, and
        // then the servlet parameters are used without a check.
        ApplicationConfiguration.get(context);
        BuildValues buildValues = context.getAttribute(BuildValues.class);
        return buildValues == null ? Map.of() : buildValues.values();
    }

    private static @Nullable String getServletRuntimeValue(
            Class<?> systemPropertyBaseClass, VaadinConfig vaadinConfig,
            String name, boolean hasBuildValue) {
        String packageProperty = PropertyDeploymentConfiguration
                .getPackagePrefixedSystemProperty(systemPropertyBaseClass,
                        name);
        if (packageProperty == null && !hasBuildValue
                && System.getProperty(Constants.VAADIN_PREFIX + name) != null) {
            // The system property wins over servlet parameters. The
            // application configuration has read it already, or a Spring
            // property that wins over it, so the servlet uses the application
            // value.
            return null;
        }
        // The application configuration checks the vaadin.-prefixed system
        // property against the build value, so only the servlet's own values
        // are checked here
        return BuildTimeProperties.getRuntimeValue(packageProperty,
                vaadinConfig::getConfigParameter, name);
    }

    private static void readUiFromEnclosingClass(
            Class<?> systemPropertyBaseClass, Properties initParameters) {
        Class<?> enclosingClass = systemPropertyBaseClass.getEnclosingClass();

        if (enclosingClass != null
                && UI.class.isAssignableFrom(enclosingClass)) {
            initParameters.put(InitParameters.UI_PARAMETER,
                    enclosingClass.getName());
        }
    }

}
