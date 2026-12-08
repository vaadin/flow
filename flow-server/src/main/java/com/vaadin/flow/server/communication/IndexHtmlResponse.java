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
package com.vaadin.flow.server.communication;

import java.util.Optional;

import org.jsoup.nodes.Document;
import org.jspecify.annotations.Nullable;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.ContentSecurityPolicy;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;

/**
 * This represents the state of a Index HTML response being generated. The Index
 * HTML response contains of the full DOM of the HTML document as well as the
 * HTTP headers that will be included in the corresponding HTTP response.
 *
 * @since 3.0
 */
public class IndexHtmlResponse {

    private final VaadinRequest vaadinRequest;
    private final VaadinResponse vaadinResponse;
    private final Document document;
    private @Nullable String contentSecurityPolicyNonce;
    private @Nullable ContentSecurityPolicy contentSecurityPolicy;

    /**
     * Create a response object for client side bootstrapping with UI.
     *
     * @param vaadinRequest
     *            the vaadin request which is handling
     * @param vaadinResponse
     *            the corresponding vaadin response
     * @param document
     *            the {@link Document} object of the response page
     * @param ui
     *            the UI for the bootstrap
     */
    public IndexHtmlResponse(VaadinRequest vaadinRequest,
            VaadinResponse vaadinResponse, Document document, UI ui) {
        this.vaadinRequest = vaadinRequest;
        this.vaadinResponse = vaadinResponse;
        this.document = document;
    }

    /**
     * Create a response object for client side bootstrapping.
     *
     * @param vaadinRequest
     *            the vaadin request which is handling
     * @param vaadinResponse
     *            the corresponding vaadin response
     * @param document
     *            the {@link Document} object of the response page
     */
    public IndexHtmlResponse(VaadinRequest vaadinRequest,
            VaadinResponse vaadinResponse, Document document) {
        this.vaadinRequest = vaadinRequest;
        this.vaadinResponse = vaadinResponse;
        this.document = document;
    }

    /**
     * Get the request which triggers the Index HTML response.
     *
     * @return the Vaadin request
     */
    public VaadinRequest getVaadinRequest() {
        return vaadinRequest;
    }

    /**
     * Get the Vaadin response object including all the headers which will be
     * sent to browser.
     *
     * @return the Vaadin response
     */
    public VaadinResponse getVaadinResponse() {
        return vaadinResponse;
    }

    /**
     * Get the index.html response in form of a {@link Document} instance.
     *
     * @return the index document
     */
    public Document getDocument() {
        return document;
    }

    /**
     * Gets the UI that will be displayed on the generated HTML page.
     *
     * @return the UI
     */
    public Optional<UI> getUI() {
        if (!this.vaadinRequest.getService().getDeploymentConfiguration()
                .isEagerServerLoad()) {
            return Optional.empty();
        } else {
            return Optional.ofNullable(UI.getCurrent());
        }
    }

    /**
     * Gets the nonce of this response, which Vaadin puts on every
     * {@code <script>} element of the document and allows in the
     * {@code script-src} directive of the Content Security Policy.
     * <p>
     * A new nonce is created for every response when the application runs with
     * the {@link ContentSecurityPolicyMode#STRICT} or
     * {@link ContentSecurityPolicyMode#WARN} mode. An integration with a
     * security framework, such as the one for Spring Security in
     * {@code vaadin-spring}, can provide the nonce of the policy of that
     * framework, which is then used instead, in every mode. Scripts added by an
     * {@link IndexHtmlRequestListener} get the nonce automatically, but the
     * value can also be used for other content that needs it. A nonce created
     * by Vaadin is not put on the scripts when Vaadin does not send its
     * report-only policy because the response already has a
     * {@code Content-Security-Policy-Report-Only} header, see
     * {@link #getContentSecurityPolicy()}. No policy that is sent then uses the
     * nonce.
     *
     * @return the nonce, or {@code null} if the mode is
     *         {@link ContentSecurityPolicyMode#OFF} and no nonce is provided
     * @since 25.4
     */
    public @Nullable String getContentSecurityPolicyNonce() {
        return contentSecurityPolicyNonce;
    }

    /**
     * Gets the Content Security Policy that is sent with this response.
     * <p>
     * The policy is created when the application runs with the
     * {@link ContentSecurityPolicyMode#STRICT} mode, where it is sent as a
     * {@code Content-Security-Policy} header in production mode, or with the
     * {@link ContentSecurityPolicyMode#WARN} mode, where the same policy is
     * sent as a {@code Content-Security-Policy-Report-Only} header, so that the
     * browser reports what it would block without blocking it. In development
     * mode with usage statistics enabled, {@code connect-src} also allows
     * {@code https://tools.vaadin.com}, where the browser sends the usage
     * statistics. An {@link IndexHtmlRequestListener} can add or override
     * directives for resources of the application, such as {@code connect-src},
     * {@code img-src}, {@code frame-src} or {@code report-uri}.
     * <p>
     * Do not change {@code script-src}, and do not add {@code script-src-elem}
     * or {@code script-src-attr}: {@code script-src} holds the nonce and
     * {@code 'strict-dynamic'}, so replacing it with
     * {@link ContentSecurityPolicy#setDirective(String, String...)} blocks
     * every script of the page, and host sources added to it, or to a
     * {@code script-src-elem} that copies it, are ignored by the browser. To
     * load a script from another origin, add a {@code <script>} element to the
     * document, which gets the nonce, or load it from a script that is already
     * trusted.
     * <p>
     * The header is written after all listeners have run. The
     * {@link ContentSecurityPolicyMode#STRICT} mode sends the policy as a
     * {@code Content-Security-Policy-Report-Only} header in development mode,
     * because the development server and the development tools need
     * {@code eval}, and a report-only policy blocks nothing. In production mode
     * and the {@link ContentSecurityPolicyMode#STRICT} mode, the request fails
     * with an {@link IllegalStateException} if the response already has a
     * {@code Content-Security-Policy} header when the page is written, for
     * example from a servlet filter that runs before Vaadin. When the policy is
     * sent as report-only, a {@code Content-Security-Policy-Report-Only} header
     * that the response already has is kept, and the policy of Vaadin is not
     * sent, which is logged as a warning once. A
     * {@code Content-Security-Policy} header that the response already has is
     * enforced next to the report-only policy. This is logged as a warning
     * once, since the strict mode refuses such a page in production mode.
     * <p>
     * There is no policy to adjust when the application sends its own with a
     * nonce it shares with Vaadin, which an integration with a security
     * framework can make possible. That policy is sent with the page as
     * configured, and is adjusted where it is configured.
     *
     * @return the mutable policy, or {@code null} if the mode is
     *         {@link ContentSecurityPolicyMode#OFF} or if the policy is not
     *         sent by Vaadin
     * @since 25.4
     */
    public @Nullable ContentSecurityPolicy getContentSecurityPolicy() {
        return contentSecurityPolicy;
    }

    void setContentSecurityPolicy(String contentSecurityPolicyNonce,
            @Nullable ContentSecurityPolicy contentSecurityPolicy) {
        this.contentSecurityPolicyNonce = contentSecurityPolicyNonce;
        this.contentSecurityPolicy = contentSecurityPolicy;
    }
}
