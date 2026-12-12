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

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.Servlet;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

import org.slf4j.LoggerFactory;
import org.springframework.util.ClassUtils;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.Controller;

/**
 * Passes the requests that no other Spring MVC handler takes to the root mapped
 * {@link SpringServlet}.
 * <p>
 * The servlet is called directly instead of forwarding the request to it. A
 * forward dispatches the request a second time through the container and the
 * filters mapped to forwards, and Tomcat 11 ends a forwarded response past the
 * response wrappers of earlier filters, which drops the headers they write.
 * <p>
 * The servlet stays registered with the container so that push and the
 * bootstrap code find it, and it registers itself here when the container
 * initializes it. Until then, for a servlet that is not loaded on startup, the
 * request is forwarded to the servlet by name, which makes the container
 * initialize it.
 */
class SpringServletController implements Controller {

    static final String SERVLET_ATTRIBUTE = SpringServletController.class
            .getName() + ".servlet";

    /**
     * Makes the given root mapped servlet the target of the requests this
     * controller handles.
     *
     * @param servlet
     *            the initialized root mapped servlet
     */
    static void register(SpringServlet servlet) {
        servlet.getServletContext().setAttribute(SERVLET_ATTRIBUTE, servlet);
    }

    /**
     * Stops sending requests to the given servlet, as it is being destroyed.
     *
     * @param servlet
     *            the root mapped servlet being destroyed
     */
    static void unregister(SpringServlet servlet) {
        ServletContext servletContext = servlet.getServletContext();
        if (servletContext.getAttribute(SERVLET_ATTRIBUTE) == servlet) {
            servletContext.removeAttribute(SERVLET_ATTRIBUTE);
        }
    }

    @Override
    public ModelAndView handleRequest(HttpServletRequest request,
            HttpServletResponse response) throws Exception {
        Object servlet = request.getServletContext()
                .getAttribute(SERVLET_ATTRIBUTE);
        if (!(servlet instanceof SpringServlet springServlet)) {
            forwardToUninitializedServlet(request, response);
            return null;
        }
        ((Servlet) springServlet).service(request, response);
        return null;
    }

    private static void forwardToUninitializedServlet(
            HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String servletName = ClassUtils
                .getShortNameAsProperty(SpringServlet.class);
        RequestDispatcher dispatcher = request.getServletContext()
                .getNamedDispatcher(servletName);
        if (dispatcher == null) {
            throw new ServletException("No servlet named '" + servletName
                    + "' is registered to handle Vaadin requests.");
        }
        LoggerFactory.getLogger(SpringServletController.class).debug(
                "Forwarding to the Vaadin servlet mapped to the context root, "
                        + "as it is not initialized yet");
        dispatcher.forward(request, response);
    }
}
