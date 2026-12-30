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

import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.RuntimeParameterNames;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.startup.DefaultApplicationConfigurationFactory;

/**
 * Passes Spring application properties to the Vaadin application configuration.
 *
 * @author Vaadin Ltd
 *
 * @since 16.0
 */
public class SpringApplicationConfigurationFactory
        extends DefaultApplicationConfigurationFactory {

    /**
     * Creates the factory.
     */
    public SpringApplicationConfigurationFactory() {
        // Default constructor
    }

    @Override
    protected ApplicationConfigurationImpl doCreate(VaadinContext context,
            Map<String, String> properties) {
        Environment env = getEnvironment(context);
        // Collect any vaadin.XZY properties from application.properties
        for (String name : RuntimeParameterNames.getAll()) {
            String value = SpringUtil.getVaadinProperty(env, name);
            if (value != null) {
                properties.put(name, value);
            }
        }
        return super.doCreate(context, properties);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reads the {@code vaadin.}-prefixed system property first, then the
     * property from the Spring {@link Environment}, which also covers
     * environment variables and relaxed names such as
     * {@code vaadin.production-mode}, and then the context parameter.
     * 
     * @since 25.5
     */
    @Override
    protected @Nullable String getRuntimeValue(VaadinContext context,
            String name) {
        String value = System.getProperty(Constants.VAADIN_PREFIX + name);
        if (value == null) {
            value = SpringUtil.getVaadinProperty(getEnvironment(context), name);
        }
        return value != null ? value : super.getRuntimeValue(context, name);
    }

    private static Environment getEnvironment(VaadinContext context) {
        // The Spring context is set up before this factory runs
        ApplicationContext appContext = Objects.requireNonNull(
                SpringLookupInitializer.getApplicationContext(context),
                "The Spring application context is not available");
        return appContext.getBean(Environment.class);
    }
}
