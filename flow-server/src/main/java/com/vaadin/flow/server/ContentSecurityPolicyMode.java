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
package com.vaadin.flow.server;

/**
 * Modes for running the application under a strict Content Security Policy,
 * i.e. a nonce-based {@code script-src} policy without {@code 'unsafe-inline'}
 * and {@code 'unsafe-eval'}.
 * <p>
 * The mode is set at build time with the {@code contentSecurityPolicy} setting
 * of the Vaadin Maven or Gradle plugin, or the
 * {@code vaadin.build.content-security-policy} property of a Quarkus build. It
 * can be changed at runtime with
 * {@link InitParameters#CONTENT_SECURITY_POLICY_OVERRIDE}. It is read with
 * {@link com.vaadin.flow.function.DeploymentConfiguration#getContentSecurityPolicyMode()}.
 * <p>
 * The {@link #WARN} and {@link #STRICT} modes act on the APIs that send
 * JavaScript to the browser as a string, such as
 * {@link com.vaadin.flow.dom.Element#executeJs(String, Object...)}, because the
 * browser has to compile it, which a strict policy blocks. This applies to the
 * calls that Vaadin itself makes as well, and in development mode as much as in
 * production mode. Both modes also send the Content Security Policy that a
 * Vaadin page needs. The {@link #STRICT} mode sends it in production mode as a
 * {@code Content-Security-Policy} header, which the browser enforces. In
 * development mode, and in the {@link #WARN} mode, it is sent as a
 * {@code Content-Security-Policy-Report-Only} header, which the browser only
 * reports on.
 *
 * @since 25.4
 */
public enum ContentSecurityPolicyMode {
    /**
     * The default mode. The application behaves as if no strict Content
     * Security Policy is in use.
     */
    OFF,
    /**
     * The application runs unchanged, except for JavaScript that the production
     * bundle lacks, as described below. Every call that would not work under a
     * strict Content Security Policy is logged as a warning, with a stack trace
     * that leads from the API to its caller. When the stack reaches no
     * application code, such as for JavaScript that Flow sends while it writes
     * the response, the trace does not reach the code that set the JavaScript,
     * and the warning says so. A warning is logged once per call site, or, when
     * a component reports what the JavaScript belongs to, once per call site
     * and reported part, such as a chart option.
     * <p>
     * In production mode, a {@link com.vaadin.flow.js.JsDefinition} interface
     * whose JavaScript the production bundle lacks causes an
     * {@link IllegalStateException}, as in the {@link #STRICT} mode. For
     * invokers, it is thrown when an implementation is got; for snippets, when
     * a snippet is used. Adding a listener for a
     * {@link com.vaadin.flow.component.DomEvent} type whose filter or
     * {@link com.vaadin.flow.component.EventData} values the production bundle
     * lacks throws it too. The message names the interface or the event type
     * and says how to get it into the bundle. In the {@link #OFF} mode, such
     * JavaScript is sent as a string instead where it can be, as described for
     * {@link com.vaadin.flow.js.JsDefinition} and
     * {@link com.vaadin.flow.component.DomEvent#filter()}.
     * <p>
     * Vaadin also sends the policy of the {@link #STRICT} mode, with a new
     * nonce on the scripts of every index HTML response, but as a
     * {@code Content-Security-Policy-Report-Only} header. The browser then
     * reports in its console what the policy would block, such as inline
     * scripts, {@code eval} in client-side code or resources from other
     * origins, but still runs and loads it. Once the page has started a
     * server-side UI, as it does for a Flow view, Vaadin also logs these
     * violations as warnings on the server, without a Java stack trace. This
     * includes the violations since Flow's client code loaded, before the UI
     * started. A logged violation is not logged again when other pages report
     * it. Vaadin remembers up to 1000 logged violations and then starts over,
     * so a violation can be logged again. The policy has
     * {@code 'report-sample'} in {@code script-src}, so that a report of inline
     * code or {@code eval} shows how the code begins. A {@code report-uri}
     * directive added through
     * {@link com.vaadin.flow.server.communication.IndexHtmlResponse#getContentSecurityPolicy()}
     * also sends the reports to a collector of the application. A
     * {@code report-to} directive only names an endpoint group, which the
     * application also declares in a {@code Reporting-Endpoints} response
     * header. Switching to the {@link #STRICT} mode then enforces the same
     * policy in production mode. The header is sent in development mode too,
     * since a report-only policy blocks nothing, so the reports show up during
     * development. No header is sent if the response already has a
     * {@code Content-Security-Policy-Report-Only} header, which is logged as a
     * warning once. An enforced {@code Content-Security-Policy} header that the
     * application sends is left as it is. This is logged as a warning once,
     * since the {@link #STRICT} mode refuses such a page in production mode.
     * <p>
     * When an integration with a security framework provides the nonce, as
     * described for the {@link #STRICT} mode, Vaadin puts that nonce on the
     * scripts and sends no policy of its own in this mode either. The policy of
     * the security framework is then the one the browser gets, so it has to be
     * report-only in this mode. The policy configured with
     * {@code VaadinSecurityConfigurer} in vaadin-spring is report-only in this
     * mode.
     */
    WARN,
    /**
     * Vaadin sends a nonce-based Content Security Policy, and APIs that need
     * {@code eval} throw a {@link ContentSecurityPolicyViolationException},
     * whose stack trace leads from the API to its caller, unless the stack
     * reaches no application code, as the message then says.
     * <p>
     * In production mode, every index HTML response gets a new nonce that is
     * put on every {@code <script>} element of the page, and a
     * {@code Content-Security-Policy} header that allows only the scripts with
     * that nonce and the scripts they load. Applications adjust the policy
     * through
     * {@link com.vaadin.flow.server.communication.IndexHtmlResponse#getContentSecurityPolicy()}.
     * <p>
     * In development mode, the same policy is sent as a
     * {@code Content-Security-Policy-Report-Only} header, with the nonce on the
     * scripts, so that a source the policy does not allow yet never breaks
     * development. The browser then reports in its console what the policy
     * would block in production mode, such as inline scripts, {@code eval} in
     * client-side code or resources from other origins, without blocking it.
     * Vaadin also logs these violations on the server, as in the {@link #WARN}
     * mode. When usage statistics are enabled, its {@code connect-src} also
     * allows {@code https://tools.vaadin.com}, where the browser sends them. As
     * in the {@link #WARN} mode, no header is sent if the response already has
     * a {@code Content-Security-Policy-Report-Only} header. An enforced
     * {@code Content-Security-Policy} header is left as it is. Both cases are
     * logged as a warning once.
     * <p>
     * An integration with a security framework, such as the one for Spring
     * Security in vaadin-spring, can provide the nonce instead. This is the
     * case when the security filter chain of the request has any Content
     * Security Policy configured. Vaadin then puts that nonce on the scripts,
     * also in development mode, and sends no header of its own, so
     * {@link com.vaadin.flow.server.communication.IndexHtmlResponse#getContentSecurityPolicy()}
     * returns <code>null</code> and the policy is adjusted in the security
     * framework. When the policy of the security framework is report-only,
     * Vaadin logs its violations as in development mode, also in production
     * mode.
     * <p>
     * <strong>Note:</strong> An API that needs {@code eval} throws for every
     * caller, including a Vaadin component or an add-on that uses one. Run the
     * application in the {@link #WARN} mode first to find such uses. A string
     * that the application declares in a
     * {@link com.vaadin.flow.js.JsStringFallback} interface runs the bundled
     * JavaScript instead, which makes an add-on that sends it work.
     * <p>
     * In production mode, a {@link com.vaadin.flow.js.JsDefinition} interface
     * whose JavaScript the production bundle lacks causes an
     * {@link IllegalStateException}. For invokers, it is thrown when an
     * implementation is got; for snippets, when a snippet is used, as described
     * for {@link com.vaadin.flow.js.JsDefinition}. Adding a listener for a
     * {@link com.vaadin.flow.component.DomEvent} type whose filter or
     * {@link com.vaadin.flow.component.EventData} values the production bundle
     * lacks throws it too. The message names the interface or the event type
     * and says how to get it into the bundle.
     */
    STRICT
}
