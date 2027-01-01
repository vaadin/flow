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
package com.vaadin.flow.function;

import java.io.Serializable;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.vaadin.flow.server.AbstractConfiguration;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.DefaultDeploymentConfiguration;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.SessionCloseTrigger;
import com.vaadin.flow.server.SessionLockCheckStrategy;
import com.vaadin.flow.server.WrappedSession;
import com.vaadin.flow.shared.communication.PushMode;

import static com.vaadin.flow.server.Constants.POLYFILLS_DEFAULT_VALUE;
import static com.vaadin.flow.server.InitParameters.SERVLET_PARAMETER_POLYFILLS;

/**
 * A collection of properties configured at deploy time as well as a way of
 * accessing third party properties not explicitly supported by this class.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public interface DeploymentConfiguration
        extends AbstractConfiguration, Serializable {

    /**
     * Returns whether the server provides timing info to the client.
     *
     * @return true if timing info is provided, false otherwise.
     */
    boolean isRequestTiming();

    /**
     * Returns whether sync id checking is enabled. The sync id is used to
     * gracefully handle situations when the client sends a message to a
     * connector that has recently been removed on the server.
     *
     * @return <code>true</code> if sync id checking is enabled;
     *         <code>false</code> otherwise
     */
    boolean isSyncIdCheckEnabled();

    /**
     * Returns the number of seconds between heartbeat requests of a UI, or a
     * non-positive number if heartbeat is disabled.
     *
     * @return The time between heartbeats.
     */
    int getHeartbeatInterval();

    /**
     * Returns the maximum size, in characters, that Flow reads from a
     * client-to-server UIDL/RPC or push request body before rejecting the
     * request with HTTP 413 (Request Entity Too Large).
     * <p>
     * The limit does not apply to file uploads, which are streamed in chunks
     * and have their own separate size limits.
     *
     * @return the maximum request body size in characters, or a negative number
     *         if the limit is disabled
     * @since 25.2.2
     */
    default long getMaxRequestBodySize() {
        return getApplicationOrSystemProperty(
                InitParameters.SERVLET_PARAMETER_MAX_REQUEST_BODY_SIZE,
                DefaultDeploymentConfiguration.DEFAULT_MAX_REQUEST_BODY_SIZE,
                Long::parseLong);
    }

    /**
     * In certain cases, such as when combining XmlHttpRequests and push over
     * low bandwidth connections, messages may be received out of order by the
     * client. This property specifies the maximum time (in milliseconds) that
     * the client will then wait for the predecessors of a received out-order
     * message, before considering them missing and requesting a full
     * resynchronization of the application state from the server.
     *
     * @return The maximum message suspension timeout
     * @since 3.0.1
     */
    int getMaxMessageSuspendTimeout();

    /**
     * Returns the number of seconds that a WebComponent will wait for a
     * reconnect before removing the server-side component from memory.
     *
     * @return time to wait after a disconnect has happened
     * @since 2.0
     */
    int getWebComponentDisconnect();

    /**
     * Returns whether the sending of URL's as GET and POST parameters in
     * requests with content-type <code>application/x-www-form-urlencoded</code>
     * is enabled or not.
     *
     * @return <code>false</code> if set to false or <code>true</code> otherwise
     */
    boolean isSendUrlsAsParameters();

    /**
     * Returns whether a Vaadin session should be closed when all its open UIs
     * have been idle for longer than its configured maximum inactivity time.
     * <p>
     * A UI is idle if it is open on the client side but has no activity other
     * than heartbeat requests. If {@code isCloseIdleSessions() == false},
     * heartbeat requests cause the session to stay open for as long as there
     * are open UIs on the client side. If it is {@code true}, the session is
     * eventually closed if the open UIs do not have any user interaction.
     *
     * @see WrappedSession#getMaxInactiveInterval()
     *
     *
     * @return True if UIs and Vaadin sessions receiving only heartbeat requests
     *         are eventually closed; false if heartbeat requests extend UI and
     *         session lifetime indefinitely.
     */
    boolean isCloseIdleSessions();

    /**
     * Returns when a Vaadin session is closed after all its UIs have been
     * closed. With {@link SessionCloseTrigger#NEVER}, the default, the Vaadin
     * session stays open until the HTTP session expires.
     * <p>
     * If this is not {@link SessionCloseTrigger#NEVER}:
     * <ul>
     * <li>A background check runs once per heartbeat interval. It closes UIs
     * that stopped sending heartbeats, without waiting for a request. It only
     * does this in sessions where no UI is active anymore.</li>
     * <li>When the last UI of a session is closed for one of the reasons that
     * the value names, the session waits for
     * {@link #getCloseSessionsWhenUIsClosedDelay()} seconds. If no new UI
     * appears in that time, the Vaadin session is closed. Its destroy listeners
     * are called. Its attributes and session-scoped beans are removed.</li>
     * <li>The HTTP session stays open. Invalidate it yourself if you do not
     * want to wait until it times out.</li>
     * <li>The background check needs heartbeats. If
     * {@link #getHeartbeatInterval()} is not positive, it does not run. With a
     * negative interval, no UI times out, so
     * {@link SessionCloseTrigger#HEARTBEAT_TIMEOUT} never closes a
     * session.</li>
     * <li>The background check and the delayed session close run on a
     * background thread, as when the HTTP session expires. The UI detach
     * listeners and session destroy listeners they call have the session
     * locked, but no current request or response. Request-scoped beans are not
     * available there.</li>
     * </ul>
     * <p>
     * The server cannot tell a closed browser from a sleeping one. For example,
     * a laptop that sleeps longer than the heartbeat timeout stops sending
     * heartbeats too. Its tabs then also lose their Vaadin session.
     * <p>
     * A Vaadin session is never closed this way while one of its UIs is still
     * active. To close sessions whose users are inactive, use
     * {@link #isCloseIdleSessions()}.
     * <p>
     * If this is not {@link SessionCloseTrigger#NEVER}, the service keeps a
     * private list of the sessions it has served, so that the background check
     * can find them. The list holds weak references, so it does not keep
     * sessions in memory. Code in one session cannot read the list.
     *
     * @return what closes a session once all its UIs have been closed, not
     *         {@code null}
     * @see #getHeartbeatInterval()
     */
    default SessionCloseTrigger getCloseSessionsWhenUIsClosed() {
        return SessionCloseTrigger.NEVER;
    }

    /**
     * Returns how many seconds to wait for a new UI before a Vaadin session is
     * closed because all its UIs have been closed. See
     * {@link #getCloseSessionsWhenUIsClosed()}.
     * <p>
     * The wait makes sure that reloading a page or reopening a tab keeps the
     * session. The browser must load the page before its new UI exists. A
     * request handled by the Vaadin servlet that does not create a UI starts
     * the wait again. Requests to other servlets or controllers, such as Spring
     * MVC or REST endpoints, do not, even though they share the HTTP session.
     * <p>
     * So with {@link SessionCloseTrigger#ALWAYS}, a user who leaves the Vaadin
     * UI for longer than the delay loses the Vaadin session. This happens, for
     * example, during an external login or payment flow. With
     * {@link SessionCloseTrigger#HEARTBEAT_TIMEOUT}, it also happens when the
     * browser did not report that the page was left.
     *
     * @return the delay in seconds; a value below 5 is treated as 5
     */
    default int getCloseSessionsWhenUIsClosedDelay() {
        return DefaultDeploymentConfiguration.DEFAULT_CLOSE_SESSIONS_WHEN_UIS_CLOSED_DELAY;
    }

    /**
     * Returns the mode of bidirectional ("push") client-server communication
     * that should be used.
     *
     * @return The push mode in use.
     */
    PushMode getPushMode();

    /**
     * Returns the servlet mapping that bidirectional ("push") client-server
     * communication should use.
     *
     * @return The push servlet mapping to use
     * @since 23.3.5
     */
    default String getPushServletMapping() {
        return "";
    }

    /**
     * Gets the value of the {@code X-Frame-Options} HTTP response header that
     * is sent with the application page. The header lets the browser opt in to
     * protection against clickjacking by restricting whether the page may be
     * rendered inside a frame.
     * <p>
     * The value can be configured with the
     * {@link InitParameters#SERVLET_PARAMETER_FRAME_OPTIONS} init parameter and
     * defaults to {@code SAMEORIGIN}. An empty value disables sending the
     * header, which is useful for applications that are meant to be embedded in
     * a frame.
     *
     * @return the {@code X-Frame-Options} value to use, or an empty string if
     *         the header should not be sent
     * @since 25.2
     */
    default String getFrameOptions() {
        return getStringProperty(InitParameters.SERVLET_PARAMETER_FRAME_OPTIONS,
                "SAMEORIGIN").trim();
    }

    /**
     * Gets the properties configured for the deployment, e.g. as init
     * parameters to the servlet.
     * <p>
     * The configuration is not meant to be changed after it has been created,
     * so the returned properties should be treated as read-only. The
     * implementations provided by Flow throw an
     * {@link UnsupportedOperationException} if the returned properties are
     * modified.
     *
     * @return properties for the application.
     */
    Properties getInitParameters();

    /**
     * Gets a configured property. The properties are typically read from e.g.
     * web.xml or from system properties of the JVM.
     *
     * @param propertyName
     *            The simple of the property, in some contexts, lookup might be
     *            performed using variations of the provided name.
     * @param defaultValue
     *            the default value that should be used if no value has been
     *            defined
     * @param converter
     *            the way string should be converted into the required property
     * @param <T>
     *            type of a property
     * @return the property value, or the passed default value if no property
     *         value is found
     */
    <T> T getApplicationOrSystemProperty(String propertyName, T defaultValue,
            Function<String, T> converter);

    /**
     * A shorthand of
     * {@link DeploymentConfiguration#getApplicationOrSystemProperty(String, Object, Function)}
     * for {@link String} type.
     *
     * Considers {@code ""} to be equal {@code true} in order to treat params
     * like {@code -Dtest.param} as enabled ({@code test.param == true}).
     *
     * Additionally validates the property value, requiring non-empty strings to
     * be equal to boolean string representation. An exception thrown if it's
     * not true.
     *
     * @param propertyName
     *            The simple of the property, in some contexts, lookup might be
     *            performed using variations of the provided name.
     * @param defaultValue
     *            the default value that should be used if no value has been
     *            defined
     * @return the property value, or the passed default value if no property
     *         value is found
     *
     * @throws IllegalArgumentException
     *             if property value string is not a boolean value
     */
    @Override
    default boolean getBooleanProperty(String propertyName,
            boolean defaultValue) throws IllegalArgumentException {
        String booleanString = getStringProperty(propertyName, null);
        if (booleanString == null) {
            return defaultValue;
        } else if (booleanString.isEmpty()) {
            return true;
        } else {
            boolean parsedBoolean = Boolean.parseBoolean(booleanString);
            if (Boolean.toString(parsedBoolean)
                    .equalsIgnoreCase(booleanString)) {
                return parsedBoolean;
            } else {
                throw new IllegalArgumentException(String.format(
                        "Property named '%s' is boolean, but contains incorrect value '%s' that is not boolean '%s'",
                        propertyName, booleanString, parsedBoolean));
            }
        }
    }

    /**
     * Gets UI class configuration option value.
     *
     * @return UI class name
     *
     */
    String getUIClassName();

    /**
     * Gets class loader configuration option value.
     *
     * @return the configured class loader name
     */
    String getClassLoaderName();

    /**
     * Checks whether precompressed Brotli files should be used if available.
     *
     * @return <code>true</code> to serve precompressed Brotli files,
     *         <code>false</code> to not serve Brotli files.
     * @since 1.3
     */
    default boolean isBrotli() {
        return getBooleanProperty(InitParameters.SERVLET_PARAMETER_BROTLI,
                true);
    }

    default String getCompiledWebComponentsPath() {
        return getStringProperty(InitParameters.COMPILED_WEB_COMPONENTS_PATH,
                "vaadin-web-components");
    }

    /**
     * Returns an array with polyfills to be loaded when the app is loaded.
     *
     * The default value is empty, but it can be changed by setting the
     * {@link InitParameters#SERVLET_PARAMETER_POLYFILLS} as a comma separated
     * list of JS files to load.
     *
     * @return polyfills to load
     * @since 2.0
     */
    default List<String> getPolyfills() {
        return Arrays
                .asList(getStringProperty(SERVLET_PARAMETER_POLYFILLS,
                        POLYFILLS_DEFAULT_VALUE).split("[, ]+"))
                .stream().filter(polyfill -> !polyfill.isEmpty())
                .collect(Collectors.toList());
    }

    /**
     * Returns the set of URL schemes considered safe in URLs set on components
     * such as {@code Anchor}, {@code IFrame} and in
     * {@link com.vaadin.flow.component.page.Page#open(String, String)}.
     * <p>
     * Concrete implementations read this from the
     * {@link InitParameters#URL_SAFE_SCHEMES} property; the default returns
     * {@link Constants#DEFAULT_URL_SAFE_SCHEMES}.
     *
     * @return the set of safe URL schemes, never {@code null}
     * @since 25.1.12
     */
    default Set<String> getUrlSafeSchemes() {
        return Constants.DEFAULT_URL_SAFE_SCHEMES;
    }

    /**
     * Get if the stats.json file should be retrieved from an external service
     * or through the classpath.
     *
     * @return true if stats.json is served from an external location
     * @since 2.2
     */
    default boolean isStatsExternal() {
        return getBooleanProperty(Constants.EXTERNAL_STATS_FILE, false);
    }

    /**
     * Get the url from where stats.json should be retrieved from. If not given
     * this will default to '/vaadin-static/VAADIN/config/stats.json'
     *
     * @return external stats.json location
     * @since 2.2
     */
    default String getExternalStatsUrl() {
        return getStringProperty(Constants.EXTERNAL_STATS_URL,
                Constants.DEFAULT_EXTERNAL_STATS_URL);
    }

    /**
     * Get if the bootstrap page should include the initial UIDL fragment. This
     * only makes sense for the client-side bootstrapping.
     * <p>
     * By default it is <code>false</code>.
     * <p>
     * Enabling this flag, it will make the initial application load a couple of
     * seconds faster in very slow networks because of the extra round-trip to
     * request the UIDL after the index.html is loaded.
     * <p>
     * Otherwise, keeping the flag as false is beneficial, specially in
     * application that mix client and server side views, since the `index.html`
     * can be cached and served by service workers in PWAs, as well as in the
     * server side session and UI initialization is deferred until a server view
     * is actually requested by the user, saving some server resources.
     *
     * @return true if initial UIDL should be included in page
     * @since 3.0
     */
    default boolean isEagerServerLoad() {
        return getBooleanProperty(InitParameters.SERVLET_PARAMETER_INITIAL_UIDL,
                false);
    }

    /**
     * Checks if dev mode live reload is enabled or not.
     * <p>
     * Note that if the dev tools are disabled ({@link #isDevToolsEnabled()}
     * returns {@code false}), the live reload will be disabled as well.
     *
     * @return {@code true} if dev mode live reload is enabled, {@code false}
     *         otherwise
     * @since 3.1
     */
    boolean isDevModeLiveReloadEnabled();

    /**
     * Checks if dev tools are enabled or not. They is always disabled in
     * production mode. In development mode, it is enabled by default.
     *
     * @return {@code true} if dev tools are enabled, {@code false} otherwise
     * @since 23.1
     */
    boolean isDevToolsEnabled();

    /**
     * Returns the strategy for Vaadin session lock checking in production mode.
     * Ignored in development mode.
     *
     * By default, it returns {@link SessionLockCheckStrategy#ASSERT}.
     *
     * @return the lock checking strategy, never null.
     * @since 24.4
     */
    default SessionLockCheckStrategy getSessionLockCheckStrategy() {
        return SessionLockCheckStrategy.ASSERT;
    }

    /**
     * Returns the Content Security Policy mode of the application, which tells
     * whether the application is meant to run under a strict, nonce-based
     * policy.
     * <p>
     * In production mode, the mode is the one the application was built with,
     * set with the {@code contentSecurityPolicy} setting of the Vaadin Maven or
     * Gradle plugin, or the {@code vaadin.build.content-security-policy}
     * property of a Quarkus build, and the
     * {@link InitParameters#CONTENT_SECURITY_POLICY_OVERRIDE} configuration
     * parameter can change it as far as the build mode allows. In development
     * mode, only the override parameter sets the mode. By default, it returns
     * {@link ContentSecurityPolicyMode#OFF}.
     * <p>
     * See {@link ContentSecurityPolicyMode} for what each mode does.
     *
     * @return the Content Security Policy mode, never null
     * @since 25.4
     */
    default ContentSecurityPolicyMode getContentSecurityPolicyMode() {
        return ContentSecurityPolicyMode.OFF;
    }

    /**
     * Check if the React is enabled for the project, including React router
     * instead of Vaadin router.
     *
     * @return {@code true} if React is used, default is {@code true}
     * @since 24.4
     */
    default boolean isReactEnabled() {
        return getBooleanProperty(InitParameters.REACT_ENABLE, true);
    }

    /**
     * Checks whether the theme styles plain HTML elements, such as a
     * <code>&lt;table&gt;</code>, across the whole application.
     *
     * @return {@code true} if HTML elements are themed, default is
     *         {@code false}
     * @see InitParameters#THEMED_HTML
     * @since 25.3.1
     */
    default boolean isThemedHtml() {
        return getBooleanProperty(InitParameters.THEMED_HTML, false);
    }

    /**
     * Gets the application name that is by default generated based on the
     * project build settings, e.g. maven's groupId and artifactId, and can be
     * configured with the 'vaadin.applicationIdentifier' configuration
     * parameter. This parameter is used for tracking daily active users per
     * application.
     *
     * @return this application's name
     * @since 24.5
     */
    default String getApplicationName() {
        return getStringProperty(InitParameters.APPLICATION_IDENTIFIER,
                "default-project-id");
    }
}
