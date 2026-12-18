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
                systemPropertyBaseClass,
                createInitParameters(systemPropertyBaseClass, vaadinConfig));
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

        Map<String, String> buildValues = readBuildInfo(initParameters);
        if (buildValues == null) {
            buildValues = getApplicationBuildValues(
                    vaadinConfig.getVaadinContext());
        }
        Map<String, String> servletBuildValues = buildValues;
        initParameters.putAll(BuildTimeProperties.check(buildValues,
                name -> getServletRuntimeValue(systemPropertyBaseClass,
                        vaadinConfig, name,
                        servletBuildValues.containsKey(name))));
        return initParameters;
    }

    /**
     * Reads the build info file that the servlet parameters point to, and adds
     * its parameters that the servlet parameters do not set.
     *
     * @return the build values of the properties that the runtime must not
     *         change, or {@code null} if the servlet parameters point to no
     *         build info file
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
        return BuildTimeProperties.getBuildValues(properties).values();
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
        // System properties win over servlet parameters, as for other
        // parameters
        String value = PropertyDeploymentConfiguration
                .getPackagePrefixedSystemProperty(systemPropertyBaseClass,
                        name);
        if (value == null && !hasBuildValue) {
            // With a build value, the application configuration has already
            // checked and reported this system property
            value = System.getProperty(Constants.VAADIN_PREFIX + name);
        }
        if (value == null) {
            value = vaadinConfig.getConfigParameter(name);
        }
        if (value == null) {
            value = vaadinConfig
                    .getConfigParameter(name.toLowerCase(Locale.ENGLISH));
        }
        return value;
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
