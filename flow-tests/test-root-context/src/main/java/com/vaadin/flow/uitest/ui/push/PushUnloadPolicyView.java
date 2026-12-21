/*
 * Copyright (C) 2000-2024 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.push;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.annotation.WebFilter;
import javax.servlet.http.HttpServletResponse;

import java.io.IOException;

import com.vaadin.flow.router.Route;
import com.vaadin.flow.shared.ui.Transport;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

/**
 * Long polling push view served with the unload permissions policy blocked, as
 * Chromium-based browsers are rolling out by default.
 */
@CustomPush(transport = Transport.LONG_POLLING)
@Route(value = "com.vaadin.flow.uitest.ui.push.PushUnloadPolicyView", layout = ViewTestLayout.class)
public class PushUnloadPolicyView extends BasicPushLongPollingView {

    /**
     * Blocks unload listeners on the page of this view only, so that the rest
     * of the test views keep the browser default. The policy is set explicitly
     * because a browser driven by ChromeDriver does not block unload by
     * default.
     */
    @WebFilter("/view/com.vaadin.flow.uitest.ui.push.PushUnloadPolicyView")
    public static class UnloadPolicyFilter implements Filter {
        @Override
        public void init(FilterConfig filterConfig) {
        }

        @Override
        public void doFilter(ServletRequest request, ServletResponse response,
                FilterChain chain) throws IOException, ServletException {
            ((HttpServletResponse) response).setHeader("Permissions-Policy",
                    "unload=()");
            chain.doFilter(request, response);
        }

        @Override
        public void destroy() {
        }
    }
}
