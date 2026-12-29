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

import java.io.IOException;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Comment;
import org.jsoup.nodes.DataNode;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.experimental.Feature;
import com.vaadin.experimental.FeatureFlags;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.page.ColorScheme;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.BootstrapHandlerHelper;
import com.vaadin.flow.internal.BrowserLiveReload;
import com.vaadin.flow.internal.BrowserLiveReload.Backend;
import com.vaadin.flow.internal.BrowserLiveReloadAccessor;
import com.vaadin.flow.internal.ContentSecurityPolicyNonceProvider;
import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.LocaleUtil;
import com.vaadin.flow.internal.StrictContentSecurityPolicy;
import com.vaadin.flow.internal.ThemeUtils;
import com.vaadin.flow.internal.UsageStatisticsExporter;
import com.vaadin.flow.internal.springcsrf.SpringCsrfTokenUtil;
import com.vaadin.flow.server.AbstractConfiguration;
import com.vaadin.flow.server.AppShellRegistry;
import com.vaadin.flow.server.BootstrapHandler;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.ContentSecurityPolicy;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.DevToolsToken;
import com.vaadin.flow.server.HandlerHelper;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.VaadinContext;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletContext;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.shared.ApplicationConstants;

import static com.vaadin.flow.server.InitParameters.SERVLET_PARAMETER_DEVMODE_HOSTS_ALLOWED;
import static com.vaadin.flow.server.InitParameters.SERVLET_PARAMETER_DEVMODE_REMOTE_ADDRESS_HEADER;
import static com.vaadin.flow.shared.ApplicationConstants.CONTENT_TYPE_TEXT_HTML_UTF_8;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * This class is responsible for serving the <code>index.html</code> according
 * to the template provided in the frontend folder. The handler will calculate
 * and inject baseHref as well as the bundle scripts into the template.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 3.0
 */
public class IndexHtmlRequestHandler extends JavaScriptBootstrapHandler {

    private static final String SCRIPT = "script";
    private static final String SCRIPT_INITIAL = "initial";
    public static final String LIVE_RELOAD_PORT_ATTR = "livereload.port";
    private static final String CONTENT_SECURITY_POLICY_HEADER = "Content-Security-Policy";
    private static final String CONTENT_SECURITY_POLICY_REPORT_ONLY_HEADER = "Content-Security-Policy-Report-Only";
    private static final String USAGE_STATISTICS_ORIGIN = "https://tools.vaadin.com";

    // Not static: a SecureRandom in a static field would be created at build
    // time in native images that initialize classes at build time (Quarkus)
    private final SecureRandom nonceRandom = new SecureRandom();

    // The header is usually set for every page, so it is reported only once
    private final AtomicBoolean reportOnlyHeaderPresenceLogged = new AtomicBoolean();
    private final AtomicBoolean enforcedHeaderPresenceLogged = new AtomicBoolean();

    @Override
    public boolean synchronizedHandleRequest(VaadinSession session,
            VaadinRequest request, VaadinResponse response) throws IOException {
        if (writeErrorCodeIfRequestLocationIsInvalid(request, response)) {
            return true;
        }

        DeploymentConfiguration config = session.getConfiguration();
        IndexHtmlResponse indexHtmlResponse;

        VaadinService service = request.getService();
        Document indexDocument = config.isProductionMode()
                ? getCachedIndexHtmlDocument(service)
                : getIndexHtmlDocument(service);

        prependBaseHref(request, indexDocument);

        Element htmlElement = indexDocument.getElementsByTag("html").get(0);
        if (!htmlElement.hasAttr("lang")) {
            Locale locale = LocaleUtil.getLocale(LocaleUtil::getI18NProvider);
            htmlElement.attr("lang", locale.getLanguage());
        }

        initializeFeatureFlags(indexDocument, request);

        ObjectNode initialJson = JacksonUtils.createObjectNode();

        if (service.getBootstrapInitialPredicate()
                .includeInitialUidl(request)) {
            includeInitialUidl(initialJson, session, request, response);
            UI ui = UI.getCurrentOrThrow();
            var flowContainerElement = new Element(
                    ui.getInternals().getContainerTag());
            flowContainerElement.attr("id", ui.getInternals().getAppId());
            Elements outlet = indexDocument.body().select("#outlet");
            if (!outlet.isEmpty()) {
                outlet.first().appendChild(flowContainerElement);
            } else {
                indexDocument.body().appendChild(flowContainerElement);
            }
            indexHtmlResponse = new IndexHtmlResponse(request, response,
                    indexDocument, ui);
        } else {
            indexHtmlResponse = new IndexHtmlResponse(request, response,
                    indexDocument);
        }

        // A provided nonce is used in every mode: the policy that allows it is
        // sent by its provider, which does not know the mode of Vaadin
        String providedNonce = findProvidedContentSecurityPolicyNonce(request);
        if (providedNonce != null) {
            indexHtmlResponse.setContentSecurityPolicy(providedNonce, null);
        } else if (config
                .getContentSecurityPolicyMode() != ContentSecurityPolicyMode.OFF) {
            // The warn mode creates the same policy as the strict mode, so
            // that the policy it reports on is the one that will be enforced
            String nonce = createContentSecurityPolicyNonce();
            ContentSecurityPolicy policy = StrictContentSecurityPolicy
                    .create(nonce, !isContentSecurityPolicyEnforced(config));
            if (config.isUsageStatisticsEnabled()) {
                // The browser sends the development mode usage statistics
                // to tools.vaadin.com
                policy.addSources("connect-src", USAGE_STATISTICS_ORIGIN);
            }
            indexHtmlResponse.setContentSecurityPolicy(nonce, policy);
        }

        addInitialFlow(initialJson, indexDocument, request);

        configureErrorDialogStyles(indexDocument);

        configureHiddenElementStyles(indexDocument);

        addStyleTagReferences(indexDocument, config.isProductionMode());

        response.setContentType(CONTENT_TYPE_TEXT_HTML_UTF_8);

        // The page references hashed bundle files and embeds session bound
        // data, so a stored copy must not be reused, e.g. when the browser
        // restores a tab after the application has been redeployed.
        HandlerHelper.setResponseNoCacheHeaders(response::setHeader,
                response::setDateHeader);

        String frameOptions = config.getFrameOptions();
        if (frameOptions != null && !frameOptions.isEmpty()) {
            if (response.containsHeader("X-Frame-Options")) {
                // Don't override a header set elsewhere (e.g. by a servlet
                // filter), but warn if an explicitly configured value is
                // being ignored because of it.
                if (config.getStringProperty(
                        InitParameters.SERVLET_PARAMETER_FRAME_OPTIONS,
                        null) != null) {
                    getLogger().warn(
                            "The configured '{}' value '{}' is ignored because "
                                    + "the response already has an X-Frame-Options header.",
                            InitParameters.SERVLET_PARAMETER_FRAME_OPTIONS,
                            frameOptions);
                }
            } else {
                response.setHeader("X-Frame-Options", frameOptions);
            }
        }

        VaadinContext context = session.getService().getContext();
        AppShellRegistry registry = AppShellRegistry.getInstance(context);

        if (!config.isProductionMode()) {
            UsageStatisticsExporter
                    .exportUsageStatisticsToDocument(indexDocument);
        }

        // modify the page based on the @PWA annotation
        setupPwa(indexDocument, session.getService());

        // modify the page based on the @Meta, @ViewPort, @BodySize and @Inline
        // annotations
        // and on the AppShellConfigurator
        registry.modifyIndexHtml(indexDocument, request);

        // the bootstrap page title could be used as a fallback title to
        // a server-side route that doesn't have a title
        storeAppShellTitleToUI(indexDocument);

        redirectToOldBrowserPageWhenNeeded(indexDocument);

        if (!config.isProductionMode()) {
            // Ensure no older tools incorrectly detect a bundle as production
            // mode
            addScript(indexDocument, """
                    window.Vaadin = window.Vaadin || {};
                    window.Vaadin.developmentMode = true;
                    """);
        }

        addDevBundleTheme(indexDocument, context);
        applyColorScheme(indexDocument, context);
        if (config.isThemedHtml()) {
            indexDocument.body().addClass(Constants.THEMED_HTML_CLASS_NAME);
        }

        if (config.isDevToolsEnabled()) {
            addDevTools(indexDocument, config, session, request);
            catchErrorsInDevMode(indexDocument);

            addLicenseChecker(indexDocument);
        } else if (!config.isProductionMode()) {
            // If a dev-tools plugin tries to register itself with disabled
            // dev-tools, the application completely breaks with a JS error
            addScript(indexDocument,
                    """
                            window.Vaadin = window.Vaadin || {};
                            window.Vaadin.devToolsPlugins = {
                                push: function(plugin) {
                                    window.console.debug("Vaadin Dev Tools disabled. Plugin cannot be registered.", plugin);
                                }
                            };
                            """);
        }

        // this invokes any custom listeners and should be run when the whole
        // page is constructed
        service.modifyIndexHtmlResponse(indexHtmlResponse);

        addCommercialBanner(service.getDeploymentConfiguration(),
                indexDocument);

        if (indexHtmlResponse.getContentSecurityPolicy() != null) {
            // The policy is only enforced in production mode, so that a
            // source it does not allow yet never breaks development. A
            // report-only policy blocks nothing, so it is sent in development
            // mode too, where the developer sees its reports.
            applyContentSecurityPolicy(indexHtmlResponse,
                    config.getContentSecurityPolicyMode(),
                    isContentSecurityPolicyEnforced(config));
        } else if (indexHtmlResponse.getContentSecurityPolicyNonce() != null) {
            // A policy with the nonce is sent by its provider, whatever the
            // mode, so the scripts need the nonce to run
            addNonceToScripts(indexHtmlResponse);
        }

        try {
            response.getOutputStream()
                    .write(indexDocument.html().getBytes(UTF_8));
        } catch (IOException e) {
            getLogger().error("Error writing 'index.html' to response", e);
            return false;
        }
        return true;
    }

    private static boolean isContentSecurityPolicyEnforced(
            DeploymentConfiguration config) {
        return config.isProductionMode() && config
                .getContentSecurityPolicyMode() == ContentSecurityPolicyMode.STRICT;
    }

    private String createContentSecurityPolicyNonce() {
        byte[] bytes = new byte[16];
        nonceRandom.nextBytes(bytes);
        // Padding is not needed since the nonce is only compared as a string
        return Base64.getEncoder().withoutPadding().encodeToString(bytes);
    }

    private void applyContentSecurityPolicy(IndexHtmlResponse indexHtmlResponse,
            ContentSecurityPolicyMode mode, boolean enforced) {
        VaadinResponse response = indexHtmlResponse.getVaadinResponse();
        if (!enforced) {
            if (response.containsHeader(CONTENT_SECURITY_POLICY_HEADER)
                    && getLogger().isWarnEnabled()
                    && enforcedHeaderPresenceLogged.compareAndSet(false,
                            true)) {
                // Both headers can be sent, but the strict mode in production
                // refuses the page, which would otherwise surface only there
                String keptIn = (mode == ContentSecurityPolicyMode.STRICT)
                        ? "in development mode"
                        : ("in the Content Security Policy mode '"
                                + mode.name().toLowerCase(Locale.ROOT) + "'");
                getLogger().warn(
                        "The response already has a {} header. Vaadin keeps it "
                                + "{}, but the Content Security Policy mode "
                                + "'strict' in production mode "
                                + "refuses to serve the page because of it. "
                                + "Remove the code that sets the header, and "
                                + "adjust the policy through "
                                + "IndexHtmlResponse.getContentSecurityPolicy() "
                                + "in an IndexHtmlRequestListener instead.",
                        CONTENT_SECURITY_POLICY_HEADER, keptIn);
            }
            if (response.containsHeader(
                    CONTENT_SECURITY_POLICY_REPORT_ONLY_HEADER)) {
                // A report-only policy must not break the page, and replacing
                // the header would drop the reports the application asked for
                if (getLogger().isWarnEnabled()
                        && reportOnlyHeaderPresenceLogged.compareAndSet(false,
                                true)) {
                    getLogger().warn(
                            "The response already has a {} header, so Vaadin does "
                                    + "not send its report-only policy for the "
                                    + "Content Security Policy mode '{}'. "
                                    + "Remove the code that sets the "
                                    + "header to test the policy Vaadin enforces "
                                    + "in the strict mode in production, and "
                                    + "adjust it through "
                                    + "IndexHtmlResponse.getContentSecurityPolicy() "
                                    + "in an IndexHtmlRequestListener instead.",
                            CONTENT_SECURITY_POLICY_REPORT_ONLY_HEADER,
                            mode.name().toLowerCase(Locale.ROOT));
                }
                return;
            }
        } else if (response.containsHeader(CONTENT_SECURITY_POLICY_HEADER)) {
            // Sending the page without Vaadin's policy would silently drop
            // the protection the strict mode promises
            throw new IllegalStateException(String.format(
                    "The response already has a %s header, but the Content "
                            + "Security Policy mode 'strict' requires Vaadin "
                            + "to send its own policy. "
                            + "Remove the code that sets the header, and adjust "
                            + "the policy through "
                            + "IndexHtmlResponse.getContentSecurityPolicy() "
                            + "in an IndexHtmlRequestListener instead.",
                    CONTENT_SECURITY_POLICY_HEADER));
        }
        addNonceToScripts(indexHtmlResponse);
        // The caller checks that there is one
        ContentSecurityPolicy policy = Objects
                .requireNonNull(indexHtmlResponse.getContentSecurityPolicy());
        // The browser reports what the report-only policy would block, but
        // still loads it
        response.setHeader(
                enforced ? CONTENT_SECURITY_POLICY_HEADER
                        : CONTENT_SECURITY_POLICY_REPORT_ONLY_HEADER,
                policy.toHeaderValue());
    }

    // Done after the listeners have run so that every script in the page gets
    // the nonce, whichever code added it
    private static void addNonceToScripts(IndexHtmlResponse indexHtmlResponse) {
        // The caller checks that there is one
        String nonce = Objects.requireNonNull(
                indexHtmlResponse.getContentSecurityPolicyNonce());
        indexHtmlResponse.getDocument().select(
                "script, link[rel=modulepreload], link[rel=preload][as=script]")
                .attr("nonce", nonce);
    }

    private @Nullable String findProvidedContentSecurityPolicyNonce(
            VaadinRequest request) {
        VaadinContext context = request.getService().getContext();
        ContentSecurityPolicyNonceProvider provider = context.getAttribute(
                NonceProviderHolder.class,
                () -> new NonceProviderHolder(context.getAttribute(Lookup.class)
                        .lookup(ContentSecurityPolicyNonceProvider.class)))
                .provider();
        return provider == null ? null : provider.findNonce(request);
    }

    /**
     * Holds the result of looking up the provider of the Content Security
     * Policy nonce, which is a property of the deployment. Without the holder a
     * missing provider (the usual case) cannot be remembered, and the lookup
     * would then run for every bootstrap page.
     */
    private record NonceProviderHolder(
            @Nullable ContentSecurityPolicyNonceProvider provider) {
    }

    private void initializeFeatureFlags(Document indexDocument,
            VaadinRequest request) {
        String script = featureFlagsInitializer(request);
        if (script.isEmpty()) {
            return;
        }
        Element scriptElement = indexDocument.head().prependElement("script");
        scriptElement.attr(SCRIPT_INITIAL, "");
        scriptElement.appendChild(new DataNode(script));
    }

    static String featureFlagsInitializer(VaadinRequest request) {
        String activators = FeatureFlags
                .get(request.getService().getContext()).getFeatures().stream()
                .filter(Feature::isEnabled).map(feature -> String
                        .format("activator(\"%s\");", feature.getId()))
                .collect(Collectors.joining("\n"));
        if (activators.isEmpty()) {
            // No feature flags enabled, so there is no need to emit the
            // updater registration script into the document.
            return "";
        }
        return """
                window.Vaadin = window.Vaadin || {};
                window.Vaadin.featureFlagsUpdaters = window.Vaadin.featureFlagsUpdaters || [];
                window.Vaadin.featureFlagsUpdaters.push((activator) => {
                """
                + activators + "\n});";
    }

    private static void addDevBundleTheme(Document document,
            VaadinContext context) {
        ApplicationConfiguration config = ApplicationConfiguration.get(context);
        if (config.getMode() == Mode.DEVELOPMENT_BUNDLE
                || (config.getMode() == Mode.PRODUCTION_PRECOMPILED_BUNDLE)) {
            try {
                BootstrapHandler.getStylesheetTags(context, "styles.css")
                        .forEach(link -> document.head().appendChild(link));
            } catch (IOException e) {
                throw new UncheckedIOException(
                        "Failed to create a tag for 'styles.css' in the document",
                        e);
            }
        }
    }

    private void applyColorScheme(Document indexDocument,
            VaadinContext context) {
        // Check for @ColorScheme annotation first
        AppShellRegistry registry = AppShellRegistry.getInstance(context);
        Class<?> shell = registry.getShell();
        if (shell != null) {
            ColorScheme colorSchemeAnnotation = shell
                    .getAnnotation(ColorScheme.class);
            if (colorSchemeAnnotation != null) {
                ColorScheme.Value colorSchemeValue = colorSchemeAnnotation
                        .value();
                String themeValue = colorSchemeValue.getThemeValue();
                if (!themeValue.isEmpty() && !themeValue.equals("normal")) {
                    Element html = indexDocument.head().parent();
                    html.attr("theme", themeValue);
                    String colorSchemeStyle = "color-scheme: "
                            + colorSchemeValue.getValue() + ";";
                    String existingStyle = html.attr("style");
                    if (existingStyle != null && !existingStyle.isBlank()) {
                        html.attr("style",
                                existingStyle.trim() + " " + colorSchemeStyle);
                    } else {
                        html.attr("style", colorSchemeStyle);
                    }
                }
            }
        }

        // Also apply from deprecated @Theme variant attribute for backwards
        // compatibility
        ThemeUtils.getThemeAnnotation(context).ifPresent(theme -> {
            String variant = theme.variant();
            if (!variant.isEmpty()) {
                indexDocument.head().parent().attr("theme", variant);
            }
        });
    }

    private void addStyleTagReferences(Document indexDocument,
            boolean productionMode) {
        int insertLocation = -1; // At the end
        if (productionMode) {
            /*
             * In production mode, the theme css is included by Vite in
             * index.html. The CSS override order has been specified so that the
             * theme should override all other CSS, so it must come last and we
             * must insert before that.
             *
             * We don't really know which link tag it is, if there are multiple,
             * so we use the first. Then all link tags override css imports.
             */
            Elements links = indexDocument.head().getElementsByTag("link");
            if (!links.isEmpty()) {
                insertLocation = indexDocument.head().childNodes()
                        .indexOf(links.first());
            }
        }

        Comment cssImportComment = new Comment("CSSImport end");
        Comment stylesheetComment = new Comment("Stylesheet end");
        indexDocument.head().insertChildren(insertLocation, cssImportComment,
                stylesheetComment);
    }

    private void redirectToOldBrowserPageWhenNeeded(Document indexDocument) {
        // Intl.Locale#getWeekInfo needs Firefox 153 (ESR), Chrome 130 or
        // Safari 17, and light-dark() needs Firefox 120, Chrome 123 or Safari
        // 17.5. Together they match the build target in vite.generated.ts
        // without turning away Chrome that is a few versions behind. The
        // script is not transpiled, so it must parse in the old browsers it
        // turns away.
        addScript(indexDocument,
                """
                        if (typeof Intl === "undefined"
                                || typeof Intl.Locale !== "function"
                                || typeof Intl.Locale.prototype.getWeekInfo !== "function"
                                || !CSS.supports("color", "light-dark(red, red)")) {
                            window.location.search='v-r=oldbrowser';
                        }
                        """);
    }

    private void catchErrorsInDevMode(Document indexDocument) {
        addScript(indexDocument, "" + //
                "window.Vaadin = window.Vaadin || {};" + //
                "window.Vaadin.ConsoleErrors = window.Vaadin.ConsoleErrors || [];"
                + //
                "const browserConsoleError = window.console.error.bind(window.console);"
                + //
                "console.error = (...args) => {" + //
                "    browserConsoleError(...args);" + //
                "    window.Vaadin.ConsoleErrors.push(args);" + //
                "};" + //
                "window.onerror = (message, source, lineno, colno, error) => {"
                + //
                "const location=source+':'+lineno+':'+colno;" + //
                "window.Vaadin.ConsoleErrors.push([message, '('+location+')']);"
                + //
                "};" + //
                "window.addEventListener('unhandledrejection', e => {" + //
                "    window.Vaadin.ConsoleErrors.push([e.reason]);" + //
                "});" //
        );
    }

    /**
     * Adds the needed overrides for the license checker to work when in
     * development mode.
     *
     * @param indexDocument
     *            the document to add the license checker to
     * @since 23.2
     */
    public static void addLicenseChecker(Document indexDocument) {
        // maybeCheck is invoked by the WC license checker
        addScript(indexDocument, "" + //
                "window.Vaadin = window.Vaadin || {};" + //
                "window.Vaadin.VaadinLicenseChecker = {" + //
                "  maybeCheck: (productInfo) => {" + //
                // This disables the license check that the web components are
                // still using
                "  }" + //
                "};" + //
                "window.Vaadin.devTools = window.Vaadin.devTools || {};"
                + "window.Vaadin.devTools.createdCvdlElements = window.Vaadin.devTools.createdCvdlElements || [];"
                + //
                "window.Vaadin.originalCustomElementDefineFn = window.Vaadin.originalCustomElementDefineFn || window.customElements.define;"
                + //
                "window.customElements.define = function (tagName, constructor, ...args) {"
                + //
                "const { cvdlName, version } = constructor;" + //
                "if (cvdlName && version) {" + //
                "  const { connectedCallback } = constructor.prototype;" + //
                "  constructor.prototype.connectedCallback = function () {" + //
                "    window.Vaadin.devTools.createdCvdlElements.push(this);" + //
                "    if (connectedCallback) {" + //
                "      connectedCallback.call(this);" + //
                "    }" + //
                "  }" + //
                "}" + //

                "window.Vaadin.originalCustomElementDefineFn.call(this, tagName, constructor, ...args);"
                + //
                "};");

    }

    private static void addScript(Document indexDocument, String script) {
        Element elm = new Element(SCRIPT);
        elm.attr(SCRIPT_INITIAL, "");
        elm.appendChild(new DataNode(script));
        indexDocument.head().insertChildren(0, elm);
    }

    private static void addScriptSrc(Document indexDocument, String scriptUrl) {
        Element elm = new Element(SCRIPT);
        elm.attr(SCRIPT_INITIAL, "");
        elm.attr("src", scriptUrl);
        indexDocument.head().appendChild(elm);
    }

    private void storeAppShellTitleToUI(Document indexDocument) {
        if (UI.getCurrent() != null) {
            Element elm = indexDocument.head().selectFirst("title");
            if (elm != null) {
                String appShellTitle = elm.text().isEmpty() ? elm.data()
                        : elm.text();
                UI.getCurrent().getInternals().setAppShellTitle(appShellTitle);
            }
        }
    }

    private void addDevTools(Document indexDocument,
            DeploymentConfiguration config, VaadinSession session,
            VaadinRequest request) {
        VaadinService service = session.getService();

        Optional<BrowserLiveReload> liveReload = BrowserLiveReloadAccessor
                .getLiveReloadFromService(service);
        Optional<Backend> maybeBackend = liveReload
                .map(BrowserLiveReload::getBackend);

        Integer liveReloadPort = null;
        VaadinContext context = service.getContext();
        if (context instanceof VaadinServletContext vaadinServletContext) {
            String customPort = (String) vaadinServletContext.getContext()
                    .getAttribute(LIVE_RELOAD_PORT_ATTR);
            if (customPort != null) {
                liveReloadPort = Integer.parseInt(customPort);
            }
        }

        ObjectNode devToolsConf = JacksonUtils.createObjectNode();
        devToolsConf.put("enable", config.isDevModeLiveReloadEnabled());
        devToolsConf.put("url",
                BootstrapHandlerHelper.getPushURL(session, request));
        devToolsConf.put("contextRelativePath",
                service.getContextRootRelativePath(request));
        maybeBackend.ifPresent(
                backend -> devToolsConf.put("backend", backend.toString()));
        if (liveReloadPort != null) {
            devToolsConf.put("liveReloadPort", liveReloadPort);
        }
        if (isAllowedDevToolsHost(config, request)) {
            devToolsConf.put("token", DevToolsToken.getToken());
        }
        devToolsConf.put("usageStatisticsEnabled",
                config.isUsageStatisticsEnabled());
        addScript(indexDocument, String.format("""
                window.Vaadin.devToolsPlugins = [];
                window.Vaadin.devToolsConf = %s;
                """, devToolsConf));

        indexDocument.body().appendChild(new Element("vaadin-dev-tools"));

        // Use direct path - the <base href> already points to the servlet root,
        // so VAADIN/... resolves correctly to {context}/{servlet}/VAADIN/...
        addScriptSrc(indexDocument, ApplicationConstants.VAADIN_PUSH_DEBUG_JS);
    }

    static boolean isAllowedDevToolsHost(AbstractConfiguration configuration,
            VaadinRequest request) {
        String remoteAddress = request.getRemoteAddr();
        String hostsAllowedFromCfg = configuration.getStringProperty(
                SERVLET_PARAMETER_DEVMODE_HOSTS_ALLOWED, null);
        String hostsAllowed = (hostsAllowedFromCfg != null
                && !hostsAllowedFromCfg.isBlank()) ? hostsAllowedFromCfg : null;

        if (!isAllowedDevToolsHost(remoteAddress, hostsAllowed, true)) {
            getLogger().debug(
                    "Dev tools access denied for remote address '{}'. Allowed hosts: [{}]",
                    remoteAddress, hostsAllowed);
            return false;
        }
        String remoteHeaderIp = configuration.getStringProperty(
                SERVLET_PARAMETER_DEVMODE_REMOTE_ADDRESS_HEADER, null);
        if (remoteHeaderIp != null) {
            String headerValue = request.getHeader(remoteHeaderIp);
            boolean allowed = isAllowedDevToolsHost(headerValue, hostsAllowed,
                    false);
            if (!allowed) {
                getLogger().debug(
                        "Dev tools access denied for address '{}' from header '{}'. Allowed hosts: [{}]",
                        headerValue, remoteHeaderIp, hostsAllowed);
            }
            return allowed;
        }

        Enumeration<String> allForwardedForHeaders = request
                .getHeaders("X-Forwarded-For");
        if (allForwardedForHeaders != null
                && allForwardedForHeaders.hasMoreElements()) {
            String forwardedFor = String.join(",",
                    Collections.list(allForwardedForHeaders));

            if (forwardedFor.contains(",")) {
                // X-Forwarded-For: <client>, <proxy1>, <proxy2>
                // Elements are comma-separated, with optional whitespace
                // surrounding the commas.
                // Validate all hops
                String[] hops = forwardedFor.split(",");
                if (hops.length > 0) {
                    boolean allAllowed = Stream.of(hops).map(String::trim)
                            .allMatch(ip -> isAllowedDevToolsHost(ip,
                                    hostsAllowed, false));
                    if (!allAllowed) {
                        getLogger().debug(
                                "Dev tools access denied. Not all X-Forwarded-For addresses are allowed."
                                        + " X-Forwarded-For: '{}'. Allowed hosts: [{}]",
                                forwardedFor, hostsAllowed);
                    }
                    return allAllowed;
                } else {
                    // Potential fake header with no addresses, e.g.
                    // 'X-Forwarded-For: ,,,'
                    getLogger().debug(
                            "Dev tools access denied because of empty or invalid X-Forwarded-For header");
                    return false;
                }

            } else {
                String trimmedForwardedFor = forwardedFor.trim();
                boolean allowed = isAllowedDevToolsHost(trimmedForwardedFor,
                        hostsAllowed, false);
                if (!allowed) {
                    getLogger().debug(
                            "Dev tools access denied for X-Forwarded-For address '{}'."
                                    + " Allowed hosts: [{}]",
                            trimmedForwardedFor, hostsAllowed);
                }
                return allowed;
            }
        }

        return true;

    }

    private static boolean isAllowedDevToolsHost(String remoteAddress,
            String hostsAllowed, boolean allowLocal) {
        if (remoteAddress == null || remoteAddress.isBlank()
                || (hostsAllowed == null && !allowLocal)) {
            // No check needed if the remote address is not available
            // or if local addresses must be rejected and there are no host
            // rules defined
            return false;
        }
        try {
            InetAddress inetAddress = InetAddress.getByName(remoteAddress);
            if (inetAddress.isLoopbackAddress()) {
                return allowLocal;
            }
        } catch (Exception e) {
            getLogger().debug(
                    "Unable to resolve remote address: '{}', so we are preventing the web socket connection",
                    remoteAddress, e);
            return false;
        }

        if (hostsAllowed != null) {
            // Allowed hosts set
            String[] allowedHosts = hostsAllowed.split(",");

            for (String allowedHost : allowedHosts) {
                if (FileIOUtils.wildcardMatch(remoteAddress,
                        allowedHost.trim())) {
                    return true;
                }
            }
        }

        return false;
    }

    private void addInitialFlow(ObjectNode initialJson, Document indexDocument,
            VaadinRequest request) {
        SpringCsrfTokenUtil.addTokenAsMetaTagsToHeadIfPresentInRequest(
                indexDocument.head(), request);
        // The < symbol is escaped so that values in the JSON (e.g. a
        // </script> or <!-- coming from the request) cannot break out of the
        // inline script element. In valid JSON < can only appear inside string
        // literals, where \x3C is an equivalent JavaScript escape.
        String json = initialJson.toString().replace("<", "\\x3C");
        Element elm = new Element(SCRIPT);
        elm.attr(SCRIPT_INITIAL, "");
        elm.appendChild(new DataNode("window.Vaadin = window.Vaadin || {};"
                + "window.Vaadin.Flow = window.Vaadin.Flow || {};"
                + BootstrapHandler.READY_JS + "window.Vaadin.TypeScript= "
                + json + ";"));
        indexDocument.head().insertChildren(0, elm);
    }

    private void includeInitialUidl(ObjectNode initialJson,
            VaadinSession session, VaadinRequest request,
            VaadinResponse response) {
        ObjectNode initial = getInitialJson(request, response, session);
        initialJson.set(SCRIPT_INITIAL, initial);
    }

    @Override
    protected boolean canHandleRequest(VaadinRequest request) {
        return isRequestForHtml(request)
                && !BootstrapHandler.isFrameworkInternalRequest(request)
                && !BootstrapHandler.isVaadinStaticFileRequest(request)
                && request.getService().getBootstrapUrlPredicate()
                        .isValidUrl(request);
    }

    @Override
    protected void initializeUIWithRouter(BootstrapContext context, UI ui) {
        if (context.getService().getBootstrapInitialPredicate()
                .includeInitialUidl(context.getRequest())) {
            ui.getInternals().getRouter().initializeUI(ui, context.getRoute());
        }
    }

    private void configureErrorDialogStyles(Document document) {
        Element styles = document.createElement("style");
        document.head().appendChild(styles);
        setupErrorDialogs(styles);
    }

    private void configureHiddenElementStyles(Document document) {
        Element styles = document.createElement("style");
        document.head().appendChild(styles);
        setupHiddenElement(styles);
    }

    private static void prependBaseHref(VaadinRequest request,
            Document indexDocument) {
        Elements base = indexDocument.head().getElementsByTag("base");
        String baseHref = getServiceUrl(request);
        if (base.isEmpty()) {
            indexDocument.head().prependElement("base").attr("href", baseHref);
        } else {
            base.first().attr("href", baseHref);
        }
    }

    private static Document getCachedIndexHtmlDocument(VaadinService service) {
        return service.getContext().getAttribute(IndexHtmlHolder.class,
                () -> new IndexHtmlHolder(service)).getDocument();
    }

    private static Document getIndexHtmlDocument(VaadinService service)
            throws IOException {
        DeploymentConfiguration config = service.getDeploymentConfiguration();
        String index;
        try {
            index = FrontendUtils.getIndexHtmlContent(service);
        } catch (IOException e) {
            if (config.getMode() == Mode.DEVELOPMENT_FRONTEND_LIVERELOAD) {
                throw new IOException(
                        "Unable to fetch index.html from the frontend development server, check the server logs that it is running");
            } else {
                throw new IOException(
                        "Unable to find index.html. It should be available on the classpath");
            }
        }
        if (index == null) {
            if (config.isProductionMode()) {
                throw new IOException(
                        "Unable to find index.html. It should be available on the classpath when running in production mode");
            } else {
                throw new IOException(
                        "Unable to find index.html. It should be available in the frontend folder when running in development mode");
            }
        }

        Document indexHtmlDocument = Jsoup.parse(index);
        Mode mode = config.getMode();
        if (mode.isProduction()) {
            // The index.html is fetched from the bundle so it includes the
            // entry point javascripts
        } else if (mode == Mode.DEVELOPMENT_BUNDLE) {
            // When running without a frontend server, the index.html comes
            // directly from the frontend folder and the JS entrypoint(s) need
            // to be added
            addGeneratedIndexContent(indexHtmlDocument, getStatsJson(config));
        }
        modifyIndexHtmlForVite(indexHtmlDocument);
        return indexHtmlDocument;
    }

    protected static void addGeneratedIndexContent(Document targetDocument,
            ObjectNode statsJson) {

        ArrayNode indexHtmlGeneratedRows = (ArrayNode) statsJson
                .get("indexHtmlGenerated");

        List<String> toAdd = new ArrayList<>(JacksonUtils
                .stream(indexHtmlGeneratedRows).map(JsonNode::asText).toList());

        for (String row : toAdd) {
            targetDocument.head().append(row);
        }
    }

    private static void modifyIndexHtmlForVite(Document indexHtmlDocument) {
        // Workaround for https://github.com/vitejs/vite/issues/5142
        indexHtmlDocument.head().prepend(
                "<script type='text/javascript'>window.JSCompiler_renameProperty = function(a) { return a;}</script>");
    }

    static void addCommercialBanner(DeploymentConfiguration config,
            Document indexDocument) {
        System.clearProperty("vaadin." + Constants.COMMERCIAL_BANNER_TOKEN);
        if (config.isProductionMode() && config
                .getBooleanProperty(Constants.COMMERCIAL_BANNER_TOKEN, false)) {
            Element elm = new Element(SCRIPT);
            elm.attr(SCRIPT_INITIAL, "");
            elm.attr("type", "module");
            elm.appendChild(new DataNode(
                    """
                            const root = document.body.attachShadow({ mode: 'closed' })
                            root.innerHTML = '<slot></slot><vaadin-commercial-banner></vaadin-commercial-banner>'
                            """));
            indexDocument.head().insertChildren(0, elm);
        }
    }

    // Holds parsed index.html to avoid re-parsing on every request in
    // production mode
    //
    // This holder is supposed to be stored as a VaadinContext attribute
    //
    // Note: IndexHtmlHolder is not really serializable, but I can't come up
    // with
    // circumstances under which it'll break. It seems unlikely that
    // VaadinContext
    // will be serialized/deserialized.
    static final class IndexHtmlHolder implements Serializable {
        private final transient Document indexHtmlDocument;

        private IndexHtmlHolder(VaadinService service) {
            try {
                this.indexHtmlDocument = getIndexHtmlDocument(service);
                this.indexHtmlDocument.outputSettings().prettyPrint(false);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private Document getDocument() {
            return this.indexHtmlDocument.clone();
        }
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(IndexHtmlRequestHandler.class);
    }

}
