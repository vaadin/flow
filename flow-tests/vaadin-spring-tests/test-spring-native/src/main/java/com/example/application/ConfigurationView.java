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
package com.example.application;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.BuildTimeProperties;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.VaadinService;

/**
 * Shows which of the {@code vaadin.*} names set in
 * {@code application.properties} reached the Vaadin configuration.
 */
@Route("configuration")
public class ConfigurationView extends Div {

    public static final String RUNTIME_PARAMETER_ID = "runtime-parameter";
    public static final String BUILD_TIME_PROPERTY_ID = "build-time-property";

    public ConfigurationView() {
        DeploymentConfiguration configuration = VaadinService.getCurrent()
                .getDeploymentConfiguration();

        Div runtimeParameter = new Div("Runtime parameter: "
                + configuration.getStringProperty(
                        InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                        null));
        runtimeParameter.setId(RUNTIME_PARAMETER_ID);

        Div buildTimeProperty = new Div("Build-time property: "
                + configuration.getStringProperty(
                        BuildTimeProperties.COMMERCIAL_WITH_BANNER, null));
        buildTimeProperty.setId(BUILD_TIME_PROPERTY_ID);

        add(runtimeParameter, buildTimeProperty);
    }
}
