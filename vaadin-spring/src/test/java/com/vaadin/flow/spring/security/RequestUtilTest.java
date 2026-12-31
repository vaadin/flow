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
package com.vaadin.flow.spring.security;

import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletRegistration;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.servletapi.SecurityContextHolderAwareRequestWrapper;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.DefaultInstantiator;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.AnnotationReader;
import com.vaadin.flow.internal.hilla.FileRouterRequestUtil;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteData;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.Router;
import com.vaadin.flow.router.internal.NavigationRouteTarget;
import com.vaadin.flow.router.internal.RouteTarget;
import com.vaadin.flow.router.internal.RouteUtil;
import com.vaadin.flow.server.AppShellRegistry;
import com.vaadin.flow.server.HandlerHelper.RequestType;
import com.vaadin.flow.server.MockVaadinContext;
import com.vaadin.flow.server.RouteRegistry;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletContext;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.server.auth.NavigationAccessControl;
import com.vaadin.flow.server.auth.NavigationContext;
import com.vaadin.flow.server.auth.RoutePathAccessChecker;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.spring.RootMappedCondition;
import com.vaadin.flow.spring.SpringBootAutoConfiguration;
import com.vaadin.flow.spring.SpringSecurityAutoConfiguration;
import com.vaadin.flow.spring.SpringServlet;
import com.vaadin.flow.spring.SpringVaadinServletService;
import com.vaadin.flow.spring.VaadinConfigurationProperties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@SpringBootTest()
@ContextConfiguration(classes = { SpringBootAutoConfiguration.class,
        SpringSecurityAutoConfiguration.class })
class RequestUtilTest {

    private static final MockServletContext SERVLET_CONTEXT = new MockServletContext();

    @Autowired
    RequestUtil requestUtil;

    @Autowired
    ObjectProvider<VaadinRolePrefixHolder> rolePrefixHolder;

    @MockitoSpyBean
    NavigationAccessControl accessControl;

    @MockitoBean
    VaadinConfigurationProperties vaadinConfigurationProperties;

    @MockitoBean
    private RoutePathAccessChecker accessPathChecker;

    @MockitoBean
    private FileRouterRequestUtil fileRouterRequestUtil;

    @BeforeEach
    void setUp() {
        SERVLET_CONTEXT.removeAttribute(VaadinServlet.class.getName());
        accessControl.setEnabled(true);
        // Disable path checker
        when(accessPathChecker.check(any()))
                .then(i -> i.getArgument(0, NavigationContext.class).neutral());
    }

    @Test
    void testRootRequest_init_standardMapping() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");

        assertTrue(requestUtil.isFrameworkInternalRequest(
                createRequest("", RequestType.INIT)));
    }

    @Test
    void testRootRequest_other_standardMapping() {
        // given(this.vaadinConfigurationProperties.getUrlMapping()).willReturn("Hello");
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        assertFalse(requestUtil
                .isFrameworkInternalRequest(createRequest("", null)));
    }

    @Test
    void testSubRequest_init_standardMapping() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        assertFalse(requestUtil.isFrameworkInternalRequest(
                createRequest("/foo", RequestType.INIT)));
    }

    @Test
    void testSubRequest_other_standardMapping() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        assertFalse(requestUtil
                .isFrameworkInternalRequest(createRequest("/foo", null)));
    }

    @Test
    void testRootRequest_init_customMapping() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/bar/*");
        MockHttpServletRequest request = createRequest("/", RequestType.INIT);
        request.setServletPath("/bar");
        assertTrue(requestUtil.isFrameworkInternalRequest(request));

        request = createRequest("", RequestType.INIT);
        request.setServletPath("/bar");
        assertTrue(requestUtil.isFrameworkInternalRequest(request));

        request = createRequest(null, RequestType.INIT);
        request.setServletPath("/bar");
        assertTrue(requestUtil.isFrameworkInternalRequest(request));

    }

    @Test
    void testRootRequest_other_customMapping() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/bar/*");
        MockHttpServletRequest request = createRequest("/", null);
        request.setServletPath("/bar");
        assertFalse(requestUtil.isFrameworkInternalRequest(request));

        request = createRequest("", null);
        request.setServletPath("/bar");
        assertFalse(requestUtil.isFrameworkInternalRequest(request));

        request = createRequest(null, null);
        request.setServletPath("/bar");
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
    }

    @Test
    void testSubRequest_init_customMapping() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/bar/*");
        MockHttpServletRequest request = createRequest("/foo",
                RequestType.INIT);
        request.setServletPath("/bar");
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
    }

    @Test
    void testExternalRequest_init_customMapping() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/bar/*");
        assertFalse(requestUtil.isFrameworkInternalRequest(
                createRequest("/foo", RequestType.INIT)));
    }

    @Test
    void testSubRequest_other_customMapping() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/bar/*");
        MockHttpServletRequest request = createRequest("/foo", null);
        request.setServletPath("/bar");
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
    }

    @Test
    void testExternalRequest_other_customMapping() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/bar/*");
        assertFalse(requestUtil
                .isFrameworkInternalRequest(createRequest("/foo", null)));
    }

    @Route("")
    @AnonymousAllowed
    public static class PublicRootView extends Component {

    }

    @Route("other")
    @AnonymousAllowed
    public static class AnotherPublicView extends Component {

    }

    @Route("admin")
    @RolesAllowed("admin")
    public static class AdminView extends Component {

    }

    @Route("all")
    @PermitAll
    public static class AllUsersView extends Component {

    }

    @Test
    void testAnonymousRouteRequest_rootMappedServlet_publicView() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/");
        assertTrue(requestUtil.isAnonymousRoute(request));

        request = createRequest("other");
        request.setServletPath("/");
        assertTrue(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testAnonymousRouteRequest_rootMappedServlet_notAView() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/bar");
        assertFalse(requestUtil.isAnonymousRoute(request));

        request = createRequest("other");
        request.setServletPath("/bar");
        assertFalse(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testAnonymousRouteRequest_rootMappedServlet_privateView() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        addRoute(setupMockServlet(), AdminView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/admin");
        assertFalse(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testAnonymousRouteRequest_checkersGetPublicRouteCheckContext() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        addRoute(setupMockServlet(), AdminView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/admin");
        assertFalse(requestUtil.isAnonymousRoute(request));

        ArgumentCaptor<NavigationContext> captor = ArgumentCaptor
                .forClass(NavigationContext.class);
        verify(accessControl).checkAccess(captor.capture(), anyBoolean());
        NavigationContext context = captor.getValue();
        assertEquals(NavigationContext.Phase.PUBLIC_ROUTE_CHECK,
                context.getPhase());
        assertNull(context.getPrincipal());
        assertFalse(context.hasRole("admin"));
    }

    @Test
    void testAnonymousRouteRequest_fooMappedServlet_publicView() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isAnonymousRoute(request));

        request = createRequest("");
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isAnonymousRoute(request));

        request = createRequest("/");
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isAnonymousRoute(request));

        request = createRequest("other");
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testAnonymousRouteRequest_fooMappedServlet_notAView() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/foo/bar");
        assertFalse(requestUtil.isAnonymousRoute(request));

        request = createRequest("other");
        request.setServletPath("/foo/bar");
        assertFalse(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testAnonymousRouteRequest_fooMappedServlet_privateView() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        addRoute(setupMockServlet(), AdminView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/foo/admin");
        assertFalse(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testAnonymousRouteRequest_fooMappedServlet_publicViewPathOutsideServlet() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/");
        assertFalse(requestUtil.isAnonymousRoute(request));
        request = createRequest("other");
        request.setServletPath("/");
        assertFalse(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testRouteRequest_servletNotInited() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        setupMockServlet(false);
        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/");
        assertFalse(requestUtil.isAnonymousRoute(request));
        request = createRequest("other");
        request.setServletPath("/");
        assertFalse(requestUtil.isAnonymousRoute(request));
    }

    @Test
    void testRouteRequest_servletNotRegistered() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/");
        assertFalse(requestUtil.isAnonymousRoute(request));
        assertFalse(requestUtil.isSecuredFlowRoute(request));
        assertFalse(requestUtil.isCustomWebIcon(request));
        assertFalse(requestUtil.isPwaResource(request));
    }

    @Test
    void testRouteRequest_noServletContext_notMatched() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        addRoute(setupMockServlet(), PublicRootView.class);
        MockHttpServletRequest mockRequest = createRequest(null);
        mockRequest.setServletPath("/");
        HttpServletRequest request = new HttpServletRequestWrapper(
                mockRequest) {
            @Override
            public ServletContext getServletContext() {
                return null;
            }
        };
        assertFalse(requestUtil.isAnonymousRoute(request));
        assertFalse(requestUtil.isSecuredFlowRoute(request));
        assertFalse(requestUtil.isCustomWebIcon(request));
        assertFalse(requestUtil.isPwaResource(request));
    }

    @Test
    void testPwaResource_servletRegisteredAfterFirstRequest_matches() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        MockHttpServletRequest request = createRequest("/"
                + PwaResourcesRequestMatcherTest.CustomOffline.OFFLINE_PATH);
        request.setServletPath("");
        assertFalse(requestUtil.isPwaResource(request));

        SpringVaadinServletService service = (SpringVaadinServletService) setupMockServlet()
                .getService();
        VaadinServletContext serviceContext = new VaadinServletContext(
                new MockServletContext());
        when(service.getContext()).thenReturn(serviceContext);
        when(service.getInstantiator())
                .thenReturn(new DefaultInstantiator(service));
        AppShellRegistry.getInstance(serviceContext)
                .setShell(PwaResourcesRequestMatcherTest.CustomOffline.class);
        assertTrue(requestUtil.isPwaResource(request));
    }

    @Test
    void testApplyUrlMapping_fooMappedServlet_prependMapping() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        assertEquals("/foo/bar", requestUtil.applyUrlMapping("bar"));
        assertEquals("/foo/bar", requestUtil.applyUrlMapping("/bar"));
        assertEquals("/foo/bar/", requestUtil.applyUrlMapping("bar/"));
        assertEquals("/foo/bar/", requestUtil.applyUrlMapping("/bar/"));
        assertEquals("/foo/bar/baz", requestUtil.applyUrlMapping("bar/baz"));
        assertEquals("/foo/bar/baz", requestUtil.applyUrlMapping("/bar/baz"));
        assertEquals("/foo/", requestUtil.applyUrlMapping(""));
        assertEquals("/foo/", requestUtil.applyUrlMapping("/"));
        assertEquals("/foo/", requestUtil.applyUrlMapping(null));
    }

    @Test
    void testApplyUrlMapping_rootMappedServlet_prependMapping() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        assertEquals("/bar", requestUtil.applyUrlMapping("bar"));
        assertEquals("/bar", requestUtil.applyUrlMapping("/bar"));
        assertEquals("/bar/", requestUtil.applyUrlMapping("bar/"));
        assertEquals("/bar/", requestUtil.applyUrlMapping("/bar/"));
        assertEquals("/bar/baz", requestUtil.applyUrlMapping("bar/baz"));
        assertEquals("/bar/baz", requestUtil.applyUrlMapping("/bar/baz"));
        assertEquals("/", requestUtil.applyUrlMapping(""));
        assertEquals("/", requestUtil.applyUrlMapping("/"));
        assertEquals("/", requestUtil.applyUrlMapping(null));
    }

    @Test
    void testApplyUrlMapping_nullMappedServlet_prependMapping() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn(null);
        assertEquals("/bar", requestUtil.applyUrlMapping("bar"));
        assertEquals("/bar", requestUtil.applyUrlMapping("/bar"));
        assertEquals("/bar/", requestUtil.applyUrlMapping("bar/"));
        assertEquals("/bar/", requestUtil.applyUrlMapping("/bar/"));
        assertEquals("/bar/baz", requestUtil.applyUrlMapping("bar/baz"));
        assertEquals("/bar/baz", requestUtil.applyUrlMapping("/bar/baz"));
        assertEquals("/", requestUtil.applyUrlMapping(""));
        assertEquals("/", requestUtil.applyUrlMapping("/"));
        assertEquals("/", requestUtil.applyUrlMapping(null));
    }

    @Test
    void testAnonymousRouteRequest_accessControlDisable_notAnonymous() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, AnotherPublicView.class);
        addRoute(servlet, AdminView.class);

        MockHttpServletRequest request = createRequest("admin");
        request.setServletPath("/");
        assertFalse(requestUtil.isAnonymousRoute(request));

        request = createRequest("other");
        request.setServletPath("/");
        assertTrue(requestUtil.isAnonymousRoute(request));

        accessControl.setEnabled(false);
        try {
            request = createRequest("admin");
            request.setServletPath("/");
            assertFalse(requestUtil.isAnonymousRoute(request));

            request = createRequest("other");
            request.setServletPath("/");
            assertFalse(requestUtil.isAnonymousRoute(request));
        } finally {
            accessControl.setEnabled(true);
        }
    }

    @Test
    void testFlowRoute_rootMappedServlet_publicView() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/");
        assertTrue(requestUtil.isSecuredFlowRoute(request));

        request = createRequest("other");
        request.setServletPath("/");
        assertTrue(requestUtil.isSecuredFlowRoute(request));
    }

    @Test
    void testFlowRoute_rootMappedServlet_notAView() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/bar");
        assertFalse(requestUtil.isSecuredFlowRoute(request));

        request = createRequest("other");
        request.setServletPath("/bar");
        assertFalse(requestUtil.isSecuredFlowRoute(request));
    }

    @Test
    void testFlowRoute_rootMappedServlet_privateView() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, AdminView.class);
        addRoute(servlet, AllUsersView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/admin");
        assertTrue(requestUtil.isSecuredFlowRoute(request));

        request = createRequest(null);
        request.setServletPath("/all");
        assertTrue(requestUtil.isSecuredFlowRoute(request));
    }

    @Test
    void testFlowRoute_fooMappedServlet_publicView() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isSecuredFlowRoute(request));

        request = createRequest("");
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isSecuredFlowRoute(request));

        request = createRequest("/");
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isSecuredFlowRoute(request));

        request = createRequest("other");
        request.setServletPath("/foo/");
        assertTrue(requestUtil.isSecuredFlowRoute(request));
    }

    @Test
    void testFlowRoute_fooMappedServlet_notAView() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/foo/bar");
        assertFalse(requestUtil.isSecuredFlowRoute(request));

        request = createRequest("other");
        request.setServletPath("/foo/bar");
        assertFalse(requestUtil.isSecuredFlowRoute(request));
    }

    @Test
    void testFlowRoute_fooMappedServlet_privateView() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, AdminView.class);
        addRoute(servlet, AllUsersView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/foo/admin");
        assertTrue(requestUtil.isSecuredFlowRoute(request));

        request = createRequest(null);
        request.setServletPath("/foo/all");
        assertTrue(requestUtil.isSecuredFlowRoute(request));
    }

    @Test
    void testFlowRoute_fooMappedServlet_publicViewPathOutsideServlet() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        SpringServlet servlet = setupMockServlet();
        addRoute(servlet, PublicRootView.class);
        addRoute(servlet, AnotherPublicView.class);

        MockHttpServletRequest request = createRequest(null);
        request.setServletPath("/");
        assertFalse(requestUtil.isSecuredFlowRoute(request));
        request = createRequest("other");
        request.setServletPath("/");
        assertFalse(requestUtil.isSecuredFlowRoute(request));
    }

    private SpringServlet setupMockServlet() {
        return setupMockServlet(true);
    }

    private SpringServlet setupMockServlet(boolean inited) {
        SpringServlet servlet = mock(SpringServlet.class);
        SpringVaadinServletService service = mock(
                SpringVaadinServletService.class);
        Router router = mock(Router.class);
        RouteRegistry routeRegistry = mock(RouteRegistry.class);
        DeploymentConfiguration deploymentConfiguration = mock(
                DeploymentConfiguration.class);

        new VaadinServletContext(SERVLET_CONTEXT)
                .setAttribute(VaadinServlet.class, servlet);
        if (inited) {
            when(servlet.getService()).thenReturn(service);
        }
        when(service.getRouter()).thenReturn(router);
        when(service.getDeploymentConfiguration())
                .thenReturn(deploymentConfiguration);
        when(router.getRegistry()).thenReturn(routeRegistry);
        return servlet;
    }

    @SafeVarargs
    private void registerParentLayout(SpringServlet servlet,
            Class<? extends Component>... views) {
        List<RouteData> routeDataList = new ArrayList<>();
        for (Class<? extends Component> view : views) {
            Optional<Route> route = AnnotationReader.getAnnotationFor(view,
                    Route.class);

            if (route.isEmpty()) {
                throw new IllegalArgumentException(
                        "Unable find a @Route annotation");
            }

            if (route.get().layout() != UI.class) {
                // supports only one
                RouteData routeData = mock(RouteData.class);
                when(routeData.getNavigationTarget()).thenReturn((Class) view);
                when(routeData.getParentLayouts())
                        .thenReturn(List.of(route.get().layout()));
                routeDataList.add(routeData);
            }
        }
        when(servlet.getService().getRouter().getRegistry()
                .getRegisteredRoutes()).thenReturn(routeDataList);
    }

    private void addRoute(SpringServlet servlet,
            Class<? extends Component> view) {

        Optional<Route> route = AnnotationReader.getAnnotationFor(view,
                Route.class);

        if (!route.isPresent()) {
            throw new IllegalArgumentException(
                    "Unable find a @Route annotation");
        }

        String path = RouteUtil.getRoutePath(new MockVaadinContext(), view);
        RouteRegistry routeRegistry = servlet.getService().getRouter()
                .getRegistry();
        RouteTarget publicRouteTarget = mock(RouteTarget.class);
        NavigationRouteTarget navigationTarget = mock(
                NavigationRouteTarget.class);

        when(routeRegistry.getNavigationRouteTarget(path))
                .thenReturn(navigationTarget);
        when(navigationTarget.getRouteTarget()).thenReturn(publicRouteTarget);
        when(navigationTarget.getRouteParameters())
                .thenReturn(RouteParameters.empty());

        when(publicRouteTarget.getTarget()).thenReturn((Class) view);

    }

    static MockHttpServletRequest createRequest(String pathInfo) {
        return createRequest(pathInfo, null);
    }

    static MockHttpServletRequest createRequest(String pathInfo,
            RequestType type) {
        return createRequest(pathInfo, type, Collections.emptyMap());
    }

    static MockHttpServletRequest createRequest(String pathInfo,
            RequestType type, Map<String, String> headers) {
        String uri = (pathInfo == null ? "/" : pathInfo);
        MockHttpServletRequest r = new MockHttpServletRequest(SERVLET_CONTEXT,
                "GET", uri);
        r.setPathInfo(pathInfo);
        if (type != null) {
            r.setParameter(ApplicationConstants.REQUEST_TYPE_PARAMETER,
                    type.getIdentifier());
        }
        headers.forEach((key, value) -> r.addHeader(key, value));

        return r;
    }

    @Test
    void testGetUrlMapping_fooMappedServlet_returnsMappingValue() {
        when(vaadinConfigurationProperties.getUrlMapping())
                .thenReturn("/foo/*");
        assertEquals("/foo/*", requestUtil.getUrlMapping());
    }

    @Test
    void testGetUrlMapping_rootMappedServlet_returnsMappingValue() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn("/*");
        assertEquals("/*", requestUtil.getUrlMapping());
    }

    @Test
    void testGetUrlMapping_nullMapping_returnsNull() {
        when(vaadinConfigurationProperties.getUrlMapping()).thenReturn(null);
        assertNull(requestUtil.getUrlMapping());
    }

    @ParameterizedTest
    @CsvSource(value = { "/foo/*, /foo/*", "NULL, /*" }, nullValues = "NULL")
    void testGetUrlMapping_noConfigurationPropertiesBean_readsEnvironment(
            String property, String expected) {
        MockEnvironment environment = new MockEnvironment();
        if (property != null) {
            environment.setProperty(RootMappedCondition.URL_MAPPING_PROPERTY,
                    property);
        }
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(environment);
            context.register(RequestUtil.class);
            context.refresh();
            RequestUtil util = context.getBean(RequestUtil.class);
            assertEquals(expected, util.getUrlMapping());
            assertEquals(expected.replace("*", "") + "login",
                    util.applyUrlMapping("login"));
        }
    }

    @Test
    void testGetUrlMapping_vaadinServletRegistered_usesServletMapping() {
        MockServletContext servletContext = servletContextWith(
                registration("vaadin", SpringServlet.class, "/gui/*"),
                registration("other", HttpServlet.class, "/api/*"));

        try (AnnotationConfigWebApplicationContext context = createContext(
                servletContext, "/other/*")) {
            RequestUtil util = context.getBean(RequestUtil.class);

            assertEquals("/gui/*", util.getUrlMapping());
            assertEquals("/gui/login", util.applyUrlMapping("login"));
        }
    }

    @Test
    void testGetUrlMapping_registrationsNotReadable_usesProperty() {
        // Like the context Spring's ContextLoaderListener gets when it was
        // added programmatically
        MockServletContext servletContext = new MockServletContext() {
            @Override
            public Map<String, ? extends ServletRegistration> getServletRegistrations() {
                throw new UnsupportedOperationException();
            }
        };
        try (AnnotationConfigWebApplicationContext context = createContext(
                servletContext, "/other/*")) {
            assertEquals("/other/*",
                    context.getBean(RequestUtil.class).getUrlMapping());
        }
    }

    @Test
    void testGetUrlMapping_severalVaadinServlets_usesInitializedServlet() {
        ServletRegistration first = registration("first", SpringServlet.class,
                "/first/*");
        ServletRegistration second = registration("second", SpringServlet.class,
                "/second/*");
        MockServletContext servletContext = servletContextWith(first, second);
        try (AnnotationConfigWebApplicationContext context = createContext(
                servletContext, "/other/*")) {
            RequestUtil util = context.getBean(RequestUtil.class);

            // Which servlet is used is unknown until one is initialized
            assertEquals("/other/*", util.getUrlMapping());

            SpringServlet servlet = mock(SpringServlet.class);
            ServletConfig servletConfig = mock(ServletConfig.class);
            when(servlet.getServletConfig()).thenReturn(servletConfig);
            when(servletConfig.getServletName()).thenReturn("second");
            when(servletConfig.getServletContext()).thenReturn(servletContext);
            new VaadinServletContext(servletContext)
                    .setAttribute(VaadinServlet.class, servlet);

            assertEquals("/second/*", util.getUrlMapping());
        }
    }

    @ParameterizedTest
    @CsvSource({ "/ui/*;/app2/*", "/ui/*;/ui" })
    void testGetUrlMapping_servletHasPropertyMappingAmongOthers_usesProperty(
            String servletMappings) {
        MockServletContext servletContext = servletContextWith(registration(
                "vaadin", SpringServlet.class, servletMappings.split(";")));

        try (AnnotationConfigWebApplicationContext context = createContext(
                servletContext, "/ui/*")) {
            assertEquals("/ui/*",
                    context.getBean(RequestUtil.class).getUrlMapping());
        }
    }

    @Test
    void testGetUrlMapping_otherVaadinServletInitializedFirst_usesPropertyOfRegisteredServlet() {
        MockServletContext servletContext = servletContextWith(
                registration("vaadin", SpringServlet.class, "/ui/*"),
                registration("second", SpringServlet.class, "/second/*"));
        SpringServlet servlet = mock(SpringServlet.class);
        ServletConfig servletConfig = mock(ServletConfig.class);
        when(servlet.getServletConfig()).thenReturn(servletConfig);
        when(servletConfig.getServletName()).thenReturn("second");
        when(servletConfig.getServletContext()).thenReturn(servletContext);
        new VaadinServletContext(servletContext)
                .setAttribute(VaadinServlet.class, servlet);

        try (AnnotationConfigWebApplicationContext context = createContext(
                servletContext, "/ui/*")) {
            assertEquals("/ui/*",
                    context.getBean(RequestUtil.class).getUrlMapping());
        }
    }

    @ParameterizedTest
    @CsvSource(value = { "'', /*", "/, /*", "/**, /*", "/*, /*",
            "/ui/, /ui/*" })
    void testGetUrlMapping_propertyInOtherForm_matchesServletOverInitializedOne(
            String property, String expected) {
        MockServletContext servletContext = servletContextWith(
                registration("root", SpringServlet.class, "/vaadinServlet/*"),
                registration("ui", SpringServlet.class, "/ui/*"),
                registration("second", SpringServlet.class, "/second/*"));
        SpringServlet servlet = mock(SpringServlet.class);
        ServletConfig servletConfig = mock(ServletConfig.class);
        when(servlet.getServletConfig()).thenReturn(servletConfig);
        when(servletConfig.getServletName()).thenReturn("second");
        when(servletConfig.getServletContext()).thenReturn(servletContext);
        new VaadinServletContext(servletContext)
                .setAttribute(VaadinServlet.class, servlet);

        try (AnnotationConfigWebApplicationContext context = createContext(
                servletContext, property)) {
            assertEquals(expected,
                    context.getBean(RequestUtil.class).getUrlMapping());
        }
    }

    private static AnnotationConfigWebApplicationContext createContext(
            MockServletContext servletContext, String urlMappingProperty) {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty(RootMappedCondition.URL_MAPPING_PROPERTY,
                urlMappingProperty);
        AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(servletContext);
        context.setEnvironment(environment);
        context.register(RequestUtil.class);
        context.refresh();
        return context;
    }

    private static MockServletContext servletContextWith(
            ServletRegistration... registrations) {
        Map<String, ServletRegistration> byName = new LinkedHashMap<>();
        for (ServletRegistration registration : registrations) {
            byName.put(registration.getName(), registration);
        }
        return new MockServletContext() {
            @Override
            public Map<String, ? extends ServletRegistration> getServletRegistrations() {
                return byName;
            }

            @Override
            public ServletRegistration getServletRegistration(
                    String servletName) {
                return byName.get(servletName);
            }
        };
    }

    private static ServletRegistration registration(String name,
            Class<?> servletClass, String... mappings) {
        ServletRegistration registration = mock(ServletRegistration.class);
        when(registration.getName()).thenReturn(name);
        when(registration.getClassName()).thenReturn(servletClass.getName());
        when(registration.getMappings()).thenReturn(List.of(mappings));
        return registration;
    }

    @Test
    void isAnonymousHillaRoute_matchingRequest_returnsTrue() {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isAnonymousRoute(request)).thenReturn(true);
        assertTrue(requestUtil.isAnonymousHillaRoute(request));
    }

    @Test
    void isAnonymousHillaRoute_nonMatchingRequest_returnsFalse() {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isAnonymousRoute(request)).thenReturn(false);
        assertFalse(requestUtil.isAnonymousHillaRoute(request));
    }

    @Test
    void isSecuredHillaRoute_matchingRequest_returnsTrue() {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(true);
        assertTrue(requestUtil.isSecuredHillaRoute(request));
    }

    @Test
    void isSecuredHillaRoute_nonMatchingRequest_returnsFalse() {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(false);
        assertFalse(requestUtil.isSecuredHillaRoute(request));
    }

    @Test
    void authorizeHillaRoute_unauthenticatedRequest_notGranted() {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(true);
        var authorizationResult = requestUtil.authorizeHillaRoute(() -> null,
                new RequestAuthorizationContext(request));
        assertFalse(authorizationResult.isGranted());
    }

    @Test
    void authorizeHillaRoute_authenticatedRequest_granted() {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(true);
        var authorizationResult = requestUtil.authorizeHillaRoute(
                () -> new TestingAuthenticationToken("user", "pass", "foo"),
                new RequestAuthorizationContext(request));
        assertTrue(authorizationResult.isGranted());
    }

    @ParameterizedTest
    @ValueSource(strings = { "foo", "ROLE_foo" })
    void authorizeHillaRoute_hasAllowedRole_granted(String allowedRole) {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(true);
        when(fileRouterRequestUtil.getAllowedAuthorities(request))
                .thenReturn(Set.of(allowedRole));
        var authorizationResult = requestUtil
                .authorizeHillaRoute(
                        () -> new TestingAuthenticationToken("user", "pass",
                                "ROLE_foo"),
                        new RequestAuthorizationContext(request));
        assertTrue(authorizationResult.isGranted());
    }

    @ParameterizedTest
    @ValueSource(strings = { "bar", "foo" })
    void authorizeHillaRoute_missingAllowedRole_notGranted(String allowedRole) {
        // The authority "foo" is not the role "foo", which is "ROLE_foo"
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(true);
        when(fileRouterRequestUtil.getAllowedAuthorities(request))
                .thenReturn(Set.of(allowedRole));
        var authorizationResult = requestUtil.authorizeHillaRoute(
                () -> new TestingAuthenticationToken("user", "pass", "foo"),
                new RequestAuthorizationContext(request));
        assertFalse(authorizationResult.isGranted());
    }

    @ParameterizedTest
    @CsvSource(value = { "CUSTOM_,foo,CUSTOM_foo,ROLE_foo",
            "CUSTOM_,CUSTOM_foo,CUSTOM_foo,ROLE_foo", "'',foo,foo,ROLE_foo",
            ",foo,ROLE_foo,foo" })
    void authorizeHillaRoute_configuredRolePrefix_used(String rolePrefix,
            String allowedRole, String grantedAuthority,
            String deniedAuthority) {
        MockHttpServletRequest request = createRequest("/hilla", null);
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(true);
        when(fileRouterRequestUtil.getAllowedAuthorities(request))
                .thenReturn(Set.of(allowedRole));
        // No prefix means no VaadinRolePrefixHolder bean at all
        requestUtil.setRolePrefixHolder(rolePrefix == null ? null
                : new VaadinRolePrefixHolder(rolePrefix));
        try {
            assertTrue(requestUtil
                    .authorizeHillaRoute(
                            () -> new TestingAuthenticationToken("user", "pass",
                                    grantedAuthority),
                            new RequestAuthorizationContext(request))
                    .isGranted());
            assertFalse(requestUtil
                    .authorizeHillaRoute(
                            () -> new TestingAuthenticationToken("user", "pass",
                                    deniedAuthority),
                            new RequestAuthorizationContext(request))
                    .isGranted());
        } finally {
            requestUtil.setRolePrefixHolder(rolePrefixHolder.getIfAvailable());
        }
    }

    @ParameterizedTest
    @CsvSource(value = { ",CUSTOM_foo,ROLE_foo,CUSTOM_",
            "ROLE_,ROLE_foo,CUSTOM_foo,ROLE_" })
    void authorizeHillaRoute_rolePrefixInFilterChain_usedWhenHolderIsNotSet(
            String holderPrefix, String grantedAuthority,
            String deniedAuthority, String expectedHolderPrefix) {
        // http.servletApi(s -> s.rolePrefix("CUSTOM_")) without a
        // GrantedAuthorityDefaults bean: the holder is not set before a Vaadin
        // request has run, but the request being authorized carries the
        // prefix. A holder that is already set is not overridden.
        var request = new HttpServletRequestWrapper(
                new SecurityContextHolderAwareRequestWrapper(
                        createRequest("/hilla", null),
                        new AuthenticationTrustResolverImpl(), "CUSTOM_"));
        when(fileRouterRequestUtil.isSecuredRoute(request)).thenReturn(true);
        when(fileRouterRequestUtil.getAllowedAuthorities(request))
                .thenReturn(Set.of("foo"));
        var holder = new VaadinRolePrefixHolder(holderPrefix);
        requestUtil.setRolePrefixHolder(holder);
        try {
            assertTrue(requestUtil
                    .authorizeHillaRoute(
                            () -> new TestingAuthenticationToken("user", "pass",
                                    grantedAuthority),
                            new RequestAuthorizationContext(request))
                    .isGranted());
            assertFalse(requestUtil
                    .authorizeHillaRoute(
                            () -> new TestingAuthenticationToken("user", "pass",
                                    deniedAuthority),
                            new RequestAuthorizationContext(request))
                    .isGranted());
            assertEquals(expectedHolderPrefix, holder.getRolePrefix());
        } finally {
            requestUtil.setRolePrefixHolder(rolePrefixHolder.getIfAvailable());
        }
    }
}
