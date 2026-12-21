/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowthemessecuritycontextpath;

import org.junit.Assert;
import org.junit.Test;

import com.vaadin.flow.spring.test.AbstractSpringTest;

public class AppViewIT extends AbstractSpringTest {

    @Override
    protected String getRootURL() {
        return super.getRootURL() + "/context";
    }

    @Override
    protected String getTestPath() {
        return "";
    }

    @Test
    public void stylesheet_auraThemeImport_importedWithNoExtraSecurityConfig() {
        open("");

        // Verify that the Aura theme stylesheet from @StyleSheet has been
        // applied
        // by checking that the CSS custom property is present on :root
        String auraLoaded = (String) executeScript(
                "return getComputedStyle(document.documentElement).getPropertyValue('--fake-aura-theme-loaded').trim() ");
        Assert.assertEquals(
                "Expected :root --fake-aura-theme-loaded custom property to be set by aura/fake-aura.css",
                "1", auraLoaded);
    }

    @Test
    public void stylesheet_lumoThemeImport_importedWithNoExtraSecurityConfig() {
        open("");

        // Verify that the Lumo theme stylesheet from @StyleSheet has been
        // applied
        // by checking that the CSS custom property is present on :root
        String lumoLoaded = (String) executeScript(
                "return getComputedStyle(document.documentElement).getPropertyValue('--fake-lumo-theme-loaded').trim() ");
        Assert.assertEquals(
                "Expected :root --fake-lumo-theme-loaded custom property to be set by lumo/fake-lumo.css",
                "1", lumoLoaded);
    }
}
