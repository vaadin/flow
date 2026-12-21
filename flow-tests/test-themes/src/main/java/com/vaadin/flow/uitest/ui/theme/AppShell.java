/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui.theme;

import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.NpmPackage;
import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.server.LoadDependenciesOnStartup;
import com.vaadin.flow.theme.Theme;
import com.vaadin.flow.uitest.ui.dependencies.TestVersion;

@Theme(value = "app-theme")
@NpmPackage(value = "@vaadin/vaadin-themable-mixin", version = TestVersion.VAADIN)
@NpmPackage(value = "@fortawesome/fontawesome-free", version = TestVersion.FONTAWESOME, assets = {
        "svgs/regular/**:npm/icons" })
@LoadDependenciesOnStartup
@StyleSheet("context://aura/fake-aura.css")
@StyleSheet("context://styles.css")
// Regression for https://github.com/vaadin/flow/issues/24164: relative
// url(...) inside an @import-ed CSS file must still resolve correctly when
// the entry CSS is loaded.
@StyleSheet("context://relurl-test/styles.css")
@CssImport("@vaadin/vaadin-lumo-styles/utility.css")
public class AppShell implements AppShellConfigurator {
}
