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

import jakarta.servlet.http.HttpServletRequest;

import java.util.Collections;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.vaadin.flow.server.HandlerHelper.RequestType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HandlerHelperTest {

    private HttpServletRequest createRequest(String pathInfo,
            RequestType type) {
        return createRequest(pathInfo,
                type == null ? null : type.getIdentifier());
    }

    private HttpServletRequest createRequest(String pathInfo,
            String typeString) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        if ("".equals(pathInfo)) {
            pathInfo = null;
        }

        when(request.getPathInfo()).thenReturn(pathInfo);
        when(request.getParameter("v-r")).thenReturn(typeString);
        return request;
    }

    @Test
    void isFrameworkInternalRequest_validType_nullPathInfo() {
        HttpServletRequest request = createRequest(null, RequestType.INIT);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*", request));
        assertFalse(
                HandlerHelper.isFrameworkInternalRequest("/foo/*", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/foo", request));
    }

    @Test
    void isFrameworkInternalRequest_validType_emptyPathinfo() {
        HttpServletRequest request = createRequest("", RequestType.INIT);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/foo", request));
        assertFalse(
                HandlerHelper.isFrameworkInternalRequest("/foo/*", request));
    }

    @Test
    void isFrameworkInternalRequest_validType_slashPathinfo() {
        // This is how requests to /vaadinServlet/ are interpreted
        HttpServletRequest request = createRequest("/", RequestType.INIT);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/foo", request));
        assertFalse(
                HandlerHelper.isFrameworkInternalRequest("/foo/*", request));
    }

    @Test
    void isFrameworkInternalRequest_unknownType() {
        HttpServletRequest request = createRequest(null, "unknown");

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/foo", request));
        assertFalse(
                HandlerHelper.isFrameworkInternalRequest("/foo/*", request));

    }

    @Test
    void isFrameworkInternalRequest_noType() {
        HttpServletRequest request = createRequest(null, (RequestType) null);

        assertFalse(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/*", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/foo", request));
        assertFalse(
                HandlerHelper.isFrameworkInternalRequest("/foo/*", request));

    }

    @Test
    void isFrameworkInternalRequest_validType_withPath() {
        HttpServletRequest request = createRequest("hello", RequestType.INIT);

        assertFalse(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/*", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("/foo", request));
        assertFalse(
                HandlerHelper.isFrameworkInternalRequest("/foo/*", request));
        assertTrue(HandlerHelper.isFrameworkInternalRequest("/hello", request));
        assertTrue(
                HandlerHelper.isFrameworkInternalRequest("/hello/*", request));
    }

    @Test
    void isFrameworkInternalRequest_validType_withServletMappingAndPath() {
        HttpServletRequest request = createRequest("", RequestType.INIT);
        when(request.getServletPath()).thenReturn("/servlet");

        assertFalse(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertFalse(HandlerHelper.isFrameworkInternalRequest("", request));
        assertTrue(
                HandlerHelper.isFrameworkInternalRequest("/servlet", request));
    }

    @Test
    void isFrameworkInternalRequest_noType_withServletMappingAndPath() {
        HttpServletRequest request = createRequest("/", (RequestType) null);
        when(request.getServletPath()).thenReturn("/servlet");

        assertFalse(HandlerHelper.isFrameworkInternalRequest("/", request));
        assertFalse(
                HandlerHelper.isFrameworkInternalRequest("/servlet", request));
    }

    @Test
    void isFrameworkInternalRequest_vaadinRequest_servletRoot() {
        VaadinRequest request = createVaadinRequest("", "/*", RequestType.INIT);

        assertTrue(BootstrapHandler.isFrameworkInternalRequest(request));
    }

    @Test
    void isFrameworkInternalRequest_vaadinRequest_servletRoot_noType() {
        VaadinRequest request = createVaadinRequest("", "/*", null);

        assertFalse(BootstrapHandler.isFrameworkInternalRequest(request));
    }

    @Test
    void isFrameworkInternalRequest_vaadinRequest_pathInsideServlet() {
        VaadinRequest request = createVaadinRequest("/foo", "/*",
                RequestType.INIT);

        assertFalse(BootstrapHandler.isFrameworkInternalRequest(request));
    }

    @Test
    void isFrameworkInternalRequest_vaadinRequest_pathInsideServlet_noType() {
        VaadinRequest request = createVaadinRequest("/foo", "/*", null);

        assertFalse(BootstrapHandler.isFrameworkInternalRequest(request));
    }

    @Test
    void isFrameworkInternalRequest_vaadinRequest_nonRootServlet() {
        VaadinRequest request = createVaadinRequest("", "/myservlet/",
                RequestType.INIT);

        assertTrue(BootstrapHandler.isFrameworkInternalRequest(request));
    }

    @Test
    void isFrameworkInternalRequest_vaadinRequest_nonRootServlet_pathInsideServlet() {
        VaadinRequest request = createVaadinRequest("/hello", "/myservlet",
                null);

        assertFalse(BootstrapHandler.isFrameworkInternalRequest(request));
    }

    @Test
    void isFrameworkInternalRequest_uploadUrl() {
        VaadinServletRequest request = createVaadinRequest(
                "VAADIN/dynamic/resource/1/e83d6b6d-2b75-4960-8922-5431f4a23e49/upload",
                "", null);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*",
                request.getHttpServletRequest()));
    }

    @Test
    void isFrameworkInternalRequest_dynamicResourceUrl_withoutPostfix() {
        // Test for ElementRequestHandler requests without URL postfix
        VaadinServletRequest request = createVaadinRequest(
                "VAADIN/dynamic/resource/1/e83d6b6d-2b75-4960-8922-5431f4a23e49/",
                "", null);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*",
                request.getHttpServletRequest()));
    }

    @Test
    void isFrameworkInternalRequest_dynamicResourceUrl_withCustomPostfix() {
        // Test for ElementRequestHandler requests with custom postfix
        VaadinServletRequest request = createVaadinRequest(
                "VAADIN/dynamic/resource/1/e83d6b6d-2b75-4960-8922-5431f4a23e49/custom.pdf",
                "", null);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*",
                request.getHttpServletRequest()));
    }

    @Test
    void isFrameworkInternalRequest_hillaPushUrl() {
        VaadinServletRequest request = createVaadinRequest("HILLA/push", "",
                null);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*",
                request.getHttpServletRequest()));
    }

    @Test
    void isFrameworkInternalRequest_vaadinServletMapping_hillaPushUrl() {
        VaadinServletRequest request = createVaadinRequest("HILLA/push", "",
                null);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/ui/*",
                request.getHttpServletRequest()));
    }

    @Test
    void isFrameworkInternalRequest_flowPushUrl() {
        VaadinServletRequest request = createVaadinRequest("VAADIN/push", "",
                RequestType.PUSH);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*",
                request.getHttpServletRequest()));
    }

    @Test
    void isFrameworkInternalRequest_vaadinServletMapping_flowPushUrl() {
        VaadinServletRequest request = createVaadinRequest("/VAADIN/push",
                "/ui", RequestType.PUSH);

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/ui/*",
                request.getHttpServletRequest()));
    }

    @ParameterizedTest
    @CsvSource({
            "/VAADIN/dynamic/resource/1/e83d6b6d-2b75-4960-8922-5431f4a23e49/upload,",
            "/VAADIN/dynamic/resource/1/e83d6b6d-2b75-4960-8922-5431f4a23e49/custom.pdf,",
            "/VAADIN/dynamic/resource/1/e83d6b6d-2b75-4960-8922-5431f4a23e49/,",
            "/VAADIN/push,push", "/HILLA/push," })
    void isFrameworkInternalRequest_rootServlet_pathInfoWithLeadingSlash(
            String pathInfo, String requestType) {
        // A servlet mapped to /* has an empty servlet path and the whole path
        // in the path info, starting with a slash
        HttpServletRequest request = createRequest(pathInfo, requestType);
        when(request.getServletPath()).thenReturn("");

        assertTrue(HandlerHelper.isFrameworkInternalRequest("/*", request));
    }

    @ParameterizedTest
    @CsvSource({ "'',/foo,foo", "/servlet,/foo,servlet/foo", "/foo,,foo",
            "'',/,''" })
    void getRequestPathInsideContext_noLeadingSlash(String servletPath,
            String pathInfo, String expected) {
        HttpServletRequest request = createRequest(pathInfo,
                (RequestType) null);
        when(request.getServletPath()).thenReturn(servletPath);

        assertEquals(expected,
                HandlerHelper.getRequestPathInsideContext(request));
    }

    @Test
    void isFrameworkInternalRequest_fakeUploadUrl() {
        VaadinServletRequest request = createVaadinRequest(
                "VAADIN/dynamic/resource/../../../upload", "", null);

        assertFalse(HandlerHelper.isFrameworkInternalRequest("/*",
                request.getHttpServletRequest()));
    }

    @Test
    void isFrameworkInternalRequest_staticFileUrl() {
        VaadinServletRequest request = createVaadinRequest(
                "VAADIN/static/file.png", "", null);

        assertFalse(HandlerHelper.isFrameworkInternalRequest("/*",
                request.getHttpServletRequest()));
    }

    @Test
    void getPathIfInsideServlet_default_servlet() {
        String servletMapping = "/*";
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, ""));
        assertEquals(Optional.of("/"),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/"));
        assertEquals(Optional.of("foo"),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "foo"));
        assertEquals(Optional.of("/foo"),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/foo"));
    }

    @Test
    void getPathIfInsideServlet_root_only_servlet() {
        String servletMapping = "";
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, ""));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/"));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "foo"));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/foo"));
    }

    @Test
    void getPathIfInsideServlet_all_urls_servlet() {
        String servletMapping = "/";
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, ""));
        assertEquals(Optional.of("/"),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/"));
        assertEquals(Optional.of("foo"),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "foo"));
        assertEquals(Optional.of("/foo"),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/foo"));
    }

    @Test
    void getPathIfInsideServlet_sevlet_using_single_path() {
        String servletMapping = "/foo";
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, ""));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "bar"));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/bar"));
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "foo"));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "foo/"));
        assertEquals(Optional.empty(), HandlerHelper
                .getPathIfInsideServlet(servletMapping, "foo/bar"));
    }

    @Test
    void getPathIfInsideServlet_sevlet_with_context_path() {
        String servletMapping = "/foo/*";
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, ""));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "bar"));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/bar"));
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "foo"));
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "foo/"));
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/foo"));
        assertEquals(Optional.empty(),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/foos"));
        assertEquals(Optional.empty(), HandlerHelper
                .getPathIfInsideServlet(servletMapping, "/foos/bar"));
        assertEquals(Optional.of(""),
                HandlerHelper.getPathIfInsideServlet(servletMapping, "/foo/"));
        assertEquals(Optional.of("bar"), HandlerHelper
                .getPathIfInsideServlet(servletMapping, "/foo/bar"));
    }

    private VaadinServletRequest createVaadinRequest(String requestPath,
            String servletPath, RequestType type) {
        HttpServletRequest servletRequest = createRequest(requestPath, type);
        if (servletPath.equals("/*")) {
            // This is what the spec says
            // HttpServletRequest#getServletPath
            servletPath = "";
        }
        when(servletRequest.getServletPath()).thenReturn(servletPath);
        return new VaadinServletRequest(servletRequest,
                mock(VaadinServletService.class));
    }

    @Test
    void publicResources() {
        Set<String> expected = new HashSet<>();
        expected.add("/manifest.webmanifest");
        expected.add("/sw.js");
        expected.add("/sw-runtime-resources-precache.js");
        expected.add("/offline.html");
        expected.add("/offline-stub.html");
        expected.add("/icons/icon.png");
        expected.add("/icons/icon-144x144.png");
        expected.add("/icons/icon-192x192.png");
        expected.add("/icons/icon-512x512.png");
        expected.add("/icons/icon-16x16.png");
        expected.add("/icons/icon-32x32.png");
        expected.add("/icons/icon-96x96.png");
        expected.add("/icons/icon-180x180.png");
        expected.add("/icons/icon-2048x2732.png");
        expected.add("/icons/icon-2732x2048.png");
        expected.add("/icons/icon-1668x2388.png");
        expected.add("/icons/icon-2388x1668.png");
        expected.add("/icons/icon-1668x2224.png");
        expected.add("/icons/icon-2224x1668.png");
        expected.add("/icons/icon-1620x2160.png");
        expected.add("/icons/icon-2160x1620.png");
        expected.add("/icons/icon-1536x2048.png");
        expected.add("/icons/icon-2048x1536.png");
        expected.add("/icons/icon-1284x2778.png");
        expected.add("/icons/icon-2778x1284.png");
        expected.add("/icons/icon-1170x2532.png");
        expected.add("/icons/icon-2532x1170.png");
        expected.add("/icons/icon-1125x2436.png");
        expected.add("/icons/icon-2436x1125.png");
        expected.add("/icons/icon-1242x2688.png");
        expected.add("/icons/icon-2688x1242.png");
        expected.add("/icons/icon-828x1792.png");
        expected.add("/icons/icon-1792x828.png");
        expected.add("/icons/icon-1242x2208.png");
        expected.add("/icons/icon-2208x1242.png");
        expected.add("/icons/icon-750x1334.png");
        expected.add("/icons/icon-1334x750.png");
        expected.add("/icons/icon-640x1136.png");
        expected.add("/icons/icon-1136x640.png");
        expected.add("/styles.css");
        expected.add("/themes/**");
        expected.add("/assets/**");

        Set<String> actual = new HashSet<>();
        Collections.addAll(actual, HandlerHelper.getPublicResources());
        assertEquals(expected, actual);

        Set<String> expectedRoot = Set.of("/favicon.ico", "/aura/**",
                "/lumo/**");

        Set<String> actualRoot = new HashSet<>();
        Collections.addAll(actualRoot, HandlerHelper.getPublicResourcesRoot());
        assertEquals(expectedRoot, actualRoot);
    }
}
