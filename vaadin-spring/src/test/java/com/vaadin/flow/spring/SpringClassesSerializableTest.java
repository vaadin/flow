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

import java.io.Serializable;
import java.util.Collections;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.server.DefaultDeploymentConfiguration;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.spring.scopes.TestBeanStore;
import com.vaadin.flow.testutil.ClassesSerializableTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SpringClassesSerializableTest extends ClassesSerializableTest {

    private static String CAPTURE;

    public static class TestSession extends VaadinSession {
        public TestSession(VaadinService service) {
            super(service);
        }

        @Override
        public boolean hasLock() {
            return true;
        }
    }

    private static class Callback implements Runnable, Serializable {

        @Override
        public void run() {
            CAPTURE = "bar";
        }

    }

    @Override
    protected Stream<String> getExcludedPatterns() {
        return Stream.concat(Stream.of(
                "com\\.vaadin\\.flow\\.spring\\.ForwardingRequestWrapper",
                "com\\.vaadin\\.flow\\.spring\\.SpringServletController",
                "com\\.vaadin\\.flow\\.spring\\.VaadinConfigurationProperties\\$Pnpm",
                "com\\.vaadin\\.flow\\.spring\\.VaadinConfigurationProperties\\$Frontend",
                "com\\.vaadin\\.flow\\.spring\\.VaadinConfigurationProperties\\$Devmode",
                "com\\.vaadin\\.flow\\.spring\\.VaadinConfigurationProperties\\$Bun",
                "com\\.vaadin\\.flow\\.spring\\.VaadinConfigurationProperties\\$React",
                "com\\.vaadin\\.flow\\.spring\\.VaadinScanPackagesRegistrar",
                "com\\.vaadin\\.flow\\.spring\\.VaadinScanPackagesRegistrar\\$VaadinScanPackages",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer\\$AnnotationValidatorServletContextListener",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer\\$ErrorParameterServletContextListener",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer\\$DevModeServletContextListener",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer\\$WebComponentServletContextListener",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer\\$SpringStubServletConfig",
                "com\\.vaadin\\.flow\\.spring\\.VaadinMVCWebAppInitializer",
                "com\\.vaadin\\.flow\\.spring\\.RootMappedCondition",
                "com\\.vaadin\\.flow\\.spring\\.VaadinWebsocketEndpointExporter",
                "com\\.vaadin\\.flow\\.spring\\.DispatcherServletRegistrationBeanConfig",
                "com\\.vaadin\\.flow\\.spring\\.VaadinApplicationConfiguration",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletConfiguration",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletConfiguration\\$RootExcludeHandler",
                "com\\.vaadin\\.flow\\.spring\\.VaadinScopesConfig",
                "com\\.vaadin\\.flow\\.spring\\.VaadinSpringSecurity",
                "com\\.vaadin\\.flow\\.spring\\.SpringBootAutoConfiguration(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.SpringSecurityAutoConfiguration",
                "com\\.vaadin\\.flow\\.spring\\.SpringSecurityConfiguration",
                "com\\.vaadin\\.flow\\.spring\\.SpringApplicationConfigurationFactory(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.SpringLookupInitializer(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.VaadinConfigurationProperties",
                "com\\.vaadin\\.flow\\.spring\\.SpringDevToolsPortHandler",
                "com\\.vaadin\\.flow\\.spring\\.springnative\\.AotScanPackages",
                "com\\.vaadin\\.flow\\.spring\\.springnative\\.AtmosphereHintsRegistrar",
                "com\\.vaadin\\.flow\\.spring\\.springnative\\.ClientCallableAotProcessor(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.springnative\\.VaadinBeanFactoryInitializationAotProcessor(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.springnative\\.VaadinHintsRegistrar",
                "com\\.vaadin\\.flow\\.spring\\.scopes\\.VaadinRouteScope(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.scopes\\.VaadinSessionScope",
                "com\\.vaadin\\.flow\\.spring\\.scopes\\.AbstractScope",
                "com\\.vaadin\\.flow\\.spring\\.scopes\\.VaadinUIScope",
                "com\\.vaadin\\.flow\\.spring\\.scopes\\.VaadinBrowserTabScope",
                "com\\.vaadin\\.flow\\.spring\\.security\\.AuthenticationContext",
                // Part of the security filter chain, not of session state,
                // like the OidcUserService that holds it
                "com\\.vaadin\\.flow\\.spring\\.security\\.KeycloakOidcUserMapper",
                "com\\.vaadin\\.flow\\.spring\\.security\\.KeycloakRoleMapping",
                "com\\.vaadin\\.flow\\.spring\\.security\\.NavigationAccessControlConfigurer",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinAwareSecurityContextHolderStrategy",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinAwareSecurityContextHolderStrategyConfiguration",
                "com\\.vaadin\\.flow\\.spring\\.security\\.SpringSecurityContentSecurityPolicyNonceProvider",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinSecurityConfigurer",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinSecurityConfigurer(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinDefaultRequestCache",
                "com\\.vaadin\\.flow\\.spring\\.security\\.UidlRedirectStrategy",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinExpiredSessionStrategy",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinSavedRequestAwareAuthenticationSuccessHandler",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinSavedRequestAwareAuthenticationSuccessHandler\\$RedirectStrategy",
                "com\\.vaadin\\.flow\\.spring\\.security\\.VaadinSavedRequestAwareAuthenticationSuccessHandler\\$SuccessUrlResolver",
                "com\\.vaadin\\.flow\\.spring\\.security\\.WebIconsRequestMatcher(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.security\\.PwaResourcesRequestMatcher(\\$.*)?",
                "com\\.vaadin\\.flow\\.spring\\.security\\.stateless\\.JwtSecurityContextRepository",
                "com\\.vaadin\\.flow\\.spring\\.security\\.stateless\\.SerializedJwtSplitCookieRepository",
                "com\\.vaadin\\.flow\\.spring\\.security\\.stateless\\.VaadinStatelessSecurityConfigurer",
                "com\\.vaadin\\.flow\\.spring\\.security\\.stateless\\.VaadinStatelessSecurityConfigurer\\$SecretKeyConfigurer",
                "com\\.vaadin\\.flow\\.spring\\.security\\.stateless\\.VaadinStatelessSecurityConfigurer\\$UpdateJwtCookiesFilter",
                "com\\.vaadin\\.flow\\.spring\\.security\\.stateless\\.VaadinStatelessSecurityConfigurer\\$UpdateJWTCookieOnCommitResponseWrapper",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer\\$ClassPathScanner",
                "com\\.vaadin\\.flow\\.spring\\.VaadinServletContextInitializer\\$CustomResourceLoader"),
                super.getExcludedPatterns());
    }

    @BeforeEach
    void setUp() {
        CAPTURE = null;
    }

    @Test
    void storeSerializableObject_objectIsRestoredAfterDeserialization()
            throws Throwable {
        TestBeanStore store = createStore();

        store.get("foo", () -> "bar");

        TestBeanStore deserialized = serializeAndDeserialize(store);

        Object object = deserialized.get("foo", () -> null);
        assertEquals("bar", object);
    }

    @Test
    void storeSerializableCallback_callbackIsRestoredAfterDeserialization()
            throws Throwable {
        TestBeanStore store = createStore();

        Callback callback = new Callback();

        assertNull(CAPTURE);

        store.registerDestructionCallback("foo", callback);

        TestBeanStore deserialized = serializeAndDeserialize(store);

        deserialized.destroy();

        assertEquals("bar", CAPTURE);
    }

    private TestBeanStore createStore() {
        final Properties initParameters = new Properties();
        ApplicationConfiguration appConfig = mock(
                ApplicationConfiguration.class);
        when(appConfig.getPropertyNames())
                .thenReturn(Collections.emptyEnumeration());
        VaadinContext context = mock(VaadinContext.class);
        when(context.getAttribute(any(Class.class), any()))
                .then(i -> i.getArgument(1, Supplier.class).get());
        when(context.getAttribute(eq(ApplicationConfiguration.class), any()))
                .thenReturn(appConfig);
        when(appConfig.getContext()).thenReturn(context);
        Lookup lookup = mock(Lookup.class);
        when(context.getAttribute(Lookup.class)).thenReturn(lookup);
        VaadinService service = new VaadinServletService(new VaadinServlet(),
                new DefaultDeploymentConfiguration(appConfig, getClass(),
                        initParameters)) {
            @Override
            public VaadinContext getContext() {
                return context;
            }
        };
        VaadinSession session = new TestSession(service);

        TestBeanStore store = new TestBeanStore(session);
        return store;
    }
}
