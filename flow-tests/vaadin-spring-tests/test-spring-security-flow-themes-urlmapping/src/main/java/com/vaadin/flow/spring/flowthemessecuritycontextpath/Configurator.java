/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowthemessecuritycontextpath;

import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.page.AppShellConfigurator;

@StyleSheet("context://aura/fake-aura.css")
@StyleSheet("context://lumo/fake-lumo.css")
public class Configurator implements AppShellConfigurator {

}
