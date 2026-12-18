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
package com.vaadin.flow.test.csp;

import java.util.UUID;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.ContentSecurityPolicyViolationReporter;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.VaadinService;

/**
 * Loads an image from an origin that the report-only policy of development mode
 * does not allow, and shows what the server has logged.
 */
@Route("csp-browser-report")
public class BrowserReportView extends Div {

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    public BrowserReportView() {
        // A new URL for each view, since the server logs a violation once
        Image image = new Image(
                "https://csp-report.invalid/" + UUID.randomUUID() + ".png", "");
        image.setId("image");

        Div log = new Div();
        log.setId("log");
        NativeButton showLog = new NativeButton("Show log",
                event -> log.setText(String.join("\n", appender.list.stream()
                        .map(ILoggingEvent::getFormattedMessage).toList())));
        showLog.setId("show-log");

        // The policy is only report-only in development mode with the warn
        // or strict setting, which the flow-tests build can change
        DeploymentConfiguration configuration = VaadinService.getCurrent()
                .getDeploymentConfiguration();
        ContentSecurityPolicyMode mode = configuration
                .getContentSecurityPolicyMode();
        boolean reportOnly = mode == ContentSecurityPolicyMode.WARN
                || (mode == ContentSecurityPolicyMode.STRICT
                        && !configuration.isProductionMode());
        Div policy = new Div(reportOnly ? "report-only" : "other");
        policy.setId("policy");

        add(policy, image, showLog, log);
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        appender.start();
        getReporterLogger().addAppender(appender);
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        getReporterLogger().detachAppender(appender);
        appender.stop();
    }

    private static Logger getReporterLogger() {
        return (Logger) LoggerFactory
                .getLogger(ContentSecurityPolicyViolationReporter.class);
    }
}
