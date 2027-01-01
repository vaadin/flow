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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.type.TypeReference;

import com.vaadin.flow.component.ShortcutRegistration;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.ContentSecurityPolicyViolationException;
import com.vaadin.flow.server.VaadinService;

/**
 * Reports calls to APIs that send JavaScript to the browser as a string, which
 * the browser compiles with <code>new Function</code> and a strict Content
 * Security Policy without <code>unsafe-eval</code> blocks.
 * <p>
 * What happens depends on the {@link ContentSecurityPolicyMode} of the current
 * service: nothing in {@link ContentSecurityPolicyMode#OFF}, a warning logged
 * once per call site and detail in {@link ContentSecurityPolicyMode#WARN}, and
 * a {@link ContentSecurityPolicyViolationException} in
 * {@link ContentSecurityPolicyMode#STRICT}. Every string-based call is
 * reported, including the ones that Vaadin itself makes. Both the warning and
 * the exception carry a stack trace that starts at the API and leads to the
 * code that called it. When the stack reaches no code outside Flow, e.g. for
 * JavaScript sent while the response is written, the message says that the
 * stack trace does not reach the code that set the JavaScript.
 * <p>
 * It also logs the violations that the browser reports for the policy of the
 * page, see {@link #listenForBrowserReports(UI)}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.4
 */
public final class ContentSecurityPolicyViolationReporter {

    private static final String MESSAGE = "JavaScript is sent to the browser as a string, which the browser has to compile and a Content Security Policy without 'unsafe-eval' blocks.";

    private static final String TRACE_REACHES_CALLER = " The stack trace leads from the API to the code that called it.";

    private static final String TRACE_ENDS_IN_FLOW = " The JavaScript was sent while the response was written, so the stack trace does not reach the code that set it.";

    // What each call site has logged, by the detail and the JavaScript it was
    // for. Bounded by the number of call sites in the code, times
    // MAX_LOGGED_PER_CALL_SITE, for each service
    private static final Map<VaadinService, Map<String, Set<String>>> warnedCalls = Collections
            .synchronizedMap(new WeakHashMap<>());

    // A call site that builds its string from changing values would otherwise
    // log, and keep, one entry for each value
    private static final int MAX_LOGGED_PER_CALL_SITE = 10;

    private static final String NO_MORE_FROM_CALL_SITE = """
            This call site has now logged %d different reports, so further \
            ones from it are not logged.""".formatted(MAX_LOGGED_PER_CALL_SITE);

    // The different JavaScript that each call site reported, up to
    // VARYING_JAVASCRIPT_COUNT, to tell when a call site builds its string from
    // changing values. Bounded by the number of call sites, for each service
    private static final Map<VaadinService, Map<String, Set<String>>> sentJavaScript = Collections
            .synchronizedMap(new WeakHashMap<>());

    // A helper that sends a few constant strings from one line is fine, since
    // each of them can be declared; this many is taken as a changing string
    private static final int VARYING_JAVASCRIPT_COUNT = 5;

    private static final String VARYING_JAVASCRIPT = """
            This call site has sent %d or more different JavaScript strings, so \
            the string is probably built from values that change. A declaration \
            matches one exact string only, so @JsStringFallback does not support \
            strings like this. In your own code, declare the JavaScript once \
            and pass the changing values as parameters ($0, $1, ...). For an \
            add-on, the add-on itself has to change: ask its maintainers to \
            pass the values as parameters or to use a @JsDefinition.
            """
            .formatted(VARYING_JAVASCRIPT_COUNT);

    private static final String BROWSER_REPORTS_EVENT = "vaadin-content-security-policy-violations";

    private static final TypeReference<List<BrowserReport>> BROWSER_REPORTS_TYPE = new TypeReference<>() {
    };

    // What has been logged of what the browsers reported, for each service,
    // so that a violation that every page load reports is logged once
    private static final Map<VaadinService, LoggedBrowserReports> loggedBrowserReports = Collections
            .synchronizedMap(new WeakHashMap<>());

    // The client sends the reports, so the set starts over rather than grow
    // without bound
    private static final int MAX_REMEMBERED_BROWSER_REPORTS = 1000;

    // Flow's client code sends at most this many from a page. A client that
    // sends more must not flood the log
    private static final int MAX_BROWSER_REPORTS_PER_UI = 100;

    // The browser sends these values, so a long one is cut to keep the log
    // readable
    private static final int MAX_BROWSER_VALUE_LENGTH = 200;

    private static final String NO_MORE_FROM_PAGE = """
            The page has now sent %d Content Security Policy violation \
            reports, so further ones from it are not logged."""
            .formatted(MAX_BROWSER_REPORTS_PER_UI);

    // Also the Unicode line and paragraph separators, which some log viewers
    // show as a line break
    private static final Pattern CONTROL_CHARACTERS = Pattern
            .compile("[\\p{Cc}\\p{Zl}\\p{Zp}]");

    // A blocked URL of these schemes is allowed by its origin, which is also
    // what identifies the violation
    private static final Pattern URL_ORIGIN = Pattern
            .compile("^(?:https?|wss?)://[^/?#]*", Pattern.CASE_INSENSITIVE);

    private ContentSecurityPolicyViolationReporter() {
        // Only static helpers
    }

    /**
     * Reports a call to an API that sends JavaScript to the browser as a
     * string. Called by the API itself, which is where the stack trace of the
     * report starts.
     * <p>
     * A warning is logged once per call site. Use
     * {@link #reportStringJavaScript(String)} when the call site does not tell
     * what is reported, e.g. when a component reports from an action that runs
     * before the client response.
     *
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringJavaScript() {
        report(null, null, null);
    }

    /**
     * Reports a call to an API that sends JavaScript to the browser as a
     * string, with a detail that tells what is reported. Called by the API
     * itself, which is where the stack trace of the report starts.
     * <p>
     * The detail is added to the message as it is, after "The JavaScript is
     * in", so the caller quotes the JavaScript itself but not the rest of the
     * detail. For example, the detail
     * <code>the option "series[2].formatter"</code> gives
     * <code>The JavaScript is in the option "series[2].formatter".</code>
     * <p>
     * A warning is logged once per call site and detail. The detail identifies
     * the report when the call site alone does not, e.g. when a component
     * reports from an action that runs before the client response, where the
     * stack does not reach the application code that set the JavaScript. Use
     * {@link #reportStringJavaScript()} when the call site is enough, and
     * {@link #reportStringJavaScript(String, String)} to also say how to fix
     * it.
     *
     * @param detail
     *            a short description of where the JavaScript is, with the
     *            JavaScript quoted, not <code>null</code>
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringJavaScript(String detail) {
        Objects.requireNonNull(detail, "The detail must not be null");
        report(detail, null, null);
    }

    /**
     * Reports a call to an API that sends JavaScript to the browser as a
     * string, with a detail that tells what is reported and a fix that tells
     * how to declare it instead. Called by the API itself, which is where the
     * stack trace of the report starts.
     * <p>
     * The detail is added to the message as it is, after "The JavaScript is
     * in", and the fix follows as a sentence of its own. For example, the
     * detail
     * <code>the LitRenderer template "&lt;span&gt;${item.name}&lt;/span&gt;"</code>
     * and the fix
     * <code>Declare it as a CompiledLitTemplate in a JsSnippets interface</code>
     * give
     * <code>The JavaScript is in the LitRenderer template "&lt;span&gt;${item.name}&lt;/span&gt;". Declare it as a CompiledLitTemplate in a JsSnippets interface.</code>
     * <p>
     * A warning is logged once per call site and detail, as for
     * {@link #reportStringJavaScript(String)}.
     *
     * @param detail
     *            a short description of where the JavaScript is, with the
     *            JavaScript quoted, not <code>null</code>
     * @param fix
     *            what to do instead, as one or more sentences, not
     *            <code>null</code>
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringJavaScript(String detail, String fix) {
        Objects.requireNonNull(detail, "The detail must not be null");
        Objects.requireNonNull(fix, "The fix must not be null");
        report(detail, fix, null);
    }

    /**
     * Reports a call to <code>executeJs</code> with a string expression. Called
     * by the API itself, which is where the stack trace of the report starts.
     * <p>
     * The message adds a declared method for the expression, ready to paste,
     * and says how to use it: called through <code>executeJs(Class)</code> when
     * the call is in code the developer can change, or in an interface marked
     * with {@link com.vaadin.flow.js.JsStringFallback} when it is in an add-on
     * that the developer can not change. A warning is logged once per call site
     * and expression, so a call site that sends different strings, such as one
     * that concatenates values into them, is reported for each of them.
     *
     * @param expression
     *            the expression that is sent, not <code>null</code>
     * @param parameterCount
     *            the number of parameters the expression is sent with
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringExecuteJs(String expression,
            int parameterCount) {
        Objects.requireNonNull(expression, "The expression must not be null");
        report(null, null, new ExecuteJsCall(expression, parameterCount));
    }

    /**
     * Reports a function created from a string body, as
     * <code>JsFunction.of</code> and the string <code>addJsInitializer</code>
     * do. Called by the API itself, which is where the stack trace of the
     * report starts.
     * <p>
     * Like {@link #reportStringExecuteJs(String, int)}, the message adds the
     * declared method for the body and says how to use it.
     *
     * @param body
     *            the body of the function, not <code>null</code>
     * @param captureCount
     *            the number of values the function captures
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringFunction(String body, int captureCount) {
        Objects.requireNonNull(body, "The body must not be null");
        report(null, null,
                new FunctionBody(body, captureCount, List.of(), false));
    }

    /**
     * Reports a function created from a string body that is then given the
     * names of its runtime arguments with
     * <code>JsFunction.withArguments</code>. Called by the API itself, which is
     * where the stack trace of the report starts.
     * <p>
     * Like {@link #reportStringFunction(String, int)}, the message adds the
     * declared method for the body, here with the names in
     * <code>@JsFunctionParameterNames</code>.
     *
     * @param body
     *            the body of the function, not <code>null</code>
     * @param captureCount
     *            the number of values the function captures
     * @param argumentNames
     *            the names of the runtime arguments, not <code>null</code>
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringFunction(String body, int captureCount,
            List<String> argumentNames) {
        Objects.requireNonNull(body, "The body must not be null");
        Objects.requireNonNull(argumentNames,
                "The argument names must not be null");
        report(null, null, new FunctionBody(body, captureCount,
                List.copyOf(argumentNames), false));
    }

    /**
     * Reports a dynamic import given as a string expression. Called by the API
     * itself, which is where the stack trace of the report starts.
     * <p>
     * Like {@link #reportStringExecuteJs(String, int)}, the message adds the
     * declared method for the expression and says how to use it.
     *
     * @param expression
     *            the expression that returns a <code>Promise</code>, not
     *            <code>null</code>
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringDynamicImport(String expression) {
        Objects.requireNonNull(expression, "The expression must not be null");
        report(null, null, new FunctionBody(expression, 0, List.of(), true));
    }

    /**
     * Reports an event filter given as a string expression. Called by the API
     * itself, which is where the stack trace of the report starts.
     * <p>
     * The message says how to declare the filter: as a filter snippet when the
     * call is in code the developer can change, or in
     * {@link com.vaadin.flow.js.JsStringFallback#filters()} when it is in an
     * add-on.
     *
     * @param filter
     *            the filter, not <code>null</code>
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringFilter(String filter) {
        Objects.requireNonNull(filter, "The filter must not be null");
        report(null, null, new Filter(filter));
    }

    /**
     * Reports event data values given as string expressions. Called by the API
     * itself, which is where the stack trace of the report starts.
     * <p>
     * The message says how to declare the values: as event data snippets when
     * the call is in code the developer can change, or in
     * {@link com.vaadin.flow.js.JsStringFallback#eventData()} when it is in an
     * add-on.
     *
     * @param eventData
     *            the values the browser would compile, possibly mapped to an
     *            element, not <code>null</code> and not empty
     * @throws ContentSecurityPolicyViolationException
     *             in the {@link ContentSecurityPolicyMode#STRICT} mode
     */
    public static void reportStringEventData(List<String> eventData) {
        Objects.requireNonNull(eventData, "The event data must not be null");
        report(null, null, new EventData(eventData.stream()
                .map(BundledEventData::getExpression).toList()));
    }

    /**
     * Checks whether string JavaScript is reported for the current service,
     * i.e. whether its {@link ContentSecurityPolicyMode} is
     * {@link ContentSecurityPolicyMode#WARN} or
     * {@link ContentSecurityPolicyMode#STRICT}. A caller that does extra work
     * to collect what it reports, e.g. to find the detail for
     * {@link #reportStringJavaScript(String)}, can skip that work when this
     * returns <code>false</code>.
     *
     * @return <code>true</code> if reports are logged or thrown,
     *         <code>false</code> if they are ignored
     */
    public static boolean isEnabled() {
        return isEnabled(
                getContentSecurityPolicyMode(VaadinService.getCurrent()));
    }

    /**
     * Logs the violations of a report-only Content Security Policy that the
     * browser reports for the page of the given UI. Does nothing in the
     * {@link ContentSecurityPolicyMode#OFF} mode.
     * <p>
     * The policy Vaadin sends is report-only in the
     * {@link ContentSecurityPolicyMode#WARN} mode, and in the
     * {@link ContentSecurityPolicyMode#STRICT} mode in development mode. A
     * security framework can also send a report-only policy in the
     * {@link ContentSecurityPolicyMode#STRICT} mode in production mode. Flow's
     * client code does not send the violations of an enforced policy.
     * <p>
     * The browser reports what the policy would block, such as an inline script
     * without the nonce, a string compiled as JavaScript or a resource from
     * another origin. Flow's client code collects the reports from when it
     * loads, and sends them once the UI is connected. Each report is logged as
     * a warning that names the directive, what the policy would block and
     * where, but has no Java stack trace. The query and fragment of a URL are
     * left out. A violation of a URL is identified by the origin of the URL,
     * and a violation of inline code by the beginning of the code, when the
     * browser reports it. A violation that the service has already logged is
     * not logged again. The service remembers up to 1000 logged violations and
     * then starts over, so a violation can be logged again. At most 100 reports
     * are taken from a UI, and the last one taken says so.
     *
     * @param ui
     *            the UI whose page reports the violations, not
     *            <code>null</code>
     */
    public static void listenForBrowserReports(UI ui) {
        VaadinService service = VaadinService.getCurrent();
        DeploymentConfiguration configuration = (service == null) ? null
                : service.getDeploymentConfiguration();
        if (configuration == null || configuration
                .getContentSecurityPolicyMode() == ContentSecurityPolicyMode.OFF) {
            return;
        }
        AtomicInteger received = new AtomicInteger();
        // The listener is kept in the UI, so it gets the service of the
        // request rather than capturing it
        ui.getElement().addEventListener(BROWSER_REPORTS_EVENT,
                event -> logBrowserReports(VaadinService.getCurrent(), received,
                        event.getEventDetail(BROWSER_REPORTS_TYPE)))
                .addEventDetail().allowInert()
                // The client does not send the reports again, and the state
                // of the UI does not change what they report
                .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);
    }

    private static void logBrowserReports(@Nullable VaadinService service,
            AtomicInteger received, @Nullable List<BrowserReport> reports) {
        if (service == null || reports == null) {
            return;
        }
        LoggedBrowserReports logged = loggedBrowserReports
                .computeIfAbsent(service, k -> new LoggedBrowserReports());
        Logger logger = LoggerFactory
                .getLogger(ContentSecurityPolicyViolationReporter.class);
        for (BrowserReport report : reports) {
            // The client sends the reports, so an item can be anything
            if (report != null
                    && !logBrowserReport(logger, logged, received, report)) {
                return;
            }
        }
    }

    // Returns false when the UI has already sent the most reports it may, so
    // the report is dropped
    private static boolean logBrowserReport(Logger logger,
            LoggedBrowserReports logged, AtomicInteger received,
            BrowserReport report) {
        int count = received.incrementAndGet();
        if (count > MAX_BROWSER_REPORTS_PER_UI) {
            return false;
        }
        boolean isNew = logged.add(report.key());
        boolean last = count == MAX_BROWSER_REPORTS_PER_UI;
        if ((isNew || last) && logger.isWarnEnabled()) {
            String message = isNew ? report.describe() : null;
            if (last) {
                message = (message == null) ? NO_MORE_FROM_PAGE
                        : (message + "\n" + NO_MORE_FROM_PAGE);
            }
            logger.warn(message);
        }
        return true;
    }

    /**
     * The keys of the browser reports that a service has logged. Several
     * requests can report at once.
     */
    private static final class LoggedBrowserReports {

        private final Set<String> keys = new HashSet<>();

        /**
         * Remembers the key, starting over when too many are remembered.
         *
         * @return whether the key is new, i.e. the report is to be logged
         */
        synchronized boolean add(String key) {
            boolean isNew = keys.add(key);
            if (isNew && keys.size() > MAX_REMEMBERED_BROWSER_REPORTS) {
                keys.clear();
                keys.add(key);
            }
            return isNew;
        }
    }

    /**
     * A violation as the browser reports it in a
     * <code>securitypolicyviolation</code> event.
     */
    private record BrowserReport(@Nullable String effectiveDirective,
            @Nullable String blockedURI, @Nullable String sourceFile,
            int lineNumber, int columnNumber, @Nullable String sample) {

        // Every URL of an origin is allowed by the same source, and inline
        // code at the same place, such as event handlers that Flow's client
        // code adds, differs by the code
        String key() {
            String blocked = clean(blockedURI);
            String target = findOrigin(blocked).orElse(blocked);
            if ("inline".equals(blocked)) {
                target += '\n' + clean(sample);
            }
            return clean(effectiveDirective) + '\n' + target + '\n'
                    + clean(withoutQuery(sourceFile)) + '\n' + lineNumber + '\n'
                    + columnNumber;
        }

        String describe() {
            String blocked = clean(withoutQuery(blockedURI));
            StringBuilder message = new StringBuilder(
                    "The browser reports a Content Security Policy violation: "
                            + "the directive \"")
                    .append(clean(effectiveDirective))
                    .append("\" would block ");
            switch (blocked) {
            case "inline" ->
                message.append(clean(effectiveDirective).startsWith("style")
                        ? "an inline style"
                        : ("inline JavaScript, such as a script without "
                                + "the nonce of the page or an event "
                                + "handler attribute"));
            case "eval" -> message.append(
                    "compiling a string as JavaScript, such as with eval or "
                            + "new Function");
            default -> message.append('"').append(blocked).append('"');
            }
            String source = clean(withoutQuery(sourceFile));
            if (!source.isEmpty()) {
                message.append(", in ").append(source);
                if (lineNumber > 0) {
                    message.append(':').append(lineNumber);
                    if (columnNumber > 0) {
                        message.append(':').append(columnNumber);
                    }
                }
            }
            message.append('.');
            String cleanSample = clean(sample);
            if (!cleanSample.isEmpty()) {
                message.append(" It begins with \"").append(cleanSample)
                        .append("\".");
            }
            message.append(" The policy is report-only, so nothing is blocked "
                    + "yet, but enforcing the policy would block it.");
            Optional<String> origin = findOrigin(blocked);
            if (origin.isPresent()
                    && clean(effectiveDirective).startsWith("script-src")) {
                // The browser ignores host sources next to 'strict-dynamic'
                message.append(" To allow it, load the script with a "
                        + "<script> element of the page, which gets the "
                        + "nonce, or from a script that is already trusted.");
            } else if (origin.isPresent()) {
                message.append(" To allow it, add \"").append(origin.get())
                        .append("\" to the directive through "
                                + "IndexHtmlResponse.getContentSecurityPolicy() "
                                + "in an IndexHtmlRequestListener, or in "
                                + "VaadinSecurityConfigurer.contentSecurityPolicy() "
                                + "when Spring Security sends the policy.");
            }
            return message.toString();
        }

        private static Optional<String> findOrigin(String url) {
            Matcher origin = URL_ORIGIN.matcher(url);
            return origin.find() ? Optional.of(origin.group())
                    : Optional.empty();
        }

        // A query can carry a secret, such as the signature of a signed URL
        private static @Nullable String withoutQuery(@Nullable String url) {
            if (url == null || !URL_ORIGIN.matcher(url).find()) {
                return url;
            }
            int end = url.length();
            for (char separator : new char[] { '?', '#' }) {
                int index = url.indexOf(separator);
                if (index >= 0) {
                    end = Math.min(end, index);
                }
            }
            return url.substring(0, end);
        }

        // The values come from the browser, so a line break must not start
        // what looks like another log entry
        private static String clean(@Nullable String value) {
            if (value == null) {
                return "";
            }
            String clean = CONTROL_CHARACTERS.matcher(value).replaceAll(" ");
            return (clean.length() > MAX_BROWSER_VALUE_LENGTH)
                    ? (clean.substring(0, MAX_BROWSER_VALUE_LENGTH) + "...")
                    : clean;
        }
    }

    private static boolean isEnabled(ContentSecurityPolicyMode mode) {
        return (mode == ContentSecurityPolicyMode.WARN)
                || (mode == ContentSecurityPolicyMode.STRICT);
    }

    private static ContentSecurityPolicyMode getContentSecurityPolicyMode(
            VaadinService service) {
        // No service outside of a request or UI.access, e.g. for a component
        // built in a background thread before it is attached, and no
        // configuration for a service created with the no-argument
        // constructor: there is no mode to apply then
        DeploymentConfiguration configuration = (service == null) ? null
                : service.getDeploymentConfiguration();
        return (configuration == null) ? ContentSecurityPolicyMode.OFF
                : configuration.getContentSecurityPolicyMode();
    }

    /**
     * JavaScript sent as a string that the message can say how to declare.
     * <p>
     * Whether the call is in code the developer can change decides between
     * using the declared JavaScript directly and declaring a fallback for the
     * string. The stack can not tell: an add-on and the application are both
     * application code there, and an application can have its own code in jars.
     * So each message describes both.
     */
    private sealed interface StringJavaScript {

        /**
         * What tells this JavaScript apart from other JavaScript reported from
         * the same call site.
         */
        String key();

        /**
         * The part of the message that says how to declare the JavaScript.
         *
         * @param name
         *            the name to suggest for the declared method
         * @param stack
         *            the stack, starting at the API
         */
        String describeFix(String name, StackTraceElement[] stack);
    }

    private record ExecuteJsCall(String expression,
            int parameterCount) implements StringJavaScript {

        @Override
        public String key() {
            return "executeJs " + parameterCount + ":" + expression;
        }

        @Override
        public String describeFix(String name, StackTraceElement[] stack) {
            // The API is the first frame: Element.executeJs or Page.executeJs
            String target = stack[0].getClassName().equals(Page.class.getName())
                    ? "page"
                    : "element";
            return """
                     Declare the JavaScript in a @JsDefinition interface, for \
                    example:

                        @JsDefinition
                        public interface YourJs extends JsInvokers {
                            @JsExpression("%s")
                            PendingJavaScriptResult %s(%s);
                        }

                    If this call is in your own code, call that method instead \
                    of sending the string: %s.executeJs(YourJs.class).%s(%s). \
                    If the call is in an add-on that you can not change, also \
                    add @JsStringFallback to the interface, next to \
                    @JsDefinition. Then the string call runs the method from \
                    the bundle.
                    """.formatted(escapeJavaString(expression), name,
                    declareParameters(parameterCount), target, name,
                    passArguments(parameterCount));
        }
    }

    private record FunctionBody(String body, int captureCount,
            List<String> argumentNames,
            boolean dynamicImport) implements StringJavaScript {

        @Override
        public String key() {
            return "function " + captureCount + argumentNames + ":" + body;
        }

        @Override
        public String describeFix(String name, StackTraceElement[] stack) {
            String function = "JsSnippets.of(YourFunctions.class)." + name + "("
                    + passArguments(captureCount) + ")";
            String use;
            if (dynamicImport) {
                use = "page.addDynamicImport(" + function + ")";
            } else if (isCalledBy(stack, Element.class, "addJsInitializer")) {
                use = "element.addJsInitializer(" + function + ")";
            } else if (isCalledBy(stack, ShortcutRegistration.class,
                    "toLocatorFunction")) {
                use = "Shortcuts.setShortcutListenOnElementLocator(" + function
                        + ", listenOnComponent)";
            } else {
                use = function;
            }
            return """
                     Declare the function in a @JsDefinition interface, for \
                    example:

                        @JsDefinition
                        public interface YourFunctions extends JsSnippets {
                            @JsExpression("%s")
                    %s        JsFunction %s(%s);
                        }

                    If this call is in your own code, create the function from \
                    that method instead of from the string: %s. If the call is \
                    in an add-on that you can not change, also add \
                    @JsStringFallback to the interface, next to @JsDefinition. \
                    Then the string runs the function from the bundle.%s
                    """.formatted(escapeJavaString(body), declareNames(), name,
                    declareParameters(captureCount), use, namesHint());
        }

        private String declareNames() {
            if (argumentNames.isEmpty()) {
                return "";
            }
            return "        @JsFunctionParameterNames({ " + argumentNames
                    .stream().map(argument -> "\"" + argument + "\"")
                    .collect(Collectors.joining(", ")) + " })\n";
        }

        private String namesHint() {
            if (dynamicImport || !argumentNames.isEmpty()) {
                return "";
            }
            return " If the code then calls withArguments on the function, "
                    + "add @JsFunctionParameterNames with the same names to "
                    + "the method.";
        }

        /**
         * Whether the given method of the given class is between the API and
         * the application code, such as the string initializer of an element
         * that creates its function with <code>JsFunction.of</code>.
         */
        private static boolean isCalledBy(StackTraceElement[] stack,
                Class<?> type, String method) {
            for (StackTraceElement frame : stack) {
                if (frame.getClassName().equals(type.getName())
                        && frame.getMethodName().equals(method)) {
                    return true;
                }
                if (StackTraceUtil.isApplicationClass(frame.getClassName())) {
                    return false;
                }
            }
            return false;
        }
    }

    private record Filter(String filter) implements StringJavaScript {

        @Override
        public String key() {
            return "filter " + filter;
        }

        @Override
        public String describeFix(String name, StackTraceElement[] stack) {
            String escaped = escapeJavaString(filter);
            return """
                     If this call is in your own code, declare the filter in a \
                    @JsDefinition interface and set it with \
                    registration.setFilterExpression(JsSnippets.of(YourEventJs.class).%s()) \
                    instead of setFilter:

                        @JsDefinition
                        public interface YourEventJs extends JsSnippets {
                            @JsExpression("return (%s);")
                            DomEventFilter %s();
                        }

                    If the call is in an add-on that you can not change, list \
                    the filter on a @JsDefinition interface instead. Then \
                    setting it runs a function from the bundle:

                        @JsDefinition
                        @JsStringFallback(filters = "%s")
                        public interface YourFallbacks extends JsSnippets {
                        }
                    """
                    .formatted(name, escaped, name, escaped);
        }
    }

    private record EventData(List<String> values) implements StringJavaScript {

        @Override
        public String key() {
            return "eventData " + String.join("\n", values);
        }

        @Override
        public String describeFix(String name, StackTraceElement[] stack) {
            StringBuilder methods = new StringBuilder();
            List<String> names = new ArrayList<>();
            for (int index = 0; index < values.size(); index++) {
                String methodName = index == 0 ? name : (name + (index + 1));
                names.add(methodName);
                methods.append(index == 0 ? "" : "\n").append("""
                                @JsExpression("return (%s);")
                                DomEventData<Object> %s();
                        """.formatted(escapeJavaString(values.get(index)),
                        methodName));
            }
            String listed = values.stream()
                    .map(value -> "\"" + escapeJavaString(value) + "\"")
                    .collect(Collectors.joining(", "));
            if (values.size() > 1) {
                listed = "{ " + listed + " }";
            }
            return """
                     If this call is in your own code, declare the event data \
                    in a @JsDefinition interface. Keep what \
                    JsSnippets.of(YourEventJs.class).%s() returns, add it with \
                    registration.addEventData instead of the string, and read \
                    the value with event.getEventData for the same object:

                        @JsDefinition
                        public interface YourEventJs extends JsSnippets {
                    %s    }

                    If the call is in an add-on that you can not change, list \
                    the event data on a @JsDefinition interface instead. Then \
                    adding it runs a function from the bundle, and the value is \
                    read under the same string as before:

                        @JsDefinition
                        @JsStringFallback(eventData = %s)
                        public interface YourFallbacks extends JsSnippets {
                        }
                    """
                    .formatted(String.join("(), ", names), methods, listed);
        }
    }

    private static void report(@Nullable String detail, @Nullable String fix,
            @Nullable StringJavaScript javaScript) {
        VaadinService service = VaadinService.getCurrent();
        ContentSecurityPolicyMode mode = getContentSecurityPolicyMode(service);
        if (!isEnabled(mode)) {
            return;
        }

        StackTraceElement[] fullStack = new Throwable().getStackTrace();
        // Start the trace at the API rather than at the two methods of this
        // class
        StackTraceElement[] stack = Arrays.copyOfRange(fullStack, 2,
                fullStack.length);
        String message = MESSAGE;
        if (reachesCodeOutsideFlow(stack)) {
            message += TRACE_REACHES_CALLER;
        } else {
            message += TRACE_ENDS_IN_FLOW;
        }
        if (detail != null) {
            message += " The JavaScript is in " + endSentence(detail);
        }
        if (fix != null) {
            message += " " + endSentence(fix);
        }
        if (javaScript != null) {
            message += javaScript.describeFix(suggestMethodName(stack), stack);
            Set<String> sent = sentJavaScript
                    .computeIfAbsent(service, k -> new ConcurrentHashMap<>())
                    .computeIfAbsent(getCallSite(stack), k -> new HashSet<>());
            boolean varying;
            synchronized (sent) {
                if (sent.size() < VARYING_JAVASCRIPT_COUNT) {
                    sent.add(javaScript.key());
                }
                varying = sent.size() >= VARYING_JAVASCRIPT_COUNT;
            }
            if (varying) {
                message += "\n" + VARYING_JAVASCRIPT;
            }
        }
        ContentSecurityPolicyViolationException violation = new ContentSecurityPolicyViolationException(
                message);
        violation.setStackTrace(stack);

        if (mode == ContentSecurityPolicyMode.STRICT) {
            throw violation;
        }
        // Different details or JavaScript from one call site are different
        // reports, since each needs its own declaration
        String report = (detail == null ? "" : detail) + '\n'
                + (javaScript == null ? "" : javaScript.key());
        Set<String> logged = warnedCalls
                .computeIfAbsent(service, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(getCallSite(stack), k -> new HashSet<>());
        synchronized (logged) {
            if (logged.size() >= MAX_LOGGED_PER_CALL_SITE
                    || !logged.add(report)) {
                return;
            }
            if (logged.size() == MAX_LOGGED_PER_CALL_SITE) {
                message += "\n" + NO_MORE_FROM_CALL_SITE;
            }
        }
        LoggerFactory.getLogger(ContentSecurityPolicyViolationReporter.class)
                .warn(message, violation);
    }

    private static String declareParameters(int count) {
        return IntStream.range(0, count).mapToObj(index -> "Object arg" + index)
                .collect(Collectors.joining(", "));
    }

    private static String passArguments(int count) {
        return IntStream.range(0, count).mapToObj(index -> "arg" + index)
                .collect(Collectors.joining(", "));
    }

    /**
     * Finds the frame of the code that made the call: the first frame of a
     * class that {@link StackTraceUtil#isApplicationClass(String)} accepts.
     */
    private static Optional<StackTraceElement> findCallSiteFrame(
            StackTraceElement[] stack) {
        return Arrays.stream(stack).filter(frame -> StackTraceUtil
                .isApplicationClass(frame.getClassName())).findFirst();
    }

    /**
     * Checks whether the stack has a frame of code outside Flow, the
     * application or an add-on, above Flow's request handling. Below that are
     * only the server and its container, so a report made while the response is
     * written does not reach the code that set the JavaScript.
     */
    private static boolean reachesCodeOutsideFlow(StackTraceElement[] stack) {
        for (StackTraceElement frame : stack) {
            String className = frame.getClassName();
            if (className.startsWith("com.vaadin.flow.server.")) {
                return false;
            }
            if (StackTraceUtil.isApplicationClass(className)
                    && !StackTraceUtil.isFlowClass(className)) {
                return true;
            }
        }
        return false;
    }

    private static String endSentence(String text) {
        return text.endsWith(".") ? text : (text + ".");
    }

    private static String suggestMethodName(StackTraceElement[] stack) {
        Optional<StackTraceElement> callSite = findCallSiteFrame(stack);
        if (callSite.isEmpty()) {
            return "call";
        }
        StackTraceElement frame = callSite.get();
        String className = frame.getClassName();
        if (StackTraceUtil.isFlowClass(className)) {
            // The developer can not name a method after Flow's own code
            return "call";
        }
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        // A nested class names itself, an anonymous one its outer class
        for (String part : simpleName.split("\\$")) {
            if (!part.isEmpty() && !Character.isDigit(part.charAt(0))) {
                simpleName = part;
            }
        }
        String method = frame.getMethodName();
        if (method.startsWith("lambda$")) {
            // lambda$enclosingMethod$0
            method = method.split("\\$")[1];
        }
        if (method.startsWith("<")) {
            // A constructor or static initializer adds nothing to the name
            method = "";
        }
        String capitalizedMethod = method.isEmpty() ? ""
                : (Character.toUpperCase(method.charAt(0))
                        + method.substring(1));
        String name = Character.toLowerCase(simpleName.charAt(0))
                + simpleName.substring(1) + capitalizedMethod;
        return isJavaIdentifier(name) ? name : "call";
    }

    private static boolean isJavaIdentifier(String name) {
        if (name.isEmpty()
                || !Character.isJavaIdentifierStart(name.charAt(0))) {
            return false;
        }
        return name.chars().allMatch(Character::isJavaIdentifierPart);
    }

    private static String escapeJavaString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    /**
     * Identifies a call site by the frames from the API up to and including the
     * first frame of application code, so that the same application line
     * reaching the API through different framework code counts as different
     * call sites.
     */
    private static String getCallSite(StackTraceElement[] stack) {
        StringBuilder callSite = new StringBuilder();
        for (StackTraceElement frame : stack) {
            callSite.append(frame).append('\n');
            if (StackTraceUtil.isApplicationClass(frame.getClassName())) {
                break;
            }
        }
        return callSite.toString();
    }
}
