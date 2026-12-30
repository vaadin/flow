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
package com.vaadin.flow.internal;

import com.vaadin.flow.server.ContentSecurityPolicy;
import com.vaadin.flow.server.ContentSecurityPolicyMode;

/**
 * Creates the Content Security Policy that a Vaadin page needs in the
 * {@link ContentSecurityPolicyMode#STRICT} mode. The strict mode sends it as a
 * report-only policy in development mode, and the
 * {@link ContentSecurityPolicyMode#WARN} mode always does.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.4
 */
public final class StrictContentSecurityPolicy {

    private static final String SELF = "'self'";
    private static final String DATA = "data:";

    private StrictContentSecurityPolicy() {
        // Only static methods
    }

    /**
     * Creates the default policy of the strict mode, which allows scripts by
     * the given nonce.
     * <p>
     * A report-only policy also has {@code 'report-sample'} in
     * {@code script-src}. The browser then adds the first 40 characters of
     * inline code or of a string compiled as JavaScript to its reports, which
     * tells such violations apart. It allows nothing more.
     *
     * @param nonce
     *            the nonce of the scripts of the page, or the placeholder that
     *            whoever sends the policy replaces with it, not null
     * @param reportOnly
     *            whether the policy is sent as report-only
     * @return a new policy, which can be changed
     */
    public static ContentSecurityPolicy create(String nonce,
            boolean reportOnly) {
        // 'strict-dynamic' trusts the scripts that nonced scripts load, such
        // as the chunks of the bundle. connect-src also covers push. Workers
        // need their own directive since script-src only allows nonced
        // scripts. connect-src allows data: because vaadin-icon fetches the
        // src of SvgIcon, which can be a data: URL.
        ContentSecurityPolicy policy = new ContentSecurityPolicy()
                .setDirective("default-src", SELF)
                .setDirective("script-src", "'nonce-" + nonce + "'",
                        "'strict-dynamic'")
                .setDirective("style-src", SELF, "'unsafe-inline'")
                .setDirective("img-src", SELF, DATA)
                .setDirective("font-src", SELF, DATA)
                .setDirective("connect-src", SELF, DATA)
                .setDirective("worker-src", SELF)
                .setDirective("object-src", "'none'")
                .setDirective("base-uri", SELF);
        if (reportOnly) {
            policy.addSources("script-src", "'report-sample'");
        }
        return policy;
    }
}
