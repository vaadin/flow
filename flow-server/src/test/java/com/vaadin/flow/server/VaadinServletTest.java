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

import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.ApplicationClassLoaderAccess;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.VaadinContextInitializer;
import com.vaadin.pro.licensechecker.BuildType;
import com.vaadin.pro.licensechecker.LicenseChecker;
import com.vaadin.pro.licensechecker.LicenseException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Isolated
class VaadinServletTest {

    private MockedStatic<LicenseChecker> licenseChecker;
    private final DeploymentConfiguration configuration = Mockito
            .mock(DeploymentConfiguration.class);

    @BeforeEach
    void setup() {
        licenseChecker = Mockito.mockStatic(LicenseChecker.class);
        Mockito.when(configuration.getInitParameters())
                .thenReturn(new Properties());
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
        VaadinServlet servlet = new VaadinServletWithConfiguration();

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
                VaadinServletService service = Mockito
                        .mock(VaadinServletService.class);
                Mockito.when(service.getDeploymentConfiguration())
                        .thenReturn(configuration);
                return service;
            }

            @Override
            protected StaticFileHandler createStaticFileHandler(
                    VaadinService servletService) {
                return Mockito.mock(StaticFileHandler.class);
            }

            @Override
            protected void servletInitialized() throws ServletException {
                called.set(true);
            }
        };

        ServletConfig config = mockConfig();
        ServletContext servletContext = config.getServletContext();
        Mockito.when(servletContext.getAttribute(Lookup.class.getName()))
                .thenReturn(Mockito.mock(Lookup.class));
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
                    VaadinSession.setCurrent(Mockito.mock(VaadinSession.class));
                }

                @Override
                protected VaadinServletService createServletService()
                        throws ServletException, ServiceException {
                    VaadinServletService service = Mockito
                            .mock(VaadinServletService.class);
                    VaadinService.setCurrent(service);
                    Mockito.when(service.getDeploymentConfiguration())
                            .thenReturn(configuration);
                    return service;
                }

                @Override
                protected StaticFileHandler createStaticFileHandler(
                        VaadinService servletService) {
                    return Mockito.mock(StaticFileHandler.class);
                }

                @Override
                protected void servletInitialized() throws ServletException {
                    UI.setCurrent(new UI());
                }
            };

            ServletConfig config = mockConfig();
            ServletContext servletContext = config.getServletContext();
            Mockito.when(servletContext.getAttribute(Lookup.class.getName()))
                    .thenReturn(Mockito.mock(Lookup.class));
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
                    VaadinService.setCurrent(Mockito.mock(VaadinService.class));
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
        VaadinServlet servlet = new VaadinServletWithConfiguration();

        ServletConfig config = mockConfig();
        ServletContext servletContext = config.getServletContext();
        ClassLoader loader = Mockito.mock(ClassLoader.class);
        Mockito.when(servletContext.getClassLoader()).thenReturn(loader);
        servlet.init(config);

        ArgumentCaptor<ApplicationClassLoaderAccess> captor = ArgumentCaptor
                .forClass(ApplicationClassLoaderAccess.class);
        Mockito.verify(servletContext).setAttribute(
                Mockito.eq(ApplicationClassLoaderAccess.class.getName()),
                captor.capture());

        ApplicationClassLoaderAccess access = captor.getValue();
        assertSame(loader, access.getClassloader());
    }

    @Test
    void init_contextInitializationIsExecuted() throws ServletException {
        VaadinServlet servlet = new VaadinServletWithConfiguration();

        ServletConfig config = mockConfig();
        ServletContext servletContext = config.getServletContext();
        ClassLoader loader = Mockito.mock(ClassLoader.class);

        VaadinContextInitializer initializer = Mockito
                .mock(VaadinContextInitializer.class);

        Mockito.when(servletContext
                .getAttribute(VaadinContextInitializer.class.getName()))
                .thenReturn(initializer);

        Mockito.when(servletContext.getClassLoader()).thenReturn(loader);
        servlet.init(config);

        Mockito.verify(initializer)
                .initialize(Mockito.any(VaadinContext.class));
    }

    @Test
    void init_initIsCalledAfterDestroy_passDifferentConfigInstance_servletIsInitialized()
            throws ServletException {
        VaadinServlet servlet = new VaadinServletWithConfiguration();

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
        VaadinServlet servlet = new VaadinServletWithConfiguration();

        ServletConfig config = mockConfig();

        servlet.init(config);

        servlet.destroy();

        assertNull(servlet.getServletConfig());
    }

    @Test
    void createStaticFileHandler_delegateToStaticFileHandlerFactory() {
        VaadinServlet servlet = new VaadinServletWithConfiguration();
        VaadinService service = Mockito.mock(VaadinService.class);
        VaadinContext context = Mockito.mock(VaadinContext.class);
        Mockito.when(service.getContext()).thenReturn(context);
        Lookup lookup = Mockito.mock(Lookup.class);
        Mockito.when(context.getAttribute(Lookup.class)).thenReturn(lookup);

        StaticFileHandlerFactory factory = Mockito
                .mock(StaticFileHandlerFactory.class);

        Mockito.when(lookup.lookup(StaticFileHandlerFactory.class))
                .thenReturn(factory);

        StaticFileHandler handler = Mockito.mock(StaticFileHandler.class);
        Mockito.when(factory.createHandler(service)).thenReturn(handler);

        StaticFileHandler result = servlet.createStaticFileHandler(service);

        Mockito.verify(factory).createHandler(service);
        assertSame(handler, result);
    }

    @Test
    void destroy_servletConfigAvailableInServbiceDestroy()
            throws ServletException {
        VaadinServletService service = Mockito.mock(VaadinServletService.class);
        Mockito.when(service.getDeploymentConfiguration())
                .thenReturn(configuration);
        VaadinServlet servlet = new VaadinServlet() {
            @Override
            public VaadinServletService getService() {
                return service;
            }
        };

        AtomicReference<ServletConfig> configDuringDestroy = new AtomicReference<>();
        Mockito.doAnswer(invocation -> {
            configDuringDestroy.set(servlet.getServletConfig());
            return null;
        }).when(service).destroy();

        ServletConfig config = mockConfig();

        servlet.init(config);

        servlet.destroy();

        assertSame(config, configDuringDestroy.get());
    }

    @Test
    void checkLicense_devMode_licenseIsChecked() throws ServletException {
        Mockito.when(configuration.isProductionMode()).thenReturn(false);
        triggerLicenseChecking();
        licenseChecker.verify(() -> LicenseChecker.checkLicense("flow",
                Version.getFullVersion(), BuildType.DEVELOPMENT));
    }

    @Test
    void checkLicense_devMode_invalidLicense_initFails() {
        Mockito.when(configuration.isProductionMode()).thenReturn(false);
        LicenseException licenseException = new LicenseException(
                "Invalid license");
        licenseChecker
                .when(() -> LicenseChecker.checkLicense("flow",
                        Version.getFullVersion(), BuildType.DEVELOPMENT))
                .thenThrow(licenseException);

        LicenseException exception = assertThrows(LicenseException.class,
                this::triggerLicenseChecking);
        assertSame(licenseException, exception);
    }

    @Test
    void checkLicense_productionMode_licenseNotChecked()
            throws ServletException {
        Mockito.when(configuration.isProductionMode()).thenReturn(true);
        triggerLicenseChecking();
        licenseChecker.verifyNoInteractions();
    }

    private ServletConfig mockConfig() {
        ServletConfig config = Mockito.mock(ServletConfig.class);
        ServletContext context = Mockito.mock(ServletContext.class);
        Mockito.when(config.getServletContext()).thenReturn(context);
        return config;
    }

    private void triggerLicenseChecking() throws ServletException {
        VaadinServlet vaadinServlet = new VaadinServletWithConfiguration() {
            @Override
            protected VaadinServletService createServletService() {
                VaadinServletService service = Mockito
                        .mock(VaadinServletService.class);
                Mockito.when(service.getDeploymentConfiguration())
                        .thenReturn(configuration);
                return service;
            }

            @Override
            protected StaticFileHandler createStaticFileHandler(
                    VaadinService vaadinService) {
                return Mockito.mock(StaticFileHandler.class);
            }
        };

        ServletConfig config = mockConfig();

        ServletContext servletContext = config.getServletContext();
        Lookup lookup = Mockito.mock(Lookup.class);
        Mockito.when(servletContext.getAttribute(Lookup.class.getName()))
                .thenReturn(lookup);

        vaadinServlet.init(config);
    }

    private class VaadinServletWithConfiguration extends VaadinServlet {
        @Override
        protected DeploymentConfiguration createDeploymentConfiguration() {
            return configuration;
        }
    }

    private HttpServletRequest createRequest(
            MockServletServiceSessionSetup mocks, String path) {
        HttpServletRequest httpServletRequest = Mockito
                .mock(HttpServletRequest.class);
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
