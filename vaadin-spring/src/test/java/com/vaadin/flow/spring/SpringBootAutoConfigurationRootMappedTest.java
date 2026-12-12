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

import jakarta.servlet.Servlet;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRegistration;

import java.util.Set;

import org.atmosphere.cpr.ApplicationConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.core.env.Environment;

import com.vaadin.flow.server.Constants;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = SpringBootAutoConfiguration.class)
// @ContextConfiguration(SpringBootAutoConfiguration.class)
class SpringBootAutoConfigurationRootMappedTest {

    // private SpringBootAutoConfiguration autoConfiguration;
    @Autowired
    private ServletRegistrationBean<SpringServlet> servletRegistrationBean;
    @Autowired
    private Environment environment;

    @Test
    void urlMappingPassedToAtmosphere() {
        assertTrue(RootMappedCondition
                .isRootMapping(RootMappedCondition.getUrlMapping(environment)));
        assertEquals(Set.of(VaadinServletConfiguration.VAADIN_SERVLET_MAPPING),
                servletRegistrationBean.getUrlMappings());
        assertEquals("/" + Constants.PUSH_MAPPING,
                servletRegistrationBean.getInitParameters()
                        .get(ApplicationConfig.JSR356_MAPPING_PATH));
    }

    @Test
    void loadOnStartupDisabled_rootMappedServletStillLoadedOnStartup()
            throws ServletException {
        VaadinConfigurationProperties properties = new VaadinConfigurationProperties();
        properties.setLoadOnStartup(false);
        ServletRegistrationBean<SpringServlet> registration = SpringBootAutoConfiguration
                .configureServletRegistrationBean(mock(ObjectProvider.class),
                        properties, mock(SpringServlet.class));
        ServletContext servletContext = mock(ServletContext.class);
        ServletRegistration.Dynamic dynamic = mock(
                ServletRegistration.Dynamic.class);
        when(servletContext.addServlet(anyString(), any(Servlet.class)))
                .thenReturn(dynamic);

        registration.onStartup(servletContext);

        verify(dynamic).setLoadOnStartup(1);
    }
}
