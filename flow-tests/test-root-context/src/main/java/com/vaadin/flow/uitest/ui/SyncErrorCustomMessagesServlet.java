/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;

import java.util.List;

import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.CustomizedSystemMessages;
import com.vaadin.flow.server.RequestHandler;
import com.vaadin.flow.server.ServiceException;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.communication.UidlRequestHandler;

/**
 * Servlet that uses custom system messages for sync errors.
 */
@WebServlet(urlPatterns = "/sync-error-custom/*", asyncSupported = true)
public class SyncErrorCustomMessagesServlet extends VaadinServlet {

    @Override
    protected VaadinServletService createServletService(
            DeploymentConfiguration deploymentConfiguration)
            throws ServiceException {
        VaadinServletService service = new VaadinServletService(this,
                deploymentConfiguration) {
            @Override
            protected List<RequestHandler> createRequestHandlers()
                    throws ServiceException {
                List<RequestHandler> handlers = super.createRequestHandlers();
                handlers.replaceAll(handler -> {
                    if (handler instanceof UidlRequestHandler) {
                        return new SimulateDesyncUidlRequestHandler();
                    }
                    return handler;
                });
                return handlers;
            }
        };
        service.init();
        return service;
    }

    @Override
    protected void servletInitialized() throws ServletException {
        super.servletInitialized();
        // Configure custom sync error messages
        getService().setSystemMessagesProvider(info -> {
            CustomizedSystemMessages messages = new CustomizedSystemMessages();
            messages.setSyncErrorCaption("Custom Sync Caption");
            messages.setSyncErrorMessage(
                    "Custom sync error message for testing.");
            messages.setSyncErrorURL(null);
            return messages;
        });
    }
}
