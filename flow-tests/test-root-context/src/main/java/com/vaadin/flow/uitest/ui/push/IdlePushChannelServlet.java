/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.push;

import jakarta.servlet.annotation.WebInitParam;
import jakarta.servlet.annotation.WebServlet;

import org.atmosphere.cpr.ApplicationConfig;

import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.uitest.servlet.ViewTestServlet;

/**
 * Servlet with short push idle timeouts, so that a test can let the push
 * connection idle past them in seconds instead of the default five minutes of
 * the websocket idle timeout.
 */
@WebServlet(urlPatterns = "/idle-push/*", asyncSupported = true, initParams = {
        @WebInitParam(name = ApplicationConfig.WEBSOCKET_IDLETIME, value = ""
                + IdlePushChannelServlet.IDLE_TIMEOUT_MS),
        @WebInitParam(name = InitParameters.SERVLET_PARAMETER_PUSH_SUSPEND_TIMEOUT_LONGPOLLING, value = ""
                + IdlePushChannelServlet.IDLE_TIMEOUT_MS) })
public class IdlePushChannelServlet extends ViewTestServlet {

    /**
     * Idle time after which the server closes a websocket push connection and
     * resumes a suspended long polling request.
     */
    public static final int IDLE_TIMEOUT_MS = 3000;
}
