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

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.ApplicationClassLoaderAccess;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.VaadinContextInitializer;
import com.vaadin.pro.licensechecker.LicenseChecker;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Isolated
class VaadinServletTest {

    private MockedStatic<LicenseChecker> licenseChecker;
    private final DeploymentConfiguration configuration = mock(
            DeploymentConfiguration.class);

    @BeforeEach
    void setup() {
        licenseChecker = mockStatic(LicenseChecker.class);
        when(configuration.getInitParameters()).thenReturn(new Properties());
    }

    @AfterEach
    void cleanup() {
        licenseChecker.close();
    }

    @Test
    void testGetLastPathParameter() {
        assertEquals("",
                VaadinServlet.getLastPathParameter("http://myhost.com"));
        assertEquals(";a",
                VaadinServlet.getLastPathParameter("http://myhost.com;a"));
        assertEquals("",
                VaadinServlet.getLastPathParameter("http://myhost.com/hello"));
        assertEquals(";b=c", VaadinServlet
                .getLastPathParameter("http://myhost.com/hello;b=c"));
        assertEquals("",
                VaadinServlet.getLastPathParameter("http://myhost.com/hello/"));
        assertEquals("", VaadinServlet
                .getLastPathParameter("http://myhost.com/hello;a/"));
        assertEquals("", VaadinServlet
                .getLastPathParameter("http://myhost.com/hello;a=1/"));
        assertEquals(";b", VaadinServlet
                .getLastPathParameter("http://myhost.com/hello/;b"));
        assertEquals(";b=1", VaadinServlet
                .getLastPathParameter("http://myhost.com/hello/;b=1"));
        assertEquals(";b=1,c=2", VaadinServlet
                .getLastPathParameter("http://myhost.com/hello/;b=1,c=2"));
        assertEquals("", VaadinServlet
                .getLastPathParameter("http://myhost.com/hello/;b=1,c=2/"));
        assertEquals("", VaadinServlet
                .getLastPathParameter("http://myhost.com/a;hello/;a/"));
        assertEquals("", VaadinServlet
                .getLastPathParameter("http://myhost.com/a;hello/;a=1/"));
        assertEquals(";b", VaadinServlet
                .getLastPathParameter("http://myhost.com/a;hello/;b"));
        assertEquals(";b=1", VaadinServlet
                .getLastPathParameter("http://myhost.com/a;hello/;b=1"));
        assertEquals(";b=1,c=2", VaadinServlet
                .getLastPathParameter("http://myhost.com/a;hello/;b=1,c=2"));
        assertEquals("", VaadinServlet
                .getLastPathParameter("http://myhost.com/a;hello/;b=1,c=2/"));
    }

    @Test
    void init_superInitCalledOnce() throws ServletException {
        AtomicBoolean called = new AtomicBoolean();
        VaadinServlet servlet = new VaadinServlet() {

            @Override
            public void init() throws ServletException {
                assertFalse(called.get());
                called.set(true);
            }
        };

        ServletConfig config = mockConfig();
        servlet.init(config);

        assertTrue(called.get());

        servlet.init(config);

        assertSame(config, servlet.getServletConfig());
    }

    @Test
    void init_passDifferentConfigInstance_throws() throws ServletException {
        VaadinServlet servlet = new VaadinServlet();

        ServletConfig config = mockConfig();
        servlet.init(config);

        assertThrows(IllegalArgumentException.class,
                () -> servlet.init(mockConfig()));
    }

    @Test
    void init_noLookup_servletIsNotInitialized() throws ServletException {
        AtomicBoolean called = new AtomicBoolean();
        VaadinServlet servlet = new VaadinServlet() {

            @Override
            protected void servletInitialized() throws ServletException {
                called.set(true);
            }
        };

        ServletConfig config = mockConfig();
        servlet.init(config);

        assertFalse(called.get());
    }

    @Test
    void init_contextHasLookup_servletIsInitialized() throws ServletException {
        AtomicBoolean called = new AtomicBoolean();
        VaadinServlet servlet = new VaadinServlet() {

            @Override
            protected VaadinServletService createServletService()
                    throws ServletException, ServiceException {
                VaadinServletService service = mock(VaadinServletService.class);
                when(service.getDeploymentConfiguration())
                        .thenReturn(configuration);
                return service;
            }

            @Override
            protected StaticFileHandler createStaticFileHandler(
                    VaadinService servletService) {
                return mock(StaticFileHandler.class);
            }

            @Override
            protected void servletInitialized() throws ServletException {
                called.set(true);
            }
        };

        ServletConfig config = mockConfig();
        ServletContext servletContext = config.getServletContext();
        when(servletContext.getAttribute(Lookup.class.getName()))
                .thenReturn(mock(Lookup.class));
        servlet.init(config);

        assertTrue(called.get());
    }

    @Test
    void init_initServlet_CurrentInstanceClearAllIsCalled()
            throws ServletException {
        try {
            VaadinServlet servlet = new VaadinServlet() {

                @Override
                public void init() throws ServletException {
                    VaadinSession.setCurrent(mock(VaadinSession.class));
                }

                @Override
                protected VaadinServletService createServletService()
                        throws ServletException, ServiceException {
                    VaadinServletService service = mock(
                            VaadinServletService.class);
                    VaadinService.setCurrent(service);
                    when(service.getDeploymentConfiguration())
                            .thenReturn(configuration);
                    return service;
                }

                @Override
                protected StaticFileHandler createStaticFileHandler(
                        VaadinService servletService) {
                    return mock(StaticFileHandler.class);
                }

                @Override
                protected void servletInitialized() throws ServletException {
                    UI.setCurrent(new UI());
                }
            };

            ServletConfig config = mockConfig();
            ServletContext servletContext = config.getServletContext();
            when(servletContext.getAttribute(Lookup.class.getName()))
                    .thenReturn(mock(Lookup.class));
            servlet.init(config);

            assertNull(VaadinService.getCurrent());
            assertNull(UI.getCurrent());
            assertNull(VaadinSession.getCurrent());
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @Test
    void init_initOnlyConfig_CurrentInstanceClearAllIsCalled()
            throws ServletException {
        try {
            VaadinServlet servlet = new VaadinServlet() {

                @Override
                public void init() throws ServletException {
                    VaadinService.setCurrent(mock(VaadinService.class));
                }

            };

            ServletConfig config = mockConfig();
            servlet.init(config);

            assertNull(VaadinService.getCurrent());
        } finally {
            CurrentInstance.clearAll();
        }
    }

    @Test
    void init_appClassLoaderIsSet() throws ServletException {
        VaadinServlet servlet = new VaadinServlet();

        ServletConfig config = mockConfig();
        ServletContext servletContext = config.getServletContext();
        ClassLoader loader = mock(ClassLoader.class);
        when(servletContext.getClassLoader()).thenReturn(loader);
        servlet.init(config);

        ArgumentCaptor<ApplicationClassLoaderAccess> captor = ArgumentCaptor
                .forClass(ApplicationClassLoaderAccess.class);
        verify(servletContext).setAttribute(
                eq(ApplicationClassLoaderAccess.class.getName()),
                captor.capture());

        ApplicationClassLoaderAccess access = captor.getValue();
        assertSame(loader, access.getClassloader());
    }

    @Test
    void init_contextInitializationIsExecuted() throws ServletException {
        VaadinServlet servlet = new VaadinServlet();

        ServletConfig config = mockConfig();
        ServletContext servletContext = config.getServletContext();
        ClassLoader loader = mock(ClassLoader.class);

        VaadinContextInitializer initializer = mock(
                VaadinContextInitializer.class);

        when(servletContext
                .getAttribute(VaadinContextInitializer.class.getName()))
                .thenReturn(initializer);

        when(servletContext.getClassLoader()).thenReturn(loader);
        servlet.init(config);

        verify(initializer).initialize(any(VaadinContext.class));
    }

    @Test
    void init_initIsCalledAfterDestroy_passDifferentConfigInstance_servletIsInitialized()
            throws ServletException {
        VaadinServlet servlet = new VaadinServlet();

        ServletConfig config = mockConfig();

        servlet.init(config);

        assertSame(config, servlet.getServletConfig());

        servlet.destroy();

        ServletConfig newConfig = mockConfig();
        servlet.init(newConfig);
        assertSame(newConfig, servlet.getServletConfig());
    }

    @Test
    void destroy_servletIsInitializedBeforeDestroy_servletConfigIsNullAfterDestroy()
            throws ServletException {
        VaadinServlet servlet = new VaadinServlet();

        ServletConfig config = mockConfig();

        servlet.init(config);

        servlet.destroy();

        assertNull(servlet.getServletConfig());
    }

    @Test
    void init_firstServletInContext_registeredUntilDestroyed()
            throws ServletException {
        ServletContext servletContext = mockContextWithAttributes();
        VaadinServletContext vaadinContext = new VaadinServletContext(
                servletContext);
        VaadinServlet first = createServletWithService();
        VaadinServlet second = createServletWithService();

        first.init(mockConfig(servletContext));
        second.init(mockConfig(servletContext));
        assertSame(first, vaadinContext.getAttribute(VaadinServlet.class));

        second.destroy();
        assertSame(first, vaadinContext.getAttribute(VaadinServlet.class));

        first.destroy();
        assertNull(vaadinContext.getAttribute(VaadinServlet.class));
    }

    @Test
    void destroy_servletNotInitialized_doesNotThrow() {
        assertDoesNotThrow(new VaadinServlet()::destroy);
    }

    @Test
    void createStaticFileHandler_delegateToStaticFileHandlerFactory() {
        VaadinServlet servlet = new VaadinServlet();
        VaadinService service = mock(VaadinService.class);
        VaadinContext context = mock(VaadinContext.class);
        when(service.getContext()).thenReturn(context);
        Lookup lookup = mock(Lookup.class);
        when(context.getAttribute(Lookup.class)).thenReturn(lookup);

        StaticFileHandlerFactory factory = mock(StaticFileHandlerFactory.class);

        when(lookup.lookup(StaticFileHandlerFactory.class)).thenReturn(factory);

        StaticFileHandler handler = mock(StaticFileHandler.class);
        when(factory.createHandler(service)).thenReturn(handler);

        StaticFileHandler result = servlet.createStaticFileHandler(service);

        verify(factory).createHandler(service);
        assertSame(handler, result);
    }

    @Test
    void destroy_servletConfigAvailableInServbiceDestroy()
            throws ServletException {
        VaadinServletService service = mock(VaadinServletService.class);
        VaadinServlet servlet = new VaadinServlet() {
            @Override
            public VaadinServletService getService() {
                return service;
            }
        };

        AtomicReference<ServletConfig> configDuringDestroy = new AtomicReference<>();
        doAnswer(invocation -> {
            configDuringDestroy.set(servlet.getServletConfig());
            return null;
        }).when(service).destroy();

        ServletConfig config = mockConfig();

        servlet.init(config);

        servlet.destroy();

        assertSame(config, configDuringDestroy.get());
    }

    private ServletConfig mockConfig() {
        return mockConfig(mock(ServletContext.class));
    }

    private ServletConfig mockConfig(ServletContext context) {
        ServletConfig config = mock(ServletConfig.class);
        when(config.getServletContext()).thenReturn(context);
        return config;
    }

    private static ServletContext mockContextWithAttributes() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(Lookup.class.getName(), mock(Lookup.class));
        ServletContext context = mock(ServletContext.class);
        when(context.getAttribute(anyString()))
                .thenAnswer(invocation -> attributes
                        .get(invocation.<String> getArgument(0)));
        doAnswer(invocation -> attributes.put(invocation.getArgument(0),
                invocation.getArgument(1))).when(context)
                .setAttribute(anyString(), any());
        doAnswer(invocation -> attributes.remove(invocation.getArgument(0)))
                .when(context).removeAttribute(anyString());
        return context;
    }

    private VaadinServlet createServletWithService() {
        return new VaadinServlet() {
            @Override
            protected VaadinServletService createServletService() {
                VaadinServletService service = mock(VaadinServletService.class);
                when(service.getDeploymentConfiguration())
                        .thenReturn(configuration);
                return service;
            }

            @Override
            protected StaticFileHandler createStaticFileHandler(
                    VaadinService servletService) {
                return mock(StaticFileHandler.class);
            }
        };
    }

    private HttpServletRequest createRequest(
            MockServletServiceSessionSetup mocks, String path) {
        HttpServletRequest httpServletRequest = mock(HttpServletRequest.class);
        return new VaadinServletRequest(httpServletRequest,
                mocks.getService()) {
            @Override
            public String getPathInfo() {
                return path;
            }

            @Override
            public String getServletPath() {
                return "";
            }

            @Override
            public ServletContext getServletContext() {
                return mocks.getServletContext();
            }
        };
    }
}
