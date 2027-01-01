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

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.Instantiator;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.server.MockServletServiceSessionSetup.TestVaadinServletService;
import com.vaadin.flow.server.webcomponent.WebComponentConfigurationRegistry;
import com.vaadin.flow.theme.AbstractTheme;
import com.vaadin.tests.util.MockUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Test class for testing es6 resolution by browser capability. This is valid
 * only for bower mode where we need to decide ourselves.
 */
class VaadinServletServiceTest {

    private final class TestTheme implements AbstractTheme {
        @Override
        public String getBaseUrl() {
            return "/raw/";
        }

        @Override
        public String getThemeUrl() {
            return "/theme/";
        }
    }

    private MockServletServiceSessionSetup mocks;
    private TestVaadinServletService service;
    private VaadinServlet servlet;

    @BeforeEach
    void setup() throws Exception {
        mocks = new MockServletServiceSessionSetup();
        service = mocks.getService();

        servlet = mocks.getServlet();
    }

    @AfterEach
    void tearDown() {
        mocks.cleanup();
    }

    @Test
    void resolveNullThrows() {
        try {
            service.resolveResource(null);
            fail("null should not resolve");
        } catch (NullPointerException e) {
            assertEquals("Url cannot be null", e.getMessage());
        }
    }

    @Test
    void resolveResource() {
        assertEquals("", service.resolveResource(""));
        assertEquals("foo", service.resolveResource("foo"));
        assertEquals("/foo", service.resolveResource("context://foo"));
    }

    @Test
    void resolveResourceNPM_production() {
        mocks.setProductionMode(true);

        assertEquals("", service.resolveResource(""));
        assertEquals("foo", service.resolveResource("foo"));
        assertEquals("/foo", service.resolveResource("context://foo"));
    }

    @Test
    void getContextRootRelativePath_useVariousContextPathAndServletPathsAndPathInfo()
            throws Exception {
        String location;

        /* SERVLETS */
        // http://dummy.host:8080/contextpath/servlet
        // should return . (relative url resolving to /contextpath)
        location = testLocation("http://dummy.host:8080", "/contextpath",
                "/servlet", "");
        assertEquals("./../", location);

        // http://dummy.host:8080/contextpath/servlet/
        // should return ./.. (relative url resolving to /contextpath)
        location = testLocation("http://dummy.host:8080", "/contextpath",
                "/servlet", "/");
        assertEquals("./../", location);

        // http://dummy.host:8080/servlet
        // should return "."
        location = testLocation("http://dummy.host:8080", "", "/servlet", "");
        assertEquals("./../", location);

        // http://dummy.host/contextpath/servlet/extra/stuff
        // should return ./../.. (relative url resolving to /contextpath)
        location = testLocation("http://dummy.host", "/contextpath", "/servlet",
                "/extra/stuff");
        assertEquals("./../", location);

        // http://dummy.host/context/path/servlet/extra/stuff
        // should return ./../.. (relative url resolving to /context/path)
        location = testLocation("http://dummy.host", "/context/path",
                "/servlet", "/extra/stuff");
        assertEquals("./../", location);

    }

    @Test
    void init_classLoaderIsSetUsingServletContext() throws ServiceException {
        VaadinServlet vaadinServlet = mock(VaadinServlet.class);
        ServletContext context = mock(ServletContext.class);
        when(vaadinServlet.getServletContext()).thenReturn(context);
        Lookup lookup = mock(Lookup.class);
        when(context.getAttribute(Lookup.class.getName())).thenReturn(lookup);

        ClassLoader loader = mock(ClassLoader.class);
        when(context.getClassLoader()).thenReturn(loader);

        VaadinServletService servletService = new VaadinServletService(
                vaadinServlet, mocks.getDeploymentConfiguration()) {
            @Override
            protected Instantiator createInstantiator()
                    throws ServiceException {
                return mock(Instantiator.class);
            }

            @Override
            protected List<RequestHandler> createRequestHandlers()
                    throws ServiceException {
                return Collections.emptyList();
            }

            @Override
            protected List<SessionlessRequestHandler> createSessionlessRequestHandlers()
                    throws ServiceException {
                return Collections.emptyList();
            }
        };

        servletService.init();

        assertSame(loader, servletService.getClassLoader());
    }

    @Test
    void getPwaRegistry_servletInitialized_getsRegistry() {
        MockServletServiceSessionSetup.TestVaadinServlet vaadinServlet = spy(
                mocks.getServlet());
        // Restore original behavior of getServletContext
        when(vaadinServlet.getServletContext()).thenAnswer(
                i -> vaadinServlet.getServletConfig().getServletContext());
        VaadinServletService service = new VaadinServletService(vaadinServlet,
                mocks.getDeploymentConfiguration());
        assertNotNull(service.getPwaRegistry());
    }

    @Test
    void getPwaRegistry_servletNotInitialized_getsNull() {
        MockServletServiceSessionSetup.TestVaadinServlet vaadinServlet = spy(
                mocks.getServlet());
        // Restore original behavior of getServletContext
        when(vaadinServlet.getServletContext()).thenAnswer(
                i -> vaadinServlet.getServletConfig().getServletContext());
        VaadinServletService service = new VaadinServletService(vaadinServlet,
                mocks.getDeploymentConfiguration());
        vaadinServlet.destroy();
        assertNull(service.getPwaRegistry());
    }

    @Test
    void handleRequest_sessionlessHandler_handlesRequestWithoutSession()
            throws Exception {
        HttpServletRequest httpRequest = createRequest(
                "http://dummy.host:8080/", "/contextpath", "/servlet",
                "/resource");
        VaadinRequest request = servlet.createVaadinRequest(httpRequest);
        VaadinResponse response = mock(VaadinResponse.class);
        RequestHandler handler = mock(RequestHandler.class);
        SessionlessRequestHandler sessionlessHandler = mock(
                SessionlessRequestHandler.class);
        when(sessionlessHandler.handleRequest(request, response))
                .thenReturn(true);
        service.getRequestHandlers().clear();
        service.getRequestHandlers().add(handler);
        service.getSessionlessRequestHandlers().clear();
        service.getSessionlessRequestHandlers().add(sessionlessHandler);
        List<RequestEndedEvent> ended = new ArrayList<>();
        service.getEventBus().addListener(RequestEndedEvent.class, ended::add);

        service.handleRequest(request, response);

        verify(handler, never()).handleRequest(any(), any(), any());
        verify(httpRequest, never()).getSession();
        verify(httpRequest, never()).getSession(anyBoolean());
        assertFalse(ended.get(0).getHandler().isPresent());
        assertSame(sessionlessHandler,
                ended.get(0).getSessionlessHandler().orElseThrow());
        assertFalse(ended.get(0).getSession().isPresent());

        // A request it declines gets a session and reaches the other handlers
        when(sessionlessHandler.handleRequest(request, response))
                .thenReturn(false);
        when(handler.handleRequest(any(), any(), any())).thenReturn(true);

        service.handleRequest(request, response);

        verify(handler).handleRequest(notNull(), eq(request), eq(response));
        assertSame(handler, ended.get(1).getHandler().orElseThrow());
        assertFalse(ended.get(1).getSessionlessHandler().isPresent());

        // A handler that throws is named together with the failure
        VaadinRequest failingRequest = servlet
                .createVaadinRequest(createRequest("http://dummy.host:8080/",
                        "/contextpath", "/servlet", "/resource"));
        when(sessionlessHandler.handleRequest(failingRequest, response))
                .thenThrow(new IOException("BOOM!"));

        assertThrows(ServiceException.class,
                () -> service.handleRequest(failingRequest, response));

        RequestEndedEvent failed = ended.get(2);
        assertSame(sessionlessHandler,
                failed.getSessionlessHandler().orElseThrow());
        assertEquals("BOOM!", failed.getFailure().orElseThrow().getMessage());
        assertFalse(failed.getHandler().isPresent());
        assertFalse(failed.getSession().isPresent());
    }

    @ParameterizedTest
    @ValueSource(strings = { "handler", "handlerOutsideLock",
            "responseWriter" })
    void handleRequest_handlingFailsWithCurrentUI_errorHandlerSeesUIAndRequestEndDoesNot(
            String failingPart) throws Exception {
        List<UI> inInterceptor = new ArrayList<>();
        List<Boolean> lockedInInterceptor = new ArrayList<>();
        VaadinRequestInterceptor interceptor = mock(
                VaadinRequestInterceptor.class);
        doAnswer(invocation -> {
            inInterceptor.add(UI.getCurrent());
            lockedInInterceptor
                    .add(invocation.<VaadinSession> getArgument(2).hasLock());
            return null;
        }).when(interceptor).handleException(any(), any(), any(), any());
        setupWithRequestInterceptor(interceptor);
        CurrentInstance.clearAll();
        AtomicReference<UI> ui = new AtomicReference<>();
        List<UI> inErrorHandler = new ArrayList<>();
        List<Boolean> lockedInErrorHandler = new ArrayList<>();
        List<Throwable> errors = new ArrayList<>();
        service.getRequestHandlers().clear();
        service.getRequestHandlers()
                .add(new FailingUIRequestHandler(failingPart, session -> {
                    session.setErrorHandler(event -> {
                        inErrorHandler.add(UI.getCurrent());
                        lockedInErrorHandler.add(session.hasLock());
                        errors.add(event.getThrowable());
                    });
                    // Like VaadinService.findUI, sets the UI as current
                    ui.set(new MockUI(session));
                }));
        List<UI> inRequestEnd = new ArrayList<>();
        List<Exception> failures = new ArrayList<>();
        service.getEventBus().addListener(RequestEndedEvent.class, event -> {
            inRequestEnd.add(UI.getCurrent());
            failures.add(event.getFailure().orElseThrow());
        });

        assertThrows(ServiceException.class,
                () -> service.handleRequest(createVaadinRequest(),
                        mock(VaadinResponse.class)));

        assertEquals(List.of(ui.get()), inErrorHandler);
        assertEquals(List.of(true), lockedInErrorHandler);
        // Interceptors run before the error handler, unlocked and without UI
        assertEquals(Collections.singletonList(null), inInterceptor);
        assertEquals(List.of(false), lockedInInterceptor);
        assertEquals(Collections.singletonList(null), inRequestEnd);
        // The error handling and the event get the handler's own exception
        assertEquals(1, errors.size());
        assertEquals("BOOM", errors.get(0).getMessage());
        assertEquals(errors, failures);
    }

    private void setupWithRequestInterceptor(
            VaadinRequestInterceptor interceptor) throws Exception {
        mocks.cleanup();
        mocks = new MockServletServiceSessionSetup() {
            @Override
            public TestVaadinServlet createVaadinServlet() {
                return new TestVaadinServlet() {
                    @Override
                    public TestVaadinServletService createTestVaadinServletService() {
                        return new TestVaadinServletService(this,
                                getDeploymentConfiguration()) {
                            @Override
                            protected List<VaadinRequestInterceptor> createVaadinRequestInterceptors()
                                    throws ServiceException {
                                return Collections.singletonList(interceptor);
                            }
                        };
                    }
                };
            }
        };
        service = mocks.getService();
        servlet = mocks.getServlet();
    }

    private VaadinRequest createVaadinRequest() throws Exception {
        return servlet.createVaadinRequest(createRequest(
                "http://dummy.host:8080/", "/contextpath", "/servlet", "/"));
    }

    /*
     * Runs the given setup with the session locked, then fails in the given
     * part of the handling.
     */
    private static class FailingUIRequestHandler
            extends SynchronizedRequestHandler {
        private final String failingPart;
        private final SerializableConsumer<VaadinSession> setup;

        private FailingUIRequestHandler(String failingPart,
                SerializableConsumer<VaadinSession> setup) {
            this.failingPart = failingPart;
            this.setup = setup;
        }

        @Override
        public boolean isReadAndWriteOutsideSessionLock() {
            return !"handler".equals(failingPart);
        }

        @Override
        public boolean synchronizedHandleRequest(VaadinSession session,
                VaadinRequest request, VaadinResponse response) {
            setup.accept(session);
            throw new IllegalStateException("BOOM");
        }

        @Override
        public Optional<ResponseWriter> synchronizedHandleRequest(
                VaadinSession session, VaadinRequest request,
                VaadinResponse response, String requestBody) {
            setup.accept(session);
            if ("handlerOutsideLock".equals(failingPart)) {
                throw new IllegalStateException("BOOM");
            }
            return Optional.of(() -> {
                throw new IOException("BOOM");
            });
        }
    }

    @Test
    void handleRequest_webComponentScript_servedWithoutSession()
            throws Exception {
        WebComponentConfigurationRegistry registry = mock(
                WebComponentConfigurationRegistry.class);
        when(registry.hasConfigurations()).thenReturn(true);
        when(registry.getConfiguration("my-component"))
                .thenReturn(Optional.empty());
        when(mocks.getServletContext().getAttribute(
                WebComponentConfigurationRegistry.class.getName()))
                .thenReturn(registry);
        HttpServletRequest httpRequest = createRequest(
                "http://dummy.host:8080/", "/contextpath", "/servlet",
                "/web-component/my-component.js");
        VaadinResponse response = mock(VaadinResponse.class);
        // Handlers added through ServiceInitEvent come first
        RequestHandler customHandler = mock(RequestHandler.class);
        service.getRequestHandlers().add(0, customHandler);

        service.handleRequest(servlet.createVaadinRequest(httpRequest),
                response);

        verify(response).sendError(HttpStatusCode.NOT_FOUND.getCode(),
                "No web component for my-component");
        verify(customHandler, never()).handleRequest(any(), any(), any());
        verify(httpRequest, never()).getSession();
        verify(httpRequest, never()).getSession(anyBoolean());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "/contextpath" })
    void handleRequest_favicon_notFoundWithoutSession(String contextPath)
            throws Exception {
        HttpServletRequest httpRequest = createRequest("http://dummy.host:8080",
                contextPath, "", "/favicon.ico");
        VaadinResponse response = mock(VaadinResponse.class);
        // Handlers added through ServiceInitEvent come first
        RequestHandler customHandler = mock(RequestHandler.class);
        when(customHandler.handleRequest(any(), any(), any())).thenReturn(true);
        service.getRequestHandlers().add(0, customHandler);

        service.handleRequest(servlet.createVaadinRequest(httpRequest),
                response);

        verify(response).setStatus(HttpStatusCode.NOT_FOUND.getCode());
        verify(customHandler, never()).handleRequest(any(), any(), any());
        verify(httpRequest, never()).getSession();
        verify(httpRequest, never()).getSession(anyBoolean());
    }

    @Test
    void handleRequest_faviconBelowServletPath_passedToHandlers()
            throws Exception {
        HttpServletRequest httpRequest = createRequest("http://dummy.host:8080",
                "/contextpath", "/servlet", "/favicon.ico");
        VaadinResponse response = mock(VaadinResponse.class);
        RequestHandler customHandler = mock(RequestHandler.class);
        when(customHandler.handleRequest(any(), any(), any())).thenReturn(true);
        service.getRequestHandlers().add(0, customHandler);

        service.handleRequest(servlet.createVaadinRequest(httpRequest),
                response);

        verify(customHandler).handleRequest(notNull(), any(), eq(response));
        verify(response, never()).setStatus(HttpStatusCode.NOT_FOUND.getCode());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "/sw-runtime-resources-precache.js|application/javascript|js",
            "/manifest.webmanifest|application/manifest+json;charset=utf-8|{}",
            "/offline-stub.html|text/html|<html></html>",
            "/icons/icon.png|image/png|icon" })
    void handleRequest_pwaResource_servedWithoutSession(String pathInfo,
            String contentType, String expectedBody) throws Exception {
        PwaRegistry registry = mock(PwaRegistry.class);
        when(registry.getPwaConfiguration()).thenReturn(new PwaConfiguration(
                true, PwaConfiguration.DEFAULT_NAME, "PWA", "",
                PwaConfiguration.DEFAULT_BACKGROUND_COLOR,
                PwaConfiguration.DEFAULT_THEME_COLOR,
                PwaConfiguration.DEFAULT_ICON, PwaConfiguration.DEFAULT_PATH,
                PwaConfiguration.DEFAULT_OFFLINE_PATH,
                PwaConfiguration.DEFAULT_DISPLAY,
                PwaConfiguration.DEFAULT_START_URL, new String[] {}, false));
        when(registry.getRuntimeServiceWorkerJs(any())).thenReturn("js");
        when(registry.getManifestJson()).thenReturn("{}");
        when(registry.getOfflineHtml()).thenReturn("<html></html>");
        PwaIcon icon = mock(PwaIcon.class);
        when(icon.getRelHref()).thenReturn("/icons/icon.png");
        when(icon.getType()).thenReturn("image/png");
        doAnswer(invocation -> {
            invocation.<OutputStream> getArgument(0)
                    .write("icon".getBytes(StandardCharsets.UTF_8));
            return null;
        }).when(icon).write(any());
        when(registry.getIcons()).thenReturn(List.of(icon));
        when(mocks.getServletContext()
                .getAttribute(PwaRegistry.class.getName()))
                .thenReturn(registry);
        HttpServletRequest httpRequest = createRequest("http://dummy.host:8080",
                "", "", pathInfo);
        VaadinResponse response = mock(VaadinResponse.class);
        StringWriter body = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(body));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        when(response.getOutputStream()).thenReturn(bytes);
        // Handlers added through ServiceInitEvent come first
        RequestHandler customHandler = mock(RequestHandler.class);
        service.getRequestHandlers().add(0, customHandler);

        service.handleRequest(servlet.createVaadinRequest(httpRequest),
                response);

        assertEquals(expectedBody,
                body + bytes.toString(StandardCharsets.UTF_8));
        verify(response).setContentType(contentType);
        verify(customHandler, never()).handleRequest(any(), any(), any());
        verify(httpRequest, never()).getSession();
        verify(httpRequest, never()).getSession(anyBoolean());
    }

    private String testLocation(String base, String contextPath,
            String servletPath, String pathInfo) throws Exception {

        HttpServletRequest request = createNonIncludeRequest(base, contextPath,
                servletPath, pathInfo);

        VaadinServletService servletService = mock(VaadinServletService.class);
        doCallRealMethod().when(servletService)
                .getContextRootRelativePath(any());
        return servletService.getContextRootRelativePath(
                servlet.createVaadinRequest(request));
    }

    private HttpServletRequest createNonIncludeRequest(String base,
            String realContextPath, String realServletPath, String pathInfo)
            throws Exception {
        HttpServletRequest request = createRequest(base, realContextPath,
                realServletPath, pathInfo);
        when(request.getAttribute("jakarta.servlet.include.context_path"))
                .thenReturn(null);
        when(request.getAttribute("jakarta.servlet.include.servlet_path"))
                .thenReturn(null);

        return request;
    }

    /**
     * Creates a HttpServletRequest mock using the supplied parameters.
     *
     * @param base
     *            The base url, e.g. http://localhost:8080
     * @param contextPath
     *            The context path where the application is deployed, e.g.
     *            /mycontext
     * @param servletPath
     *            The servlet path to the servlet we are testing, e.g. /myapp
     * @param pathInfo
     *            Any text following the servlet path in the request, not
     *            including query parameters, e.g. /UIDL/
     * @return A mock HttpServletRequest object useful for testing
     * @throws MalformedURLException
     */
    private HttpServletRequest createRequest(String base, String contextPath,
            String servletPath, String pathInfo) throws MalformedURLException {
        URL url = new URL(base + contextPath + pathInfo);
        HttpServletRequest request = mock(HttpServletRequest.class);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("null.lock", new ReentrantLock()); // for session
        attributes.put("requestStartTime", System.currentTimeMillis()); // for
                                                                        // request
                                                                        // end
        when(request.isSecure())
                .thenReturn(url.getProtocol().equalsIgnoreCase("https"));
        when(request.getServerName()).thenReturn(url.getHost());
        when(request.getServerPort()).thenReturn(url.getPort());
        when(request.getRequestURI()).thenReturn(url.getPath());
        when(request.getContextPath()).thenReturn(contextPath);
        when(request.getPathInfo()).thenReturn(pathInfo);
        when(request.getServletPath()).thenReturn(servletPath);
        HttpSession session = mock(HttpSession.class);
        when(request.getSession()).thenReturn(session);
        when(request.getSession(anyBoolean())).thenReturn(session);
        stubSessionAttributes(session, attributes);
        stubAttributes(request, attributes);
        return request;
    }

    private static void stubSessionAttributes(HttpSession session,
            Map<String, Object> attributes) {
        when(session.getAttribute(anyString())).thenAnswer(
                invocation -> attributes.get(invocation.getArgument(0)));
        doAnswer(invocation -> attributes.put(invocation.getArgument(0),
                invocation.getArgument(1))).when(session)
                .setAttribute(anyString(), anyString());
    }

    private static void stubAttributes(HttpServletRequest request,
            Map<String, Object> attributes) {
        when(request.getAttribute(anyString())).thenAnswer(
                invocation -> attributes.get(invocation.getArgument(0)));
        doAnswer(invocation -> attributes.put(invocation.getArgument(0),
                invocation.getArgument(1))).when(request)
                .setAttribute(anyString(), any());
    }

    @Test
    void filtersAreCalledAndEventsFiredWhenHandlingARequest() throws Exception {
        setupWithRequestInterceptor(new MyRequestInterceptor());

        VaadinRequest request = servlet.createVaadinRequest(createRequest(
                "http://dummy.host:8080/", "/contextpath", "/servlet", "/"));
        VaadinResponse response = mock(VaadinResponse.class);
        service.getRequestHandlers().clear();
        RequestHandler handler = new ExceptionThrowingRequestHandler();
        service.getRequestHandlers().add(handler);
        List<RequestStartedEvent> started = new ArrayList<>();
        List<RequestEndedEvent> ended = new ArrayList<>();
        service.getEventBus().addListener(RequestStartedEvent.class,
                started::add);
        service.getEventBus().addListener(RequestEndedEvent.class, ended::add);

        try {
            service.handleRequest(request, response);
        } catch (ServiceException ex) {
            assertTrue(ex.getMessage().contains("BOOM!"),
                    "The exception was the one coming from RequestHandler");
        }

        assertEquals("true", request.getAttribute("started"),
                "Filter was called on request start");
        assertEquals("true", request.getAttribute("exception handled"),
                "Filter was called on exception handling without the session lock");
        assertEquals("true", request.getAttribute("ended"),
                "Filter was called in the finally block");

        assertEquals(1, started.size());
        assertSame(request, started.get(0).getRequest());
        assertEquals(1, ended.size());
        RequestEndedEvent end = ended.get(0);
        assertSame(request, end.getRequest());
        assertSame(response, end.getResponse().orElseThrow());
        assertSame(handler, end.getHandler().orElseThrow());
        assertEquals("BOOM!", end.getFailure().orElseThrow().getMessage());
        assertTrue(end.getSession().isPresent());
    }

    @Test
    void getStaticResource_jarUrlOnJetty12_returnsUrlInsteadOfThrowing(
            @TempDir Path tempDir) throws Exception {
        // Reproduces the regression caused by Jetty 12.1.9 where
        // ServletContext.getResource() returns a jar:file:... URL for
        // resources packaged inside a JAR (e.g. vaadinPush.js in flow-push).
        // Path.of(jar:URI) throws FileSystemNotFoundException because no
        // FileSystem has been opened for the JAR, and the existence check in
        // VaadinServletService.getStaticResource catches only
        // URISyntaxException, so the unchecked exception escapes and the
        // request fails with HTTP 500.
        String resourcePath = "META-INF/resources/VAADIN/static/push/vaadinPush.js";
        Path jarFile = tempDir
                .resolve("flow-push-" + UUID.randomUUID() + ".jar");
        try (JarOutputStream jar = new JarOutputStream(
                Files.newOutputStream(jarFile))) {
            jar.putNextEntry(new JarEntry(resourcePath));
            jar.write("// push".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }

        URL jarResourceUrl = URI
                .create("jar:" + jarFile.toUri() + "!/" + resourcePath).toURL();

        ServletContext servletContext = mock(ServletContext.class);
        when(servletContext.getServerInfo()).thenReturn("jetty/12.1.9");
        when(servletContext.getResource("/VAADIN/static/push/vaadinPush.js"))
                .thenReturn(jarResourceUrl);

        URL resolved = VaadinServletService.getStaticResource(servletContext,
                "/VAADIN/static/push/vaadinPush.js");

        assertNotNull(resolved,
                "An existing resource served from a JAR by Jetty 12 must be returned, "
                        + "not lost to FileSystemNotFoundException");
        assertEquals(jarResourceUrl, resolved);
    }

    static class ExceptionThrowingRequestHandler implements RequestHandler {

        @Override
        public boolean handleRequest(VaadinSession session,
                VaadinRequest request, VaadinResponse response)
                throws IOException {
            throw new IllegalStateException("BOOM!");
        }
    }

    static class MyRequestInterceptor implements VaadinRequestInterceptor {

        @Override
        public void requestStart(VaadinRequest request,
                VaadinResponse response) {
            request.setAttribute("started", "true");
            // An exception thrown here will not be caught by other methods of
            // the filter!
        }

        @Override
        public void handleException(VaadinRequest request,
                VaadinResponse response, VaadinSession vaadinSession,
                Exception t) {
            if (t instanceof IllegalStateException ex) {
                assertEquals("BOOM!", ex.getMessage());
                request.setAttribute("exception handled",
                        String.valueOf(!vaadinSession.hasLock()));
                return;
            }
            throw new AssertionError(
                    "Invalid exception thrown. Wanted <IllegalStateException> got <"
                            + t.getClass() + ">",
                    t);
        }

        @Override
        public void requestEnd(VaadinRequest request, VaadinResponse response,
                VaadinSession session) {
            request.setAttribute("ended", "true");
        }
    }
}
