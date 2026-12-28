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

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.socket.server.standard.ServerEndpointExporter;

import static org.assertj.core.api.Assertions.assertThat;

class SpringBootAutoConfigurationConditionalTest {

    @Test
    void customServletRegistrationBean() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations
                        .of(SpringBootAutoConfiguration.class))
                .withUserConfiguration(
                        ServletRegistrationBeanConfiguration.class)
                .run(context -> assertThat(context)
                        .getBean(ServletRegistrationBean.class).isInstanceOf(
                                ServletRegistrationBeanConfiguration.MockServletRegistrationBean.class));
    }

    @Test
    void websocketEndpointExporter_onlyWithSpringWebsocket() {
        WebApplicationContextRunner runner = new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations
                        .of(SpringBootAutoConfiguration.class));
        runner.run(context -> assertThat(context)
                .hasSingleBean(VaadinWebsocketEndpointExporter.class)
                .doesNotHaveBean(
                        SpringBootAutoConfiguration.MissingWebsocketConfiguration.class));
        runner.withClassLoader(
                new FilteredClassLoader(ServerEndpointExporter.class))
                .run(context -> assertThat(context).hasNotFailed()
                        .doesNotHaveBean(ServerEndpointExporter.class)
                        .hasSingleBean(
                                SpringBootAutoConfiguration.MissingWebsocketConfiguration.class));
    }

    @Test
    void componentScanWithoutSpringBoot_doesNotFindWebsocketConfigurations() {
        // Spring Boot is missing at runtime in a plain Spring application, so
        // its condition annotations are not visible to the scan
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(
                true);
        scanner.setResourceLoader(new DefaultResourceLoader(
                new FilteredClassLoader("org.springframework.boot")));

        Set<BeanDefinition> candidates = scanner
                .findCandidateComponents("com.vaadin.flow.spring");

        assertThat(candidates).extracting(BeanDefinition::getBeanClassName)
                .contains(ServletRegistrationBeanConfiguration.class.getName())
                .doesNotContain(
                        SpringBootAutoConfiguration.WebsocketConfiguration.class
                                .getName(),
                        SpringBootAutoConfiguration.MissingWebsocketConfiguration.class
                                .getName());
    }

    @Configuration(proxyBeanMethods = false)
    public static class ServletRegistrationBeanConfiguration {

        @Bean
        public ServletRegistrationBean<SpringServlet> servletRegistrationBean(
                final WebApplicationContext webApplicationContext) {
            return new MockServletRegistrationBean(webApplicationContext);
        }

        public static class MockServletRegistrationBean
                extends ServletRegistrationBean<SpringServlet> {

            public MockServletRegistrationBean(
                    final WebApplicationContext webApplicationContext) {
                super(new SpringServlet(webApplicationContext, false));
            }
        }

    }
}
