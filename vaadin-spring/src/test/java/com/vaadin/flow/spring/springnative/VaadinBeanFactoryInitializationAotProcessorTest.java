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
package com.vaadin.flow.spring.springnative;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.aot.generate.GenerationContext;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;
import org.springframework.asm.ClassWriter;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationCode;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.GenericBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import org.springframework.mock.env.MockEnvironment;
import org.vaadin.example.addon.AddonGreetingJs;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.copilot.example.CopilotGreetingJs;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.EventData;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.WebComponentExporter;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.component.page.JavaScriptResult;
import com.vaadin.flow.component.webcomponent.WebComponent;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.i18n.I18NProvider;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.ErrorParameter;
import com.vaadin.flow.router.HasErrorParameter;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.Layout;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteAlias;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.server.PWA;
import com.vaadin.flow.server.auth.MenuAccessControl;
import com.vaadin.flow.spring.VaadinServletContextInitializer;
import com.vaadin.flow.spring.io.FilterableResourceResolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class VaadinBeanFactoryInitializationAotProcessorTest {

    // ================== Route Detection & Bean Registration Tests

    @Test
    void processAheadOfTime_routeClass_beanDefinitionRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                TestRouteView.class);

        verify(registry).registerBeanDefinition(
                eq(TestRouteView.class.getName()), any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_routeAliasClass_beanDefinitionRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                TestRouteAliasView.class);

        verify(registry).registerBeanDefinition(
                eq(TestRouteAliasView.class.getName()),
                any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_layoutClass_beanDefinitionRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                TestLayoutView.class);

        verify(registry).registerBeanDefinition(
                eq(TestLayoutView.class.getName()), any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_routeWithLayout_layoutBeanAlsoRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                RouteWithLayout.class);

        verify(registry).registerBeanDefinition(
                eq(RouteWithLayout.class.getName()), any(BeanDefinition.class));
        verify(registry).registerBeanDefinition(
                eq(TestLayoutView.class.getName()), any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_routeWithRouteAliasLayout_layoutBeanAlsoRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                RouteAliasWithLayout.class);

        verify(registry).registerBeanDefinition(
                eq(RouteAliasWithLayout.class.getName()),
                any(BeanDefinition.class));
        verify(registry).registerBeanDefinition(
                eq(AnotherLayoutView.class.getName()),
                any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_multipleRouteAliasWithLayouts_allLayoutsRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                MultipleRouteAliasView.class);

        verify(registry).registerBeanDefinition(
                eq(MultipleRouteAliasView.class.getName()),
                any(BeanDefinition.class));
        verify(registry).registerBeanDefinition(
                eq(TestLayoutView.class.getName()), any(BeanDefinition.class));
        verify(registry).registerBeanDefinition(
                eq(AnotherLayoutView.class.getName()),
                any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_routeWithUILayout_uiLayoutNotRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                RouteWithUILayout.class);

        verify(registry).registerBeanDefinition(
                eq(RouteWithUILayout.class.getName()),
                any(BeanDefinition.class));
        // UI layout should NOT be registered as a bean
        verify(registry, never()).registerBeanDefinition(eq(UI.class.getName()),
                any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_routeWithRouterLayoutDefault_routerLayoutNotRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                RouteWithDefaultLayout.class);

        verify(registry).registerBeanDefinition(
                eq(RouteWithDefaultLayout.class.getName()),
                any(BeanDefinition.class));
        // RouterLayout.class (default) should NOT be registered as a bean
        verify(registry, never()).registerBeanDefinition(
                eq(RouterLayout.class.getName()), any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_alreadyRegisteredBean_notReRegistered() {
        ConfigurableListableBeanFactory beanFactory = mock(
                ConfigurableListableBeanFactory.class,
                withSettings().extraInterfaces(BeanDefinitionRegistry.class));
        BeanDefinitionRegistry registry = (BeanDefinitionRegistry) beanFactory;

        try (var mockedStatic = mockStatic(AutoConfigurationPackages.class)) {
            mockedStatic.when(() -> AutoConfigurationPackages.get(beanFactory))
                    .thenReturn(List.of(getClass().getPackageName()));

            when(beanFactory.getBeanClassLoader())
                    .thenReturn(getClass().getClassLoader());
            // Simulate TestRouteView already registered
            when(beanFactory.getBeanDefinitionNames())
                    .thenReturn(new String[] { "existingBean" });
            GenericBeanDefinition existingDef = new GenericBeanDefinition();
            existingDef.setBeanClassName(TestRouteView.class.getName());
            when(beanFactory.getBeanDefinition("existingBean"))
                    .thenReturn(existingDef);
            when(registry.containsBeanDefinition(
                    VaadinBeanFactoryInitializationAotProcessor.Marker.class
                            .getName()))
                    .thenReturn(false);

            VaadinBeanFactoryInitializationAotProcessor processor = createProcessor(
                    TestRouteView.class);
            processor.processAheadOfTime(beanFactory);

            verify(registry, never()).registerBeanDefinition(
                    eq(TestRouteView.class.getName()),
                    any(BeanDefinition.class));
        }
    }

    @Test
    void processAheadOfTime_markerBean_registeredForIdempotency() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                TestRouteView.class);

        verify(registry).registerBeanDefinition(
                eq(VaadinBeanFactoryInitializationAotProcessor.Marker.class
                        .getName()),
                any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_routesAlreadyProcessed_skipsProcessing() {
        ConfigurableListableBeanFactory beanFactory = mock(
                ConfigurableListableBeanFactory.class,
                withSettings().extraInterfaces(BeanDefinitionRegistry.class));
        BeanDefinitionRegistry registry = (BeanDefinitionRegistry) beanFactory;

        try (var mockedStatic = mockStatic(AutoConfigurationPackages.class)) {
            mockedStatic.when(() -> AutoConfigurationPackages.get(beanFactory))
                    .thenReturn(List.of(getClass().getPackageName()));

            when(beanFactory.getBeanClassLoader())
                    .thenReturn(getClass().getClassLoader());
            when(beanFactory.getBeanDefinitionNames())
                    .thenReturn(new String[0]);
            // Marker already exists - routes were already processed
            when(registry.containsBeanDefinition(
                    VaadinBeanFactoryInitializationAotProcessor.Marker.class
                            .getName()))
                    .thenReturn(true);

            VaadinBeanFactoryInitializationAotProcessor processor = createProcessor(
                    TestRouteView.class);
            processor.processAheadOfTime(beanFactory);

            // Should not register anything since marker exists
            verify(registry, never()).registerBeanDefinition(
                    eq(TestRouteView.class.getName()),
                    any(BeanDefinition.class));
        }
    }

    @Test
    void processAheadOfTime_beanDefinitionIsPrototypeScoped() {
        ConfigurableListableBeanFactory beanFactory = mock(
                ConfigurableListableBeanFactory.class,
                withSettings().extraInterfaces(BeanDefinitionRegistry.class));
        BeanDefinitionRegistry registry = (BeanDefinitionRegistry) beanFactory;

        try (var mockedStatic = mockStatic(AutoConfigurationPackages.class)) {
            mockedStatic.when(() -> AutoConfigurationPackages.get(beanFactory))
                    .thenReturn(List.of(getClass().getPackageName()));

            when(beanFactory.getBeanClassLoader())
                    .thenReturn(getClass().getClassLoader());
            when(beanFactory.getBeanDefinitionNames())
                    .thenReturn(new String[0]);
            when(registry.containsBeanDefinition(any())).thenReturn(false);

            VaadinBeanFactoryInitializationAotProcessor processor = createProcessor(
                    TestRouteView.class);
            processor.processAheadOfTime(beanFactory);

            ArgumentCaptor<BeanDefinition> captor = ArgumentCaptor
                    .forClass(BeanDefinition.class);
            verify(registry).registerBeanDefinition(
                    eq(TestRouteView.class.getName()), captor.capture());
            assertThat(captor.getValue().getScope())
                    .as("Bean definition should be prototype scoped")
                    .isEqualTo("prototype");
        }
    }

    // ================== Runtime Hints Tests ==================

    @Test
    void processAheadOfTime_routeClass_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHints(TestRouteView.class);

        assertThat(
                RuntimeHintsPredicates.reflection().onType(TestRouteView.class))
                .as("Route class should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_componentSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestComponentSubtype.class, Component.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestComponentSubtype.class))
                .as("Component subtype should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_routerLayoutSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestLayoutView.class, RouterLayout.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestLayoutView.class))
                .as("RouterLayout subtype should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_hasErrorParameterSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestErrorParameterView.class, HasErrorParameter.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestErrorParameterView.class))
                .as("HasErrorParameter subtype should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_hasErrorParameterSubtype_exceptionTypeReflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestCustomExceptionView.class, HasErrorParameter.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestCustomException.class))
                .as("Exception type from HasErrorParameter generic parameter should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_hasErrorParameterSubtype_resourceHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestErrorParameterView.class, HasErrorParameter.class);

        assertThat(RuntimeHintsPredicates.resource()
                .forResource(toClassResourcePath(TestErrorParameterView.class)))
                .as("HasErrorParameter subtype should be registered as resource")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_hasErrorParameterSubtype_exceptionTypeResourceHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestCustomExceptionView.class, HasErrorParameter.class);

        assertThat(RuntimeHintsPredicates.resource()
                .forResource(toClassResourcePath(TestCustomException.class)))
                .as("Exception type from HasErrorParameter generic parameter should be registered as resource")
                .accepts(hints);
    }

    private static String toClassResourcePath(Class<?> clazz) {
        return clazz.getName().replace('.', '/') + ".class";
    }

    @Test
    void processAheadOfTime_componentEventSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestComponentEvent.class, ComponentEvent.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestComponentEvent.class))
                .as("ComponentEvent subtype should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_componentEventWithBeanEventData_beanTypesRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestBeanDataEvent.class, ComponentEvent.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestEventDataBean.class))
                .as("@EventData bean type should be registered for reflection")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestNestedEventDataBean.class))
                .as("Type of an @EventData bean property should be registered for reflection")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestEventDataArrayItem.class))
                .as("Component type of an @EventData array should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_classInAllowedPackage_reflectionHintRegistered() {
        String allowedPackage = "org.example.addon";
        VaadinBeanFactoryInitializationAotProcessor processor = new StubProcessor() {
            @Override
            Collection<Class<?>> getSubtypesOf(String basePackage,
                    Class<?> parentType) {
                if (basePackage.equals(allowedPackage)
                        && parentType == ComponentEvent.class) {
                    return List.of(TestComponentEvent.class);
                }
                return List.of();
            }
        };
        MockEnvironment environment = new MockEnvironment()
                .withProperty("vaadin.allowed-packages", allowedPackage);

        RuntimeHints hints = processAotForHints(processor, environment);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestComponentEvent.class))
                .as("ComponentEvent subtype in an allowed package should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void getEventDataTypes_skipsTypesNotDecodedThroughReflection() {
        assertThat(VaadinBeanFactoryInitializationAotProcessor
                .getEventDataTypes(TestBeanDataEvent.class))
                .containsExactlyInAnyOrder(TestEventDataBean.class,
                        TestEventDataArrayItem.class);
    }

    @Test
    void processAheadOfTime_hasUrlParameterSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestUrlParameterView.class, HasUrlParameter.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestUrlParameterView.class))
                .as("HasUrlParameter subtype should be registered for reflection")
                .accepts(hints);
    }

    // ================== AppShellConfigurator & PWA Tests ==================

    @Test
    void processAheadOfTime_appShellConfigurator_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(TestAppShell.class,
                AppShellConfigurator.class);

        assertThat(
                RuntimeHintsPredicates.reflection().onType(TestAppShell.class))
                .as("AppShellConfigurator should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_appShellWithPWA_jniHintsRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestAppShellWithPWA.class, AppShellConfigurator.class);

        assertThat(hints.jni().typeHints())
                .as("Should register JNI hints when PWA annotation is present")
                .isNotEmpty();
    }

    @Test
    void processAheadOfTime_appShellWithoutPWA_noJniHints() {
        RuntimeHints hints = processAotForHintsWithSubtypes(TestAppShell.class,
                AppShellConfigurator.class);

        assertThat(hints.jni().typeHints()).as(
                "Should not register JNI hints when PWA annotation is not present")
                .isEmpty();
    }

    // ================== Edge Cases ==================

    @Test
    void processAheadOfTime_nonBeanDefinitionRegistry_stillReturnsContribution() {
        ConfigurableListableBeanFactory beanFactory = mock(
                ConfigurableListableBeanFactory.class);
        // Note: NOT adding BeanDefinitionRegistry interface

        try (var mockedStatic = mockStatic(AutoConfigurationPackages.class)) {
            mockedStatic.when(() -> AutoConfigurationPackages.get(beanFactory))
                    .thenReturn(List.of(getClass().getPackageName()));

            when(beanFactory.getBeanClassLoader())
                    .thenReturn(getClass().getClassLoader());

            VaadinBeanFactoryInitializationAotProcessor processor = createProcessor(
                    TestRouteView.class);
            BeanFactoryInitializationAotContribution contribution = processor
                    .processAheadOfTime(beanFactory);

            // Should still return contribution for hints even if bean
            // registration fails
            assertThat(contribution).as(
                    "Should return contribution even when bean factory is not a registry")
                    .isNotNull();
        }
    }

    @Test
    void processAheadOfTime_multipleRoutes_allRegistered() {
        BeanDefinitionRegistry registry = processAotForBeanRegistration(
                TestRouteView.class, TestRouteAliasView.class,
                TestLayoutView.class);

        verify(registry).registerBeanDefinition(
                eq(TestRouteView.class.getName()), any(BeanDefinition.class));
        verify(registry).registerBeanDefinition(
                eq(TestRouteAliasView.class.getName()),
                any(BeanDefinition.class));
        verify(registry).registerBeanDefinition(
                eq(TestLayoutView.class.getName()), any(BeanDefinition.class));
    }

    @Test
    void processAheadOfTime_multipleRoutes_allHintsRegistered() {
        RuntimeHints hints = processAotForHints(TestRouteView.class,
                TestRouteAliasView.class, TestLayoutView.class);

        assertThat(
                RuntimeHintsPredicates.reflection().onType(TestRouteView.class))
                .as("First route class should be registered for reflection")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestRouteAliasView.class))
                .as("Second route class should be registered for reflection")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestLayoutView.class))
                .as("Layout class should be registered for reflection")
                .accepts(hints);
    }

    // ================== Direct Scanning Tests ==================

    @Test
    void getRouteTypesFor_findsRouteAnnotatedClasses() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> routes = processor
                .getRouteTypesFor(getClass().getPackageName());

        assertThat(routes).as("Should find @Route annotated classes").contains(
                TestRouteView.class, RouteWithLayout.class,
                RouteWithUILayout.class, RouteWithDefaultLayout.class);
    }

    @Test
    void getRouteTypesFor_findsRouteAliasAnnotatedClasses() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> routes = processor
                .getRouteTypesFor(getClass().getPackageName());

        assertThat(routes).as("Should find @RouteAlias annotated classes")
                .contains(TestRouteAliasView.class, RouteAliasWithLayout.class,
                        MultipleRouteAliasView.class);
    }

    @Test
    void getRouteTypesFor_findsLayoutAnnotatedClasses() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> routes = processor
                .getRouteTypesFor(getClass().getPackageName());

        assertThat(routes).as("Should find @Layout annotated classes")
                .contains(TestLayoutView.class);
    }

    @Test
    void getSubtypesOf_findsComponentSubclasses() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> components = processor
                .getSubtypesOf(getClass().getPackageName(), Component.class);

        assertThat(components).as("Should find Component subclasses").contains(
                TestComponentSubtype.class, TestRouteView.class,
                TestLayoutView.class);
    }

    @Test
    void getSubtypesOf_findsRouterLayoutImplementations() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> layouts = processor
                .getSubtypesOf(getClass().getPackageName(), RouterLayout.class);

        assertThat(layouts).as("Should find RouterLayout implementations")
                .contains(TestLayoutView.class, AnotherLayoutView.class);
    }

    @Test
    void getSubtypesOf_findsHasErrorParameterImplementations() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> errorHandlers = processor.getSubtypesOf(
                getClass().getPackageName(), HasErrorParameter.class);

        assertThat(errorHandlers)
                .as("Should find HasErrorParameter implementations")
                .contains(TestErrorParameterView.class);
    }

    @Test
    void getExceptionTypeFromHasErrorParameter_extractsGenericType() {
        Set<Class<?>> exceptionTypes = VaadinBeanFactoryInitializationAotProcessor
                .getExceptionTypeFromHasErrorParameter(
                        TestCustomExceptionView.class);

        assertThat(exceptionTypes).as(
                "Should extract exception type from HasErrorParameter implementation")
                .containsExactly(TestCustomException.class);
    }

    @Test
    void getExceptionTypeFromHasErrorParameter_returnsEmptyForNonHasErrorParameter() {
        Set<Class<?>> exceptionTypes = VaadinBeanFactoryInitializationAotProcessor
                .getExceptionTypeFromHasErrorParameter(TestRouteView.class);

        assertThat(exceptionTypes)
                .as("Should return empty set for non-HasErrorParameter class")
                .isEmpty();
    }

    @Test
    void getSubtypesOf_findsHasUrlParameterImplementations() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> urlParamViews = processor.getSubtypesOf(
                getClass().getPackageName(), HasUrlParameter.class);

        assertThat(urlParamViews)
                .as("Should find HasUrlParameter implementations")
                .contains(TestUrlParameterView.class);
    }

    @Test
    void getSubtypesOf_findsComponentEventSubclasses() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> events = processor.getSubtypesOf(
                getClass().getPackageName(), ComponentEvent.class);

        assertThat(events).as("Should find ComponentEvent subclasses")
                .contains(TestComponentEvent.class);
    }

    @Test
    void getSubtypesOf_findsAppShellConfiguratorImplementations() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> appShells = processor.getSubtypesOf(
                getClass().getPackageName(), AppShellConfigurator.class);

        assertThat(appShells)
                .as("Should find AppShellConfigurator implementations")
                .contains(TestAppShell.class, TestAppShellWithPWA.class);
    }

    @Test
    void getSubtypesOf_excludesParentType() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> layouts = processor
                .getSubtypesOf(getClass().getPackageName(), RouterLayout.class);

        assertThat(layouts).as("Should not include the parent type itself")
                .isNotEmpty().doesNotContain(RouterLayout.class);
    }

    @Test
    void getSubtypesOf_findsWebComponentExporterSubclasses() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> exporters = processor.getSubtypesOf(
                getClass().getPackageName(), WebComponentExporter.class);

        assertThat(exporters).as("Should find WebComponentExporter subclasses")
                .contains(TestWebComponentExporter.class);
    }

    @Test
    void getSubtypesOf_findsI18NProviderImplementations() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> providers = processor
                .getSubtypesOf(getClass().getPackageName(), I18NProvider.class);

        assertThat(providers).as("Should find I18NProvider implementations")
                .contains(TestI18NProvider.class);
    }

    @Test
    void getSubtypesOf_findsMenuAccessControlImplementations() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> accessControls = processor.getSubtypesOf(
                getClass().getPackageName(), MenuAccessControl.class);

        assertThat(accessControls)
                .as("Should find MenuAccessControl implementations")
                .contains(TestMenuAccessControl.class);
    }

    @Test
    void processAheadOfTime_webComponentExporterSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestWebComponentExporter.class, WebComponentExporter.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestWebComponentExporter.class))
                .as("WebComponentExporter subtype should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_i18nProviderSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestI18NProvider.class, I18NProvider.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestI18NProvider.class))
                .as("I18NProvider subtype should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_menuAccessControlSubtype_reflectionHintRegistered() {
        RuntimeHints hints = processAotForHintsWithSubtypes(
                TestMenuAccessControl.class, MenuAccessControl.class);

        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestMenuAccessControl.class))
                .as("MenuAccessControl subtype should be registered for reflection")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_jsDefinition_jdkProxyAndReflectionHintsRegistered() {
        RuntimeHints hints = processAotForHints(
                createProcessorWithJsDefinitions(TestJsDefinition.class));

        assertThat(RuntimeHintsPredicates.proxies()
                .forInterfaces(TestJsDefinition.class))
                .as("JavaScript definition should be registered as a JDK proxy")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onMethodInvocation(TestJsDefinition.class, "addClass"))
                .as("JavaScript definition methods should be invokable through reflection")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onMethodInvocation(TestValueJs.class, "readValue"))
                .as("Inherited interface should be registered to resolve its generic return types")
                .accepts(hints);
        assertThat(
                RuntimeHintsPredicates.reflection().onType(TestJsValue.class))
                .as("Type bound to an inherited typed result should be registered for Jackson")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection().onType(TestJsItem.class))
                .as("Type argument of a typed result should be registered for Jackson")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestJsArrayItem.class))
                .as("Component type of an array result should be registered for Jackson")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection().onType(ObjectNode.class))
                .as("Jackson node types need no hints").rejects(hints);
    }

    @Test
    void processAheadOfTime_jsDefinition_returnedSnippetTypeRegistered() {
        RuntimeHints hints = processAotForHints(
                createProcessorWithJsDefinitions(TestSnippetJs.class));

        // Returned by an inherited method, so that is covered too
        assertThat(RuntimeHintsPredicates.proxies()
                .forInterfaces(TestItemTemplate.class))
                .as("Returned snippet type should be registered as a JDK proxy")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestItemTemplate.class))
                .as("Returned snippet type should be registered for reflection")
                .accepts(hints);
        // The check that a snippet type declares no methods sees the inherited
        // ones only if the interfaces it extends are registered too
        assertThat(RuntimeHintsPredicates.reflection()
                .onType(TestBaseTemplate.class))
                .as("Interfaces the snippet type extends should be registered for reflection")
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.proxies()
                .forInterfaces(TestBaseTemplate.class))
                .as("Only the returned snippet type should get a JDK proxy")
                .rejects(hints);
    }

    @Test
    void getJsDefinitionTypes_wholeClassPath_findsAddonDefinitions() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> definitions = processor.getJsDefinitionTypes("",
                VaadinServletContextInitializer.createClassPathScanLoader(
                        new DefaultResourceLoader(), new MockEnvironment()));

        assertThat(definitions).as(
                "Should find @JsDefinition annotated interfaces, also of add-ons outside the packages of the application")
                .contains(TestJsDefinition.class, TestSnippetJs.class,
                        AddonGreetingJs.class)
                .as("Should not find interfaces without the annotation")
                .doesNotContain(TestUnannotatedJs.class)
                .as("Should skip Vaadin packages that development mode never scans")
                .doesNotContain(CopilotGreetingJs.class);
    }

    @Test
    void getJsDefinitionTypes_vaadinPackagesWithoutFilter_findsDefinitionsInNeverScannedPackages() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> definitions = processor.getJsDefinitionTypes(
                "com.vaadin",
                new FilterableResourceResolver(new DefaultResourceLoader()));

        assertThat(definitions).as(
                "Should find definitions in Vaadin packages that development mode never scans")
                .contains(CopilotGreetingJs.class, TestJsDefinition.class);
    }

    @Test
    void getJsDefinitionTypes_wholeClassPathWithBlockedPackage_leavesBlockedDefinitionsOut() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();
        MockEnvironment environment = new MockEnvironment().withProperty(
                "vaadin.blocked-packages",
                AddonGreetingJs.class.getPackageName());

        Collection<Class<?>> definitions = processor.getJsDefinitionTypes("",
                VaadinServletContextInitializer.createClassPathScanLoader(
                        new DefaultResourceLoader(), environment));

        assertThat(definitions)
                .as("Should leave out definitions in blocked packages")
                .doesNotContain(AddonGreetingJs.class)
                .as("Should still find definitions in other packages")
                .contains(TestJsDefinition.class);
    }

    @Test
    void getJsDefinitionTypes_wholeClassPathWithAddonJar_findsDefinitionsInJarUnlessBlocked(
            @TempDir Path tempDir) throws IOException {
        Path jar = tempDir.resolve("greeting-addon.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jarOut = new JarOutputStream(out)) {
            jarOut.putNextEntry(
                    new JarEntry("org/example/jaraddon/JarGreetingJs.class"));
            jarOut.write(createJsDefinitionInterface(
                    "org/example/jaraddon/JarGreetingJs"));
            jarOut.closeEntry();
        }
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        try (URLClassLoader classLoader = new URLClassLoader(
                new URL[] { jar.toUri().toURL() },
                getClass().getClassLoader())) {
            Collection<Class<?>> definitions = processor.getJsDefinitionTypes(
                    "",
                    VaadinServletContextInitializer.createClassPathScanLoader(
                            new DefaultResourceLoader(classLoader),
                            new MockEnvironment()));
            Collection<Class<?>> withBlockedPackage = processor
                    .getJsDefinitionTypes("", VaadinServletContextInitializer
                            .createClassPathScanLoader(
                                    new DefaultResourceLoader(classLoader),
                                    new MockEnvironment().withProperty(
                                            "vaadin.blocked-packages",
                                            "org.example.jaraddon")));

            assertThat(definitions).extracting(Class::getName).as(
                    "Should find a definition of an add-on that is in a jar")
                    .contains("org.example.jaraddon.JarGreetingJs");
            assertThat(withBlockedPackage).extracting(Class::getName).as(
                    "Should leave out a definition in a jar when its package is blocked")
                    .doesNotContain("org.example.jaraddon.JarGreetingJs")
                    .as("Should still find definitions in other packages")
                    .contains(TestJsDefinition.class.getName());
        }
    }

    @Test
    void processAheadOfTime_noAllowedPackages_jsDefinitionsScannedInWholeClassPathAndVaadinPackages() {
        List<String> scannedPackages = new ArrayList<>();
        List<ResourceLoader> loaders = new ArrayList<>();
        VaadinBeanFactoryInitializationAotProcessor processor = new StubProcessor() {
            @Override
            Collection<Class<?>> getJsDefinitionTypes(String basePackage,
                    ResourceLoader resourceLoader) {
                scannedPackages.add(basePackage);
                loaders.add(resourceLoader);
                return List.of(TestJsDefinition.class);
            }
        };

        RuntimeHints hints = processAotForHints(processor);

        // The package of the application, which is this one, is inside
        // com.vaadin, so it is scanned as part of it
        assertThat(scannedPackages).as(
                "Should scan from the root of the class path, and the Vaadin packages without the development mode filter")
                .containsExactly("", "com.vaadin");
        assertThat(loaders.get(1)).as(
                "Vaadin packages should not use the development mode filter")
                .isInstanceOf(FilterableResourceResolver.class);
        assertThat(RuntimeHintsPredicates.proxies()
                .forInterfaces(TestJsDefinition.class))
                .as("A definition found by both scans should be registered")
                .accepts(hints);
    }

    @Test
    void processAheadOfTime_allowedPackages_jsDefinitionsScannedOnlyInThem() {
        String allowedPackage = "org.example.addon";
        List<String> scannedPackages = new ArrayList<>();
        VaadinBeanFactoryInitializationAotProcessor processor = new StubProcessor() {
            @Override
            Collection<Class<?>> getJsDefinitionTypes(String basePackage,
                    ResourceLoader resourceLoader) {
                scannedPackages.add(basePackage);
                return List.of();
            }
        };
        MockEnvironment environment = new MockEnvironment()
                .withProperty("vaadin.allowed-packages", allowedPackage);

        processAotForHints(processor, environment);

        // The package of the application, which is this one, is inside
        // com.vaadin, so it is scanned as part of it
        assertThat(scannedPackages).as(
                "Should scan the allowed packages besides the one of Vaadin, not the whole class path")
                .containsExactlyInAnyOrder("com.vaadin", allowedPackage);
    }

    @Test
    void getAnnotatedClasses_findsClassesWithSpecificAnnotation() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> routes = processor
                .getAnnotatedClasses(getClass().getPackageName(), Route.class);

        assertThat(routes).as("Should find classes annotated with @Route")
                .contains(TestRouteView.class, RouteWithLayout.class)
                .doesNotContain(TestAppShellWithPWA.class);
    }

    @Test
    void getAnnotatedClasses_findsClassesWithMultipleAnnotations() {
        VaadinBeanFactoryInitializationAotProcessor processor = new VaadinBeanFactoryInitializationAotProcessor();

        Collection<Class<?>> classes = processor.getAnnotatedClasses(
                getClass().getPackageName(), Route.class, RouteAlias.class);

        assertThat(classes)
                .as("Should find classes with either @Route or @RouteAlias")
                .contains(TestRouteView.class, TestRouteAliasView.class,
                        RouteWithLayout.class, RouteAliasWithLayout.class);
    }

    @Test
    void getAnnotatedClasses_classesThatFailToLoadOrInitialize_skippedOrNotInitialized(
            @TempDir Path classesDir) throws IOException {
        Path packageDir = Files
                .createDirectories(classesDir.resolve("org/example/addon"));
        Files.write(packageDir.resolve("MissingParentView.class"),
                createRouteClass("org/example/addon/MissingParentView",
                        "org/example/missing/Parent", false));
        Files.write(packageDir.resolve("FailingInitializerView.class"),
                createRouteClass("org/example/addon/FailingInitializerView",
                        "java/lang/Object", true));

        Thread thread = Thread.currentThread();
        ClassLoader originalClassLoader = thread.getContextClassLoader();
        try (URLClassLoader classLoader = new URLClassLoader(
                new URL[] { classesDir.toUri().toURL() },
                originalClassLoader)) {
            thread.setContextClassLoader(classLoader);

            Collection<Class<?>> routes = new VaadinBeanFactoryInitializationAotProcessor()
                    .getAnnotatedClasses("org.example.addon", Route.class);

            assertThat(routes).extracting(Class::getName).as(
                    "A class with a missing superclass should be skipped, and a class with a failing static initializer loaded without running it")
                    .containsExactly(
                            "org.example.addon.FailingInitializerView");
        } finally {
            thread.setContextClassLoader(originalClassLoader);
        }
    }

    // ================== Helper Methods ==================

    private static byte[] createRouteClass(String internalName,
            String superName, boolean failingStaticInitializer) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null,
                superName, null);
        writer.visitAnnotation(Type.getDescriptor(Route.class), true)
                .visitEnd();
        if (failingStaticInitializer) {
            MethodVisitor clinit = writer.visitMethod(Opcodes.ACC_STATIC,
                    "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW,
                    "java/lang/IllegalStateException");
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL,
                    "java/lang/IllegalStateException", "<init>", "()V", false);
            clinit.visitInsn(Opcodes.ATHROW);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] createJsDefinitionInterface(String internalName) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE
                        | Opcodes.ACC_ABSTRACT,
                internalName, null, "java/lang/Object",
                new String[] { Type.getInternalName(JsInvokers.class) });
        writer.visitAnnotation(Type.getDescriptor(JsDefinition.class), true)
                .visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /**
     * Processor that finds nothing, so that a case decides what a scan answers
     * by overriding the one method it is about.
     */
    private static class StubProcessor
            extends VaadinBeanFactoryInitializationAotProcessor {
        @Override
        Collection<Class<?>> getRouteTypesFor(String packageName) {
            return List.of();
        }

        @Override
        Collection<Class<?>> getSubtypesOf(String basePackage,
                Class<?> parentType) {
            return List.of();
        }

        @Override
        Collection<Class<?>> getAnnotatedClasses(String basePackage,
                Class<?>... annotations) {
            return List.of();
        }

        @Override
        Collection<Class<?>> getJsDefinitionTypes(String basePackage,
                ResourceLoader resourceLoader) {
            return List.of();
        }
    }

    private VaadinBeanFactoryInitializationAotProcessor createProcessor(
            Class<?>... routeClasses) {
        return new StubProcessor() {
            @Override
            Collection<Class<?>> getRouteTypesFor(String packageName) {
                return Arrays.asList(routeClasses);
            }

            @Override
            Collection<Class<?>> getSubtypesOf(String basePackage,
                    Class<?> parentType) {
                return Arrays.stream(routeClasses)
                        .filter(parentType::isAssignableFrom).toList();
            }
        };
    }

    private VaadinBeanFactoryInitializationAotProcessor createProcessorWithSubtypes(
            Class<?> subtypeClass, Class<?> parentType) {
        return new StubProcessor() {
            @Override
            Collection<Class<?>> getSubtypesOf(String basePackage,
                    Class<?> parentTypeParam) {
                if (parentType.equals(parentTypeParam)
                        || parentTypeParam.isAssignableFrom(subtypeClass)) {
                    return List.of(subtypeClass);
                }
                return List.of();
            }
        };
    }

    private VaadinBeanFactoryInitializationAotProcessor createProcessorWithJsDefinitions(
            Class<?>... definitionTypes) {
        return new StubProcessor() {
            @Override
            Collection<Class<?>> getJsDefinitionTypes(String basePackage,
                    ResourceLoader resourceLoader) {
                return Arrays.asList(definitionTypes);
            }
        };
    }

    private BeanDefinitionRegistry processAotForBeanRegistration(
            Class<?>... routeClasses) {
        ConfigurableListableBeanFactory beanFactory = mock(
                ConfigurableListableBeanFactory.class,
                withSettings().extraInterfaces(BeanDefinitionRegistry.class));
        BeanDefinitionRegistry registry = (BeanDefinitionRegistry) beanFactory;

        try (var mockedStatic = mockStatic(AutoConfigurationPackages.class)) {
            mockedStatic.when(() -> AutoConfigurationPackages.get(beanFactory))
                    .thenReturn(List.of(getClass().getPackageName()));

            when(beanFactory.getBeanClassLoader())
                    .thenReturn(getClass().getClassLoader());
            when(beanFactory.getBeanDefinitionNames())
                    .thenReturn(new String[0]);
            when(registry.containsBeanDefinition(any())).thenReturn(false);

            VaadinBeanFactoryInitializationAotProcessor processor = createProcessor(
                    routeClasses);
            processor.processAheadOfTime(beanFactory);
        }
        return registry;
    }

    private RuntimeHints processAotForHints(Class<?>... routeClasses) {
        return processAotForHints(createProcessor(routeClasses));
    }

    private RuntimeHints processAotForHintsWithSubtypes(Class<?> subtypeClass,
            Class<?> parentType) {
        return processAotForHints(
                createProcessorWithSubtypes(subtypeClass, parentType));
    }

    private RuntimeHints processAotForHints(
            VaadinBeanFactoryInitializationAotProcessor processor) {
        return processAotForHints(processor, new MockEnvironment());
    }

    private RuntimeHints processAotForHints(
            VaadinBeanFactoryInitializationAotProcessor processor,
            ConfigurableEnvironment environment) {
        ConfigurableListableBeanFactory beanFactory = mock(
                ConfigurableListableBeanFactory.class,
                withSettings().extraInterfaces(BeanDefinitionRegistry.class));
        BeanDefinitionRegistry registry = (BeanDefinitionRegistry) beanFactory;

        try (var mockedStatic = mockStatic(AutoConfigurationPackages.class)) {
            mockedStatic.when(() -> AutoConfigurationPackages.get(beanFactory))
                    .thenReturn(List.of(getClass().getPackageName()));

            when(beanFactory.getBeanClassLoader())
                    .thenReturn(getClass().getClassLoader());
            when(beanFactory.getBeanDefinitionNames())
                    .thenReturn(new String[0]);
            when(registry.containsBeanDefinition(any())).thenReturn(false);
            when(beanFactory.getBean(ConfigurableEnvironment.class))
                    .thenReturn(environment);

            BeanFactoryInitializationAotContribution contribution = processor
                    .processAheadOfTime(beanFactory);

            RuntimeHints hints = new RuntimeHints();
            if (contribution != null) {
                GenerationContext generationContext = mock(
                        GenerationContext.class);
                when(generationContext.getRuntimeHints()).thenReturn(hints);
                BeanFactoryInitializationCode code = mock(
                        BeanFactoryInitializationCode.class);
                contribution.applyTo(generationContext, code);
            }
            return hints;
        }
    }

    // ================== Test Data Classes ==================

    @Route("test")
    @Tag("div")
    public static class TestRouteView extends Component {
    }

    @Route("test")
    @RouteAlias("alias")
    @Tag("div")
    public static class TestRouteAliasView extends Component {
    }

    @Layout
    @Tag("div")
    public static class TestLayoutView extends Component
            implements RouterLayout {
    }

    @Tag("div")
    public static class AnotherLayoutView extends Component
            implements RouterLayout {
    }

    @Route(value = "with-layout", layout = TestLayoutView.class)
    @Tag("div")
    public static class RouteWithLayout extends Component {
    }

    @Route("test")
    @RouteAlias(value = "alias-with-layout", layout = AnotherLayoutView.class)
    @Tag("div")
    public static class RouteAliasWithLayout extends Component {
    }

    @Tag("div")
    public static class TestComponentSubtype extends Component {
    }

    @Tag("div")
    public static class TestErrorParameterView extends Component
            implements HasErrorParameter<Exception> {
        @Override
        public int setErrorParameter(BeforeEnterEvent event,
                ErrorParameter<Exception> parameter) {
            return 500;
        }
    }

    public static class TestCustomException extends Exception {
        public TestCustomException() {
        }

        public TestCustomException(String message) {
            super(message);
        }
    }

    @Tag("div")
    public static class TestCustomExceptionView extends Component
            implements HasErrorParameter<TestCustomException> {
        @Override
        public int setErrorParameter(BeforeEnterEvent event,
                ErrorParameter<TestCustomException> parameter) {
            return 400;
        }
    }

    @Tag("div")
    public static class TestUrlParameterView extends Component
            implements HasUrlParameter<String> {
        @Override
        public void setParameter(BeforeEvent event, String parameter) {
        }
    }

    public static class TestComponentEvent extends ComponentEvent<Component> {
        public TestComponentEvent(Component source, boolean fromClient) {
            super(source, fromClient);
        }
    }

    public static class TestBeanDataEvent extends ComponentEvent<Component> {
        public TestBeanDataEvent(Component source, boolean fromClient,
                @EventData("event.detail") TestEventDataBean detail,
                @EventData("event.items") TestEventDataArrayItem[] items,
                @EventData("event.name") String name,
                @EventData("event.count") int count,
                @EventData("event.json") ObjectNode json,
                @EventData("element") Element element,
                @EventData("element.parent") TestComponentSubtype parent) {
            super(source, fromClient);
        }
    }

    public static class TestEventDataBean {
        private TestNestedEventDataBean nested;

        public TestNestedEventDataBean getNested() {
            return nested;
        }

        public void setNested(TestNestedEventDataBean nested) {
            this.nested = nested;
        }
    }

    public static class TestNestedEventDataBean {
        private String value;

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }
    }

    public record TestEventDataArrayItem(String value) {
    }

    public static class TestAppShell implements AppShellConfigurator {
    }

    @PWA(name = "Test App", shortName = "Test")
    public static class TestAppShellWithPWA implements AppShellConfigurator {
    }

    @Route("test")
    @RouteAlias(value = "alias1", layout = TestLayoutView.class)
    @RouteAlias(value = "alias2", layout = AnotherLayoutView.class)
    @Tag("div")
    public static class MultipleRouteAliasView extends Component {
    }

    @Route(value = "ui-layout", layout = UI.class)
    @Tag("div")
    public static class RouteWithUILayout extends Component {
    }

    @Route(value = "default-layout", layout = RouterLayout.class)
    @Tag("div")
    public static class RouteWithDefaultLayout extends Component {
    }

    public static class TestWebComponentExporter
            extends WebComponentExporter<Component> {
        public TestWebComponentExporter() {
            super("test-exporter");
        }

        @Override
        protected void configureInstance(WebComponent<Component> webComponent,
                Component component) {
        }
    }

    public static class TestI18NProvider implements I18NProvider {
        @Override
        public java.util.List<java.util.Locale> getProvidedLocales() {
            return java.util.List.of(java.util.Locale.ENGLISH);
        }

        @Override
        public String getTranslation(String key, java.util.Locale locale,
                Object... params) {
            return key;
        }
    }

    @JsDefinition
    public interface TestJsDefinition
            extends JsInvokers, TestValueJs<TestJsValue> {
        @JsExpression("this.classList.add($0)")
        void addClass(String className);

        @JsExpression("return []")
        JavaScriptResult<List<TestJsItem>> readItems();

        @JsExpression("return []")
        JavaScriptResult<TestJsArrayItem[]> readArray();

        @JsExpression("return {}")
        JavaScriptResult<ObjectNode> readNode();
    }

    public interface TestBaseTemplate extends JsSnippet {
    }

    public interface TestItemTemplate extends TestBaseTemplate {
    }

    public interface TestBaseSnippetJs {
        @JsExpression("return $0")
        TestItemTemplate status(String label);
    }

    @JsDefinition
    public interface TestSnippetJs extends JsSnippets, TestBaseSnippetJs {
    }

    // Found by the annotation, not by the marker interface
    public interface TestUnannotatedJs extends JsInvokers {
    }

    public interface TestValueJs<T> {
        @JsExpression("return this.value")
        JavaScriptResult<T> readValue();
    }

    public record TestJsValue(String value) {
    }

    public record TestJsItem(String name) {
    }

    public record TestJsArrayItem(String name) {
    }

    public static class TestMenuAccessControl implements MenuAccessControl {
        @Override
        public void setPopulateClientSideMenu(
                PopulateClientMenu populateClientMenu) {
        }

        @Override
        public PopulateClientMenu getPopulateClientSideMenu() {
            return PopulateClientMenu.AUTOMATIC;
        }
    }
}
