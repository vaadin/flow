/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowsecurity;

import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.server.PWA;

@PWA(name = Configurator.APP_NAME, shortName = "PWA Test", manifestPath = Configurator.MANIFEST_PATH, offlinePath = Configurator.OFFLINE_PATH, offlineResources = {
        Configurator.OFFLINE_RESOURCE })
public class Configurator implements AppShellConfigurator {

    public static final String APP_NAME = "Spring Security PWA Test Project";

    public static final String MANIFEST_PATH = "custom-manifest.webmanifest";

    public static final String OFFLINE_PATH = "custom-offline.html";

    public static final String OFFLINE_RESOURCE = "offline-assets/logo.txt";
}
