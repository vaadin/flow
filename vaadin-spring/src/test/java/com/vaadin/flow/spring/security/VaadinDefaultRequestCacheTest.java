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

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import com.vaadin.flow.server.HandlerHelper.RequestType;
import com.vaadin.flow.spring.SpringBootAutoConfiguration;
import com.vaadin.flow.spring.SpringSecurityAutoConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@ExtendWith(SpringExtension.class)
@SpringBootTest()
@ContextConfiguration(classes = { SpringBootAutoConfiguration.class,
        SpringSecurityAutoConfiguration.class })
class VaadinDefaultRequestCacheTest {

    @Autowired
    VaadinDefaultRequestCache cache;
    @Autowired
    RequestUtil requestUtil;

    @Test
    void normalRouteRequestSaved() {
        HttpServletRequest request = RequestUtilTest
                .createRequest("/hello-world", null);
        HttpServletResponse response = createResponse();

        assertNull(cache.getRequest(request, response));
        cache.saveRequest(request, response);
        assertNotNull(cache.getRequest(request, response));
    }

    @Test
    void internalRequestsNotSaved() {
        HttpServletRequest request = RequestUtilTest.createRequest(null,
                RequestType.INIT);
        HttpServletResponse response = createResponse();
        assertTrue(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void serviceWorkerRequestNotSaved() {
        HttpServletRequest request = RequestUtilTest.createRequest("", null,
                Collections.singletonMap("Referer",
                        "https://labs.vaadin.com/business/sw.js"));
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void dotWellKnownPath_requestNotSaved() {
        HttpServletRequest request = RequestUtilTest.createRequest(
                "/.well-known/appspecific/com.chrome.devtools.json", null);
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void favicon_requestNotSaved() {
        HttpServletRequest request = RequestUtilTest
                .createRequest("/favicon.ico", null);
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void xhr_requestNotSaved() {
        HttpServletRequest request = RequestUtilTest.createRequest("/", null,
                Collections.singletonMap("X-Requested-With", "XMLHttpRequest"));
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void jsonRequest_requestNotSaved() {
        HttpServletRequest request = RequestUtilTest.createRequest("/", null,
                Collections.singletonMap(HttpHeaders.ACCEPT,
                        "application/json"));
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void imageRequest_requestNotSaved() {
        HttpServletRequest request = RequestUtilTest.createRequest("/", null,
                Map.of(HttpHeaders.ACCEPT,
                        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
                        "Sec-Fetch-Dest", "image", "Sec-Fetch-Mode",
                        "no-cors"));
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void scriptRequest_requestNotSaved() {
        HttpServletRequest request = RequestUtilTest.createRequest("/", null,
                Map.of(HttpHeaders.ACCEPT,
                        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
                        "Sec-Fetch-Dest", "script", "Sec-Fetch-Mode",
                        "no-cors"));
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void customMatchers_requestNotSaved() {
        cache.ignoreRequests(PathPatternRequestMatcher.withDefaults()
                .matcher("/dont-save/**"));
        HttpServletRequest request = RequestUtilTest
                .createRequest("/dont-save/me", null);
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @ParameterizedTest
    // "/error" is the path info for a servlet mapped to /*
    @ValueSource(strings = { "error", "/error" })
    void errorRequestNotSaved(String pathInfo) {
        HttpServletRequest request = RequestUtilTest.createRequest(pathInfo,
                null);
        HttpServletResponse response = createResponse();
        assertFalse(requestUtil.isFrameworkInternalRequest(request));
        cache.saveRequest(request, response);
        assertNull(cache.getRequest(request, response));
    }

    @Test
    void getRequest_uses_delegateRequestCache() throws Exception {
        HttpServletRequest request = RequestUtilTest
                .createRequest("/hello-world", null);
        HttpServletResponse response = createResponse();
        SavedRequest expectedSavedRequest = mock(SavedRequest.class);
        RequestCache delegateRequestCache = mock(RequestCache.class);
        doReturn(expectedSavedRequest).when(delegateRequestCache)
                .getRequest(request, response);
        cache.setDelegateRequestCache(delegateRequestCache);

        SavedRequest actualSavedRequest = cache.getRequest(request, response);
        verify(delegateRequestCache).getRequest(request, response);
        assertEquals(expectedSavedRequest, actualSavedRequest);

        cache.setDelegateRequestCache(new HttpSessionRequestCache());
    }

    @Test
    void getMatchingRequest_uses_delegateRequestCache() throws Exception {
        HttpServletRequest request = RequestUtilTest
                .createRequest("/hello-world", null);
        HttpServletResponse response = createResponse();
        HttpServletRequest expectedMachingRequest = RequestUtilTest
                .createRequest("", null);
        RequestCache delegateRequestCache = mock(RequestCache.class);
        doReturn(expectedMachingRequest).when(delegateRequestCache)
                .getMatchingRequest(request, response);
        cache.setDelegateRequestCache(delegateRequestCache);

        HttpServletRequest actualMatchingRequest = cache
                .getMatchingRequest(request, response);
        verify(delegateRequestCache).getMatchingRequest(request, response);
        assertEquals(expectedMachingRequest, actualMatchingRequest);

        cache.setDelegateRequestCache(new HttpSessionRequestCache());
    }

    @Test
    void saveRequest_uses_delegateRequestCache() throws Exception {
        HttpServletRequest request = RequestUtilTest
                .createRequest("/hello-world", null);
        HttpServletResponse response = createResponse();
        RequestCache delegateRequestCache = mock(RequestCache.class);
        cache.setDelegateRequestCache(delegateRequestCache);

        cache.saveRequest(request, response);
        verify(delegateRequestCache).saveRequest(request, response);

        cache.setDelegateRequestCache(new HttpSessionRequestCache());
    }

    @Test
    void removeRequest_uses_delegateRequestCache() throws Exception {
        HttpServletRequest request = RequestUtilTest
                .createRequest("/hello-world", null);
        HttpServletResponse response = createResponse();
        RequestCache delegateRequestCache = mock(RequestCache.class);
        cache.setDelegateRequestCache(delegateRequestCache);

        cache.removeRequest(request, response);
        verify(delegateRequestCache).removeRequest(request, response);

        cache.setDelegateRequestCache(new HttpSessionRequestCache());
    }

    private HttpServletResponse createResponse() {
        return mock(HttpServletResponse.class);
    }

}
