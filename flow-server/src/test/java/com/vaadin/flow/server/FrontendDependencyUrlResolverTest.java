/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import org.junit.Assert;
import org.junit.Test;

public class FrontendDependencyUrlResolverTest {

    @Test
    public void resolveToContextRoot_nullOrBlank_returnsNull() {
        Assert.assertNull(
                FrontendDependencyUrlResolver.resolveToContextRoot(null));
        Assert.assertNull(
                FrontendDependencyUrlResolver.resolveToContextRoot(""));
        Assert.assertNull(
                FrontendDependencyUrlResolver.resolveToContextRoot("   "));
    }

    @Test
    public void resolveToContextRoot_pathTraversal_returnsNull() {
        Assert.assertNull(FrontendDependencyUrlResolver
                .resolveToContextRoot("../foo.css"));
        Assert.assertNull(FrontendDependencyUrlResolver
                .resolveToContextRoot("foo/../bar.css"));
    }

    @Test
    public void resolveToContextRoot_externalUrls_unchanged() {
        Assert.assertEquals("http://cdn/x.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("http://cdn/x.css"));
        Assert.assertEquals("https://cdn/x.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("https://cdn/x.css"));
        Assert.assertEquals("//cdn/x.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("//cdn/x.css"));
    }

    @Test
    public void resolveToContextRoot_explicitProtocols_unchanged() {
        Assert.assertEquals("context://foo.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("context://foo.css"));
        Assert.assertEquals("base://foo.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("base://foo.css"));
    }

    @Test
    public void resolveToContextRoot_absoluteServerPath_unchanged() {
        Assert.assertEquals("/assets/foo.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("/assets/foo.css"));
    }

    @Test
    public void resolveToContextRoot_dotSlashRelative_strippedAndPrefixed() {
        Assert.assertEquals("context://foo.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("./foo.css"));
    }

    @Test
    public void resolveToContextRoot_bareRelative_prefixedWithContext() {
        Assert.assertEquals("context://foo.css",
                FrontendDependencyUrlResolver.resolveToContextRoot("foo.css"));
        Assert.assertEquals("context://styles/foo.css",
                FrontendDependencyUrlResolver
                        .resolveToContextRoot("styles/foo.css"));
    }

    @Test
    public void resolveToContextRoot_trimsWhitespace() {
        Assert.assertEquals("context://foo.css", FrontendDependencyUrlResolver
                .resolveToContextRoot("  foo.css  "));
    }
}
