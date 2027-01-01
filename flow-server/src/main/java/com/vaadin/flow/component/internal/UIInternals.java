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
package com.vaadin.flow.component.internal;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.node.BaseJsonNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.HasElement;
import com.vaadin.flow.component.HeartbeatEvent;
import com.vaadin.flow.component.HeartbeatListener;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.dependency.Uses;
import com.vaadin.flow.component.geolocation.GeolocationAvailability;
import com.vaadin.flow.component.geolocation.GeolocationClient;
import com.vaadin.flow.component.internal.ComponentMetaData.DependencyInfo;
import com.vaadin.flow.component.page.ExtendedClientDetails;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.component.screenorientation.ScreenOrientationData;
import com.vaadin.flow.component.screenorientation.ScreenOrientationType;
import com.vaadin.flow.component.wakelock.WakeLockAvailability;
import com.vaadin.flow.component.webnotification.WebNotificationPermission;
import com.vaadin.flow.component.webshare.WebShareSupport;
import com.vaadin.flow.di.Instantiator;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.ElementUtil;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.dom.impl.BasicElementStateProvider;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.ActiveStyleSheetTracker;
import com.vaadin.flow.internal.AnnotationReader;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.CompressUtil;
import com.vaadin.flow.internal.ConstantPool;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.internal.nodefeature.LoadingIndicatorConfigurationMap;
import com.vaadin.flow.internal.nodefeature.NodeFeature;
import com.vaadin.flow.internal.nodefeature.PollConfigurationMap;
import com.vaadin.flow.internal.nodefeature.PushConfigurationMap;
import com.vaadin.flow.internal.nodefeature.ReconnectDialogConfigurationMap;
import com.vaadin.flow.internal.streams.ActiveTransfer;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.router.AfterNavigationListener;
import com.vaadin.flow.router.BeforeEnterListener;
import com.vaadin.flow.router.BeforeLeaveEvent.ContinueNavigationAction;
import com.vaadin.flow.router.BeforeLeaveListener;
import com.vaadin.flow.router.ListenerPriority;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.NavigationTrigger;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParameters;
import com.vaadin.flow.router.Router;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.router.RouterState;
import com.vaadin.flow.router.internal.AfterNavigationHandler;
import com.vaadin.flow.router.internal.BeforeEnterHandler;
import com.vaadin.flow.router.internal.BeforeLeaveHandler;
import com.vaadin.flow.server.FrontendDependencyUrlResolver;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.communication.PushConnection;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.shared.communication.PushMode;
import com.vaadin.flow.shared.ui.Dependency;
import com.vaadin.flow.shared.ui.LoadMode;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;

/**
 * Holds UI-specific methods and data which are intended for internal use by the
 * framework.
 *
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class UIInternals implements Serializable {

    private static final ChunkJs CHUNK_JS = JsSnippets.of(ChunkJs.class);

    // One entry per chunk id, which is per component class name in development
    // mode.
    private static final Map<String, Dependency> chunkDependencies = new ConcurrentHashMap<>();

    private static final Pattern APP_ID_REPLACE_PATTERN = Pattern
            .compile("-\\d+$");

    private static final String WEB_NOTIFICATION_PERMISSION_CHANGE_EVENT = "vaadin-web-notification-permission-change";

    private static final Set<Class<? extends Component>> warnedAboutDeps = ConcurrentHashMap
            .newKeySet();

    private static Set<String> bundledImports = BundleUtils.loadBundleImports();

    /**
     * Where an invocation goes among the pending invocations of its owner.
     * Invocations of other owners keep their place either way.
     */
    public enum InvocationOrder {
        /**
         * The invocation is sent after every invocation added before it.
         */
        IN_ORDER,
        /**
         * The invocation is sent ahead of the owner's pending {@link #IN_ORDER}
         * invocations, but after the owner's {@link #OWNER_FIRST} invocations
         * added before it. Used for setup that the owner's other invocations
         * expect to have run, such as an initializer on a new DOM element.
         */
        OWNER_FIRST
    }

    /**
     * A {@link Page#executeJs(String, Object...)} invocation that has not yet
     * been sent to the client.
     */
    public static class JavaScriptInvocation implements Serializable {
        private final String expression;
        // Written by writeObject, so that a JSON parameter keeps the Java
        // objects that server code put into it
        private transient List<Object> parameters = new ArrayList<>();
        private final @Nullable JsCall jsCall;
        private final @Nullable JsFunction context;

        /**
         * Creates a new invocation.
         *
         * @param expression
         *            the expression to invoke
         * @param parameters
         *            a list of parameters to use when invoking the script
         * @since 25.0
         */
        public JavaScriptInvocation(String expression, Object... parameters) {
            this(expression, parameters, (JsCall) null, null);
        }

        /**
         * Creates a new invocation for the given call, whose expression and
         * parameters the caller has already resolved. Use
         * {@link #JavaScriptInvocation(String, Object...)} for plain
         * JavaScript.
         *
         * @param jsCall
         *            the call that this invocation performs, not
         *            <code>null</code>
         * @param expression
         *            the expression to invoke
         * @param parameters
         *            a list of parameters to use when invoking the script
         * @since 25.4
         */
        public JavaScriptInvocation(JsCall jsCall, String expression,
                Object... parameters) {
            this(expression, parameters,
                    Objects.requireNonNull(jsCall, "jsCall"), null);
        }

        /**
         * Creates a new invocation for the given call that runs on the object
         * the given function resolves in the browser rather than on the element
         * among the parameters. The function is called with that element, or
         * <code>null</code> when there is none, right before the call runs.
         *
         * @param jsCall
         *            the call that this invocation performs, not
         *            <code>null</code>
         * @param context
         *            the function that resolves the object to run the call on,
         *            not <code>null</code>
         * @param expression
         *            the expression to invoke
         * @param parameters
         *            a list of parameters to use when invoking the script,
         *            ending in the element to resolve the object from, which is
         *            <code>null</code> when there is none
         * @throws IllegalArgumentException
         *             if there are no parameters
         */
        public JavaScriptInvocation(JsCall jsCall, JsFunction context,
                String expression, Object... parameters) {
            this(expression, requireElementParameter(parameters),
                    Objects.requireNonNull(jsCall, "jsCall"),
                    Objects.requireNonNull(context, "context"));
        }

        private JavaScriptInvocation(String expression, Object[] parameters,
                @Nullable JsCall jsCall, @Nullable JsFunction context) {
            /*
             * To ensure attached elements are actually attached, the parameters
             * won't be serialized until the phase the UIDL message is created.
             * To give the user immediate feedback if using a parameter type
             * that can't be serialized, we do a dry run at this point.
             */
            for (Object argument : parameters) {
                checkParameter(argument);
            }
            if (context != null) {
                // Sent as a parameter too, so it is checked like one
                checkParameter(context);
            }

            this.expression = expression;
            Collections.addAll(this.parameters, parameters);
            this.jsCall = jsCall;
            this.context = context;
        }

        private static void checkParameter(@Nullable Object parameter) {
            // Throws IAE for unsupported types
            JacksonCodec.encodeWithTypeInfo(parameter);
            JsDefinitionProxy.requireSnippetsBundled(parameter);
        }

        private static Object[] requireElementParameter(Object[] parameters) {
            if (parameters.length == 0) {
                throw new IllegalArgumentException(
                        "The last parameter must be the element to resolve the object from, or null");
            }
            return parameters;
        }

        /**
         * Gets the JavaScript expression to invoke.
         *
         * @return the JavaScript expression
         */
        public String getExpression() {
            return expression;
        }

        /**
         * Gets the parameters to use when invoking the script.
         *
         * @return a list of parameters to use
         */
        public List<Object> getParameters() {
            return Collections.unmodifiableList(parameters);
        }

        /**
         * Gets the call that this invocation performs, for a caller that acts
         * on the invocation instead of running its JavaScript — the client,
         * which looks up the generated function rather than compiling the
         * expression, and a driver of the client side that recognizes the call.
         *
         * @return the call, or <code>null</code> if the invocation is plain
         *         JavaScript scheduled with an expression
         * @since 25.4
         */
        public @Nullable JsCall getJsCall() {
            return jsCall;
        }

        /**
         * Gets the function that resolves the object the call of this
         * invocation runs on in the browser. The client calls it with the
         * element among the parameters, or <code>null</code> when there is
         * none, and runs the call on what it returns.
         *
         * @return the function, or <code>null</code> if the call runs on the
         *         element among the parameters
         */
        public @Nullable JsFunction getContext() {
            return context;
        }

        /*
         * An invocation waits for its response, or for its element to be
         * attached, and the session can be serialized meanwhile. The parameters
         * are written so that a JSON parameter keeps the Java objects that
         * server code put into it. The call writes its own arguments the same
         * way.
         */

        @Serial
        private void writeObject(ObjectOutputStream out) throws IOException {
            out.defaultWriteObject();
            out.writeObject(JacksonCodec.toSerializableArguments(parameters));
        }

        @Serial
        private void readObject(ObjectInputStream in)
                throws IOException, ClassNotFoundException {
            in.defaultReadObject();
            if (!(in.readObject() instanceof List<?> written)) {
                throw new InvalidObjectException("The parameters are missing");
            }
            parameters = JacksonCodec.fromSerializableArguments(written);
        }
    }

    /**
     * Tracks which message from the client should come next. First message from
     * the client has id 0.
     */
    private int lastProcessedClientToServerId = -1;

    private int serverSyncId = 0;

    private int nextJsInitializerId = 0;

    private final StateTree stateTree;

    private PushConnection pushConnection = null;

    /**
     * Timestamp for keeping track of the last heartbeat of the related UI.
     * Updated to the current time whenever the application receives a heartbeat
     * or UIDL request from the client for the related UI.
     */
    private long lastHeartbeatTimestamp = System.currentTimeMillis();

    private volatile Instant lastUpdateSentTimestamp = Instant.now();

    /**
     * The number of JavaScript invocations that have been scheduled for the
     * related UI without being sent to the client. Kept here instead of on the
     * individual state nodes to avoid growing the size of every node.
     * <p>
     * Serialized together with the invocations that make up the count, each of
     * which references these internals until it stops being counted, so a UI
     * that has been through a serialization round trip keeps counting where it
     * left off.
     */
    private int undeliveredJsInvocations;

    private boolean undeliveredJsInvocationsWarningLogged;

    private Set<PendingJavaScriptInvocation> pendingJsInvocations = new LinkedHashSet<>();

    /**
     * The owners of everything currently in {@link #pendingJsInvocations}.
     * Detaching a component tree unregisters every node in it, so this keeps
     * the check that runs for each of them down to a single lookup.
     */
    private Set<StateNode> pendingJsInvocationOwners = new HashSet<>();

    /**
     * The related UI.
     */
    private final UI ui;

    private final UIInternalUpdater internalsHandler;

    private String title;

    private String appShellTitle;

    private PendingJavaScriptResult pendingTitleUpdateCanceler;

    private Location viewLocation = new Location("");
    private ArrayList<HasElement> routerTargetChain = new ArrayList<>();

    private final ValueSignal<RouterState> routerStateSignal = new ValueSignal<>(
            new RouterState(new Location(""), RouteParameters.empty(),
                    Collections.emptyList(), null));
    private final Signal<RouterState> readonlyRouterStateSignal = routerStateSignal
            .asReadonly();

    private final HashMap<Class<?>, List<?>> listeners = new HashMap<>();

    private Location lastHandledNavigation = null;

    private Location locationForRefresh = null;

    private ContinueNavigationAction continueNavigationAction = null;

    private int preservedChainSourceUIId = -1;

    // Both only have a value while the router handles a navigation, which
    // happens within one request, so they are not serialized
    private transient int navigationDepth;
    private transient Exception navigationFailure;

    /**
     * The Vaadin session to which the related UI belongs.
     */
    private volatile VaadinSession session;

    private final DependencyList dependencyList = new DependencyList();

    private final Set<String> pendingStyleSheetRemovals = new LinkedHashSet<>();

    private final ConstantPool constantPool = new ConstantPool();

    private byte[] lastProcessedMessageHash = null;

    /*
     * Kept compressed: it is held for every UI until the next client message,
     * but only read when the client sends a message again.
     */
    private byte[] lastRequestResponse;

    private String contextRootRelativePath;

    private String appId;

    private String fullAppId;

    private Component activeDragSourceComponent;

    private ExtendedClientDetails extendedClientDetails = null;

    private final ValueSignal<GeolocationAvailability> geolocationAvailabilitySignal = new ValueSignal<>(
            GeolocationAvailability.UNKNOWN);

    private final ValueSignal<WebShareSupport> webShareSupportSignal = new ValueSignal<>(
            WebShareSupport.UNKNOWN);

    private final Signal<WebShareSupport> webShareSupportReadOnly = webShareSupportSignal
            .asReadonly();

    private GeolocationClient geolocationClient;

    private Registration geolocationClientAvailabilityRegistration;

    private final ValueSignal<Boolean> wakeLockActiveSignal = new ValueSignal<>(
            Boolean.FALSE);

    private final Signal<Boolean> wakeLockActiveReadOnly = wakeLockActiveSignal
            .asReadonly();

    private final ValueSignal<WakeLockAvailability> wakeLockAvailabilitySignal = new ValueSignal<>(
            WakeLockAvailability.UNKNOWN);

    private final Signal<WakeLockAvailability> wakeLockAvailabilityReadOnly = wakeLockAvailabilitySignal
            .asReadonly();

    private boolean wakeLockListenerInstalled;

    private final ValueSignal<WebNotificationPermission> webNotificationPermissionSignal = new ValueSignal<>(
            WebNotificationPermission.UNKNOWN);

    private final Signal<WebNotificationPermission> webNotificationPermissionReadOnly = webNotificationPermissionSignal
            .asReadonly();

    private volatile boolean webNotificationPermissionWired;

    private static final String SCREEN_ORIENTATION_CHANGE_EVENT = "vaadin-screen-orientation-change";

    private final ValueSignal<ScreenOrientationData> screenOrientationSignal = new ValueSignal<>(
            new ScreenOrientationData(ScreenOrientationType.UNKNOWN, 0));

    private final Signal<ScreenOrientationData> screenOrientationReadOnly = screenOrientationSignal
            .asReadonly();

    private boolean screenOrientationListenerInstalled;

    /*
     * Components with modality, most recently set first. Strict modal
     * components are the entries with ModalityMode.STRICT.
     */
    private ArrayDeque<ModalityEntry> modalityStack;

    private Element wrapperElement;

    private boolean viewTransitionRequested;

    /*
     * Unlike the rest of the UI state, this is not protected by the session
     * lock: an upload or download request is served without holding the lock,
     * so the request thread registers and removes its own transfer while other
     * threads may be checking or terminating the transfers of this UI.
     */
    private final Set<ActiveTransfer> activeTransfers = ConcurrentHashMap
            .newKeySet();

    /**
     * Creates a new instance for the given UI.
     *
     * @param ui
     *            the UI to use
     */
    public UIInternals(UI ui) {
        this(ui, new UIInternalUpdater() {
        });
    }

    /**
     * Creates a new instance for the given UI.
     *
     * @param ui
     *            the UI to use
     * @param internalsHandler
     *            an implementation of {@link UIInternalUpdater}
     * @since 3.0
     */
    public UIInternals(UI ui, UIInternalUpdater internalsHandler) {
        this.internalsHandler = internalsHandler;
        this.ui = ui;
        stateTree = new StateTree(this, getRootNodeFeatures());
    }

    /**
     * Gets the state tree of the related UI.
     *
     * @return the state tree
     */
    public StateTree getStateTree() {
        return stateTree;
    }

    /**
     * Gets the last processed server message id.
     * <p>
     * Used internally for communication tracking.
     *
     * @return lastProcessedServerMessageId the id of the last processed server
     *         message
     */
    public int getLastProcessedClientToServerId() {
        return lastProcessedClientToServerId;
    }

    /**
     * Gets the hash of the last processed message from the client.
     * <p>
     * The hash is set through
     * {@link #setLastProcessedClientToServerId(int, byte[])}.
     * <p>
     * Used internally for communication tracking.
     *
     * @return the hash as a byte array, or <code>null</code> if no hash has
     *         been set
     */
    public byte[] getLastProcessedMessageHash() {
        return lastProcessedMessageHash;
    }

    /**
     * Sets the last processed server message id.
     * <p>
     * Used internally for communication tracking.
     * <p>
     * Also forgets the response recorded for the previous message, as it stops
     * being an answer this UI may send again once a new message is processed. A
     * caller that sets the id for any other reason, such as restoring tracking
     * state, would discard a response the client may still ask for.
     *
     * @param lastProcessedClientToServerId
     *            the id of the last processed server message
     * @param lastProcessedMessageHash
     *            the hash of the message
     */
    public void setLastProcessedClientToServerId(
            int lastProcessedClientToServerId,
            byte[] lastProcessedMessageHash) {
        this.lastProcessedClientToServerId = lastProcessedClientToServerId;
        this.lastProcessedMessageHash = lastProcessedMessageHash;
        // A new message is being processed, so the recorded response answers
        // the previous one. It can be sent again only once the answer to this
        // message exists.
        this.lastRequestResponse = null;
    }

    /**
     * Sets the response created for a client message, so that it can be sent
     * again if the client re-sends that same message.
     *
     * @param lastRequestResponse
     *            the response that was created for the client message
     * @since 24.7
     */
    public void setLastRequestResponse(String lastRequestResponse) {
        this.lastRequestResponse = lastRequestResponse == null ? null
                : CompressUtil.deflateString(lastRequestResponse);
    }

    /**
     * Returns the response created for the last UIDL request.
     *
     * @return The request that was sent for the last UIDL request.
     * @since 24.7
     */
    public String getLastRequestResponse() {
        return lastRequestResponse == null ? null
                : CompressUtil.inflateString(lastRequestResponse);
    }

    /**
     * Gets the server sync id.
     * <p>
     * The sync id is incremented by one whenever a new response is written.
     * This id is then sent over to the client. The client then adds the most
     * recent sync id to each communication packet it sends back to the server.
     * This way, the server knows at what state the client is when the packet is
     * sent. If the state has changed on the server side since that, the server
     * can try to adjust the way it handles the actions from the client side.
     * <p>
     * The sync id value <code>-1</code> is ignored to facilitate testing with
     * pre-recorded requests.
     *
     * @return the server sync id
     */
    public int getServerSyncId() {
        return serverSyncId;
    }

    /**
     * Increments the server sync id.
     * <p>
     * This should only be called by whoever sends a message to the client,
     * after the message has been sent.
     */
    public void incrementServerId() {
        serverSyncId++;
        if (getLogger().isTraceEnabled()) {
            getLogger().trace("Increment syncId {} -> {}:\n{}",
                    (serverSyncId - 1), serverSyncId,
                    Arrays.stream(Thread.currentThread().getStackTrace())
                            .skip(1).map(String::valueOf).collect(Collectors
                                    .joining(System.lineSeparator())));
        }
    }

    /**
     * Returns the timestamp of the last received heartbeat for the related UI.
     * <p>
     * This method is not intended to be overridden. If it is overridden, care
     * should be taken since this method might be called in situations where
     * {@link UI#getCurrent()} does not return the UI.
     *
     * @return The time the last heartbeat request occurred, in milliseconds
     *         since the epoch.
     * @see VaadinService#closeInactiveUIs(VaadinSession)
     */
    public long getLastHeartbeatTimestamp() {
        return lastHeartbeatTimestamp;
    }

    /**
     * Gets the time when the updates pending for the related UI were last
     * purged into a response for the client.
     * <p>
     * The value is held in a volatile field, so it can be read from a
     * background thread without holding the session lock.
     *
     * @return the time the pending updates were last purged
     * @see UI#getLastUpdateSentTimestamp()
     * @since 25.3
     */
    public Instant getLastUpdateSentTimestamp() {
        return lastUpdateSentTimestamp;
    }

    /**
     * Changes the number of JavaScript invocations that have been scheduled for
     * the related UI without being sent to the client by the given delta. A
     * delta of 0 reads the current number without changing it.
     *
     * @param delta
     *            the number of invocations to add to the count, negative for
     *            invocations that are no longer waiting to be sent
     * @return the number of undelivered JavaScript invocations after the
     *         change, never negative
     */
    // Package private: only used through PendingJavaScriptInvocationUtil
    int addUndeliveredJsInvocations(int delta) {
        session.checkHasLock();
        // Only an invocation that this instance counted uncounts itself, so
        // the count is not expected to go negative. Clamped rather than
        // asserted since a slip in the bookkeeping behind a warning is not
        // worth failing an application over
        undeliveredJsInvocations = Math.max(0,
                undeliveredJsInvocations + delta);
        return undeliveredJsInvocations;
    }

    /**
     * Marks the warning about undelivered JavaScript invocations as logged for
     * the related UI, so that it is logged only once even if the number of
     * undelivered invocations keeps crossing the threshold.
     *
     * @return <code>true</code> if the warning had not been logged for the
     *         related UI before
     */
    // Package private: only used through PendingJavaScriptInvocationUtil
    boolean markUndeliveredJsInvocationsWarningLogged() {
        session.checkHasLock();
        if (undeliveredJsInvocationsWarningLogged) {
            return false;
        }
        undeliveredJsInvocationsWarningLogged = true;
        return true;
    }

    /**
     * Sets the last heartbeat request timestamp for the related UI. Called by
     * the framework whenever the application receives a valid heartbeat request
     * for the UI.
     * <p>
     * This method is not intended to be overridden. If it is overridden, care
     * should be taken since this method might be called in situations where
     * {@link UI#getCurrent()} does not return the UI.
     *
     * @param lastHeartbeat
     *            The time the last heartbeat request occurred, in milliseconds
     *            since the epoch.
     */
    public void setLastHeartbeatTimestamp(long lastHeartbeat) {
        lastHeartbeatTimestamp = lastHeartbeat;
        HeartbeatEvent heartbeatEvent = new HeartbeatEvent(ui, lastHeartbeat);
        getListeners(HeartbeatListener.class)
                .forEach(listener -> listener.heartbeat(heartbeatEvent));
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends NodeFeature>[] getRootNodeFeatures() {
        // Start with all element features
        List<Class<? extends NodeFeature>> features = new ArrayList<>(
                BasicElementStateProvider.getFeatures());

        // Then add our own custom features
        features.add(PushConfigurationMap.class);
        features.add(PollConfigurationMap.class);
        features.add(ReconnectDialogConfigurationMap.class);
        features.add(LoadingIndicatorConfigurationMap.class);

        // And return them all
        assert features.size() == new HashSet<>(features).size()
                : "There are duplicates";
        return (Class<? extends NodeFeature>[]) features
                .toArray(new Class<?>[0]);
    }

    private static String getSessionDetails(VaadinSession session) {
        if (session == null) {
            return null;
        } else {
            return session + " for " + session.getService().getServiceName();
        }
    }

    /**
     * Sets the session to which the related UI is assigned.
     * <p>
     * This method is for internal use by the framework. To explicitly close a
     * UI, see {@link UI#close()}.
     *
     * @param session
     *            the session to set
     * @throws IllegalStateException
     *             if the session has already been set
     * @see #getSession()
     */
    public void setSession(VaadinSession session) {
        if (session == null && this.session == null) {
            throw new IllegalStateException(
                    "Session should never be set to null when UI.session is already null");
        } else if (session != null && this.session != null) {
            throw new IllegalStateException(
                    "Session has already been set. Old session: "
                            + getSessionDetails(this.session)
                            + ". New session: " + getSessionDetails(session)
                            + ".");
        } else {
            if (session == null) {
                try {
                    ui.getElement().getNode().setParent(null);
                } catch (IllegalStateException e) {
                    getLogger().warn("Error detaching closed UI {} ",
                            ui.getUIId(), e);
                }
                // Disable push when the UI is detached. Otherwise the
                // push connection and possibly VaadinSession will live on.
                ui.getPushConfiguration().setPushMode(PushMode.DISABLED);
                setPushConnection(null);
            }
            this.session = session;
        }

        if (session != null) {
            ComponentUtil.onComponentAttach(ui, true);
        }
    }

    /**
     * Returns the internal push connection object used by the related UI. This
     * method should only be called by the framework.
     * <p>
     * This method is not intended to be overridden. If it is overridden, care
     * should be taken since this method might be called in situations where
     * {@link UI#getCurrent()} does not return the UI.
     *
     * @return the push connection used by the UI, or {@code null} if push is
     *         not available.
     */
    public PushConnection getPushConnection() {
        assert !(ui.getPushConfiguration().getPushMode().isEnabled()
                && pushConnection == null);
        return pushConnection;
    }

    /**
     * Sets the internal push connection object used by the related UI. This
     * method should only be called by the framework.
     * <p>
     * The {@code pushConnection} argument must be non-null if and only if
     * {@code getPushConfiguration().getPushMode().isEnabled()}.
     *
     * @param pushConnection
     *            the push connection to use for the UI
     */
    public void setPushConnection(PushConnection pushConnection) {
        // If pushMode is disabled then there should never be a pushConnection;
        // if enabled there should always be
        assert (pushConnection == null)
                ^ ui.getPushConfiguration().getPushMode().isEnabled();

        if (pushConnection == this.pushConnection) {
            return;
        }

        if (this.pushConnection != null && this.pushConnection.isConnected()) {
            this.pushConnection.disconnect();
        }

        this.pushConnection = pushConnection;
    }

    /**
     * Add a listener that will be informed when a new set of components are
     * going to be attached.
     *
     * @param listener
     *            the before enter listener
     * @return handler to remove the event listener
     */
    public Registration addBeforeEnterListener(BeforeEnterListener listener) {
        return addListener(BeforeEnterHandler.class, listener);
    }

    /**
     * Add a listener that will be informed when old components are detached.
     *
     * @param listener
     *            the before leave listener
     * @return handler to remove the event listener
     */
    public Registration addBeforeLeaveListener(BeforeLeaveListener listener) {
        return addListener(BeforeLeaveHandler.class, listener);
    }

    /**
     * Add a listener that will be informed when new components have been
     * attached and all navigation tasks have resolved.
     *
     * @param listener
     *            the after navigation listener
     * @return handler to remove the event listener
     */
    public Registration addAfterNavigationListener(
            AfterNavigationListener listener) {
        return addListener(AfterNavigationHandler.class, listener);
    }

    public Registration addHeartbeatListener(HeartbeatListener listener) {
        return addListener(HeartbeatListener.class, listener);
    }

    private <E> Registration addListener(Class<E> handler, E listener) {
        session.checkHasLock();
        List<E> list = (List<E>) listeners.computeIfAbsent(handler,
                key -> new ArrayList<>());
        list.add(listener);

        list.sort((o1, o2) -> {
            Class<?> o1Class = o1.getClass();
            Class<?> o2Class = o2.getClass();

            final ListenerPriority listenerPriority1 = o1Class
                    .getAnnotation(ListenerPriority.class);
            final ListenerPriority listenerPriority2 = o2Class
                    .getAnnotation(ListenerPriority.class);

            final int priority1 = listenerPriority1 != null
                    ? listenerPriority1.value()
                    : 0;
            final int priority2 = listenerPriority2 != null
                    ? listenerPriority2.value()
                    : 0;

            // we want to have a descending order
            return Integer.compare(priority2, priority1);
        });

        return () -> list.remove(listener);
    }

    /**
     * Get all registered listeners for given navigation handler type.
     *
     * @param handler
     *            handler to get listeners for
     * @param <E>
     *            the handler type
     * @return unmodifiable list of registered listeners for navigation handler
     * @since 2.0
     */
    public <E> List<E> getListeners(Class<E> handler) {
        List<E> registeredListeners = (List<E>) listeners
                .computeIfAbsent(handler, key -> new ArrayList<>());

        return Collections
                .unmodifiableList(new ArrayList<>(registeredListeners));
    }

    /**
     * Adds a JavaScript invocation to be sent to the client.
     *
     * @param invocation
     *            the invocation to add
     * @since 2.0
     */
    public void addJavaScriptInvocation(
            PendingJavaScriptInvocation invocation) {
        session.checkHasLock();
        pendingJsInvocations.add(invocation);
        pendingJsInvocationOwners.add(invocation.getOwner());
        // Counts an invocation that is queued directly, such as one from
        // Page.executeJs. An invocation queued through its owner being
        // attached is already counted, and counting is idempotent
        invocation.countWhenAttached();
    }

    /**
     * Adds an invocation of the given call to be sent to the client, owned by
     * the root node of the state tree, which is what makes it an invocation of
     * this UI rather than of anything in it.
     * <p>
     * The call runs on nothing in particular, the way JavaScript given to
     * {@link Page#executeJs(String, Object...)} does, rather than on an element
     * the way a call made on one does.
     *
     * @param call
     *            the call to run, not <code>null</code>
     * @return the invocation, which answers with what the client returns
     * @since 25.4
     */
    public PendingJavaScriptResult addJavaScriptInvocation(JsCall call) {
        return addJavaScriptInvocation(new JavaScriptInvocation(call,
                call.getExpression(), call.parametersFor(null)));
    }

    /**
     * Adds a JavaScript invocation to be sent to the client, owned by the root
     * node of the state tree, which is what makes it an invocation of this UI
     * rather than of anything in it.
     *
     * @param invocation
     *            the invocation to add, not <code>null</code>
     * @return the invocation, which answers with what the client returns
     * @since 25.4
     */
    public PendingJavaScriptResult addJavaScriptInvocation(
            JavaScriptInvocation invocation) {
        return addJavaScriptInvocation(getStateTree().getRootNode(),
                invocation);
    }

    /**
     * Adds a JavaScript invocation to be sent to the client, owned by the given
     * node, which is what decides when it is sent and what it is discarded
     * with.
     *
     * @param owner
     *            the node the invocation belongs to, not <code>null</code>
     * @param invocation
     *            the invocation to add, not <code>null</code>
     * @return the invocation, which answers with what the client returns
     * @since 25.4
     */
    public PendingJavaScriptResult addJavaScriptInvocation(StateNode owner,
            JavaScriptInvocation invocation) {
        PendingJavaScriptInvocation pending = new PendingJavaScriptInvocation(
                owner, invocation);
        addJavaScriptInvocation(pending);
        return pending;
    }

    /**
     * Adds a JavaScript invocation to be sent to the client, owned by the given
     * node, and placed among the owner's pending invocations as the given order
     * says.
     *
     * @param owner
     *            the node the invocation belongs to, not <code>null</code>
     * @param invocation
     *            the invocation to add, not <code>null</code>
     * @param order
     *            where the invocation goes among the owner's pending
     *            invocations, not <code>null</code>
     * @return the invocation, which answers with what the client returns
     */
    public PendingJavaScriptResult addJavaScriptInvocation(StateNode owner,
            JavaScriptInvocation invocation, InvocationOrder order) {
        session.checkHasLock();
        PendingJavaScriptInvocation pending = new PendingJavaScriptInvocation(
                owner, invocation, order);
        // The queue stays append-only, and the order is applied once when it
        // is sent, so many owner-first invocations don't each copy the queue
        addJavaScriptInvocation(pending);
        return pending;
    }

    /**
     * Returns the next unique id for a JavaScript initializer registered
     * through {@link Element#addJsInitializer(String, Object...)} on any
     * element in this UI. Shared across the UI so cleanups can be keyed by the
     * id alone on the client side.
     *
     * @return the next initializer id
     * @since 25.2
     */
    public int nextJsInitializerId() {
        session.checkHasLock();
        return nextJsInitializerId++;
    }

    /**
     * Gets all the pending JavaScript invocations that are ready to be sent to
     * a client. Retains pending JavaScript invocations owned by invisible
     * components in the queue.
     *
     * @return a list of pending JavaScript invocations
     */
    public List<PendingJavaScriptInvocation> dumpPendingJavaScriptInvocations() {
        session.checkHasLock();
        pendingTitleUpdateCanceler = null;
        lastUpdateSentTimestamp = Instant.now();

        if (pendingJsInvocations.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Boolean, List<PendingJavaScriptInvocation>> partition = getPendingJavaScriptInvocations()
                .collect(Collectors.partitioningBy(
                        invocation -> invocation.getOwner().isVisible()));

        List<PendingJavaScriptInvocation> readyToSend = partition.get(true);
        readyToSend.forEach(PendingJavaScriptInvocation::setSentToBrowser);

        List<PendingJavaScriptInvocation> retained = partition.get(false);
        // ensure collection is mutable
        pendingJsInvocations = new LinkedHashSet<>(retained);
        pendingJsInvocationOwners = retained.stream()
                .map(PendingJavaScriptInvocation::getOwner)
                .collect(Collectors.toCollection(HashSet::new));

        return inSendOrder(readyToSend);
    }

    /**
     * Discards the pending JavaScript invocations owned by the given node,
     * which are the ones waiting for the node to become visible again.
     * <p>
     * {@link StateTree} calls this for every node that is detached, so the
     * owners are tracked separately to keep it to a single lookup for a node
     * with nothing queued.
     *
     * @param owner
     *            the node whose invocations to discard, not <code>null</code>
     * @since 25.3
     */
    public void discardPendingJavaScriptInvocations(StateNode owner) {
        checkInvocationQueueLock();
        if (!pendingJsInvocationOwners.remove(owner)) {
            return;
        }
        pendingJsInvocations.removeIf(invocation -> {
            if (invocation.getOwner() != owner) {
                return false;
            }
            invocation.stopCounting();
            return true;
        });
    }

    /**
     * Discards every pending JavaScript invocation of the related UI.
     * <p>
     * Called by {@link StateTree} when resynchronizing, which reinitializes the
     * whole client side, so the queue is emptied in one go rather than node by
     * node.
     * 
     * @since 25.3
     */
    public void discardPendingJavaScriptInvocations() {
        checkInvocationQueueLock();
        pendingJsInvocations.forEach(PendingJavaScriptInvocation::stopCounting);
        pendingJsInvocations.clear();
        pendingJsInvocationOwners.clear();
    }

    /**
     * Checks the session lock unless the related UI has never been attached to
     * a session, since a state tree is also manipulated before its UI is
     * initialized and there is no lock to check then.
     */
    private void checkInvocationQueueLock() {
        if (session != null) {
            session.checkHasLock();
        }
    }

    /**
     * Gets the pending javascript invocations added with
     * {@link #addJavaScriptInvocation(PendingJavaScriptInvocation)} after last
     * {@link #dumpPendingJavaScriptInvocations()}.
     *
     * @return the pending javascript invocations, never <code>null</code>
     */
    // Non-private for testing purposes
    Stream<PendingJavaScriptInvocation> getPendingJavaScriptInvocations() {
        session.checkHasLock();
        return pendingJsInvocations.stream()
                .filter(invocation -> !invocation.isCanceled());
    }

    /**
     * Moves each {@link InvocationOrder#OWNER_FIRST} invocation to just before
     * the first {@link InvocationOrder#IN_ORDER} invocation of its owner,
     * unless it is already ahead of it. Everything else keeps its place.
     */
    private static List<PendingJavaScriptInvocation> inSendOrder(
            List<PendingJavaScriptInvocation> invocations) {
        Map<StateNode, List<PendingJavaScriptInvocation>> ownerFirst = invocations
                .stream()
                .filter(invocation -> invocation
                        .getOrder() == InvocationOrder.OWNER_FIRST)
                .collect(Collectors
                        .groupingBy(PendingJavaScriptInvocation::getOwner));
        if (ownerFirst.isEmpty()) {
            return invocations;
        }

        // The set ignores an invocation that has already been added
        Set<PendingJavaScriptInvocation> ordered = new LinkedHashSet<>();
        for (PendingJavaScriptInvocation invocation : invocations) {
            if (invocation.getOrder() == InvocationOrder.IN_ORDER
                    && ownerFirst.containsKey(invocation.getOwner())) {
                ordered.addAll(ownerFirst.remove(invocation.getOwner()));
            }
            ordered.add(invocation);
        }
        return new ArrayList<>(ordered);
    }

    /**
     * Filter pendingJsInvocations to see if an invocation expression is set
     * with given filter string.
     *
     * @param containsFilter
     *            string to filter invocation expressions with
     * @return true if any invocation with given expression is found.
     * @since 24.4
     */
    public boolean containsPendingJavascript(String containsFilter) {
        return getPendingJavaScriptInvocations().anyMatch(js -> js
                .getInvocation().getExpression().contains(containsFilter));
    }

    /**
     * Checks whether a pending invocation is a call of the named method of the
     * given JavaScript definition.
     * <p>
     * This lets a caller recognize what it scheduled itself, such as the router
     * checking for a pending location change, without matching text in a
     * script.
     * <p>
     * Methods are matched by name only, so a call of any overload with the
     * given name counts.
     *
     * @param definitionType
     *            the JavaScript definition, not <code>null</code>
     * @param methodName
     *            the name of the called method, not <code>null</code>
     * @return <code>true</code> if such a call is pending, <code>false</code>
     *         otherwise
     * @since 25.4
     */
    public boolean containsPendingJsCall(Class<?> definitionType,
            String methodName) {
        return getPendingJavaScriptInvocations()
                .map(js -> js.getInvocation().getJsCall())
                .anyMatch(call -> call != null
                        && call.definitionType() == definitionType
                        && call.methodName().equals(methodName));
    }

    /**
     * Records the page title set with {@link Page#setTitle(String)}.
     * <p>
     * You should not set the page title for the browser with this method, use
     * {@link Page#setTitle(String)} instead.
     *
     * @param title
     *            the title to set
     */
    public void setTitle(String title) {
        assert title != null;

        TitleJs titleJs = ui.getPage().executeJs(TitleJs.class);
        if (getSession().getConfiguration().isReactEnabled()) {
            // For react-router we should wait for navigation to finish
            // before updating the title.
            pendingTitleUpdateCanceler = titleJs.setTitleAfterNavigation(title);
        } else {
            pendingTitleUpdateCanceler = titleJs.setTitle(title);
        }

        this.title = title;
    }

    /**
     * Records the text content of the title tag in the application shell.
     * <p>
     * <b>NOTE</b> Intended for internal use, you should not call this method.
     *
     * @param appShellTitle
     *            the appShellTitle to set
     * @since 4.0.4
     */
    public void setAppShellTitle(String appShellTitle) {
        this.appShellTitle = appShellTitle;
    }

    /**
     * Gets the page title recorded with {@link Page#setTitle(String)}.
     * <p>
     * <b>NOTE</b> this might not be up to date with the actual title set since
     * it is not updated from the browser and the update might have been
     * canceled before it has been sent to the browser with
     * {@link #cancelPendingTitleUpdate()}.
     *
     * @return the page title
     */
    public String getTitle() {
        return title;
    }

    /**
     * Gets the stored app shell title.
     * <p>
     * <b>NOTE</b> Intended for internal use, you should not call this method.
     *
     * @return the app shell title
     * @since 4.0.4
     */
    public String getAppShellTitle() {
        return appShellTitle;
    }

    /**
     * Cancels any pending page title update set via {@link #setTitle(String)}.
     *
     * @return <code>true</code> if pending title update was cancelled,
     *         <code>false</code> if not
     */
    public boolean cancelPendingTitleUpdate() {
        if (pendingTitleUpdateCanceler == null) {
            return false;
        }

        boolean result = pendingTitleUpdateCanceler.cancelExecution();
        pendingTitleUpdateCanceler = null;
        return result;
    }

    /**
     * Restores the app shell title if the current page title is empty, i.e. the
     * route target does not define a title.
     * <p>
     * <b>NOTE</b> Intended for internal use, you should not call this method.
     *
     * @since 25.4
     */
    public void restoreAppShellTitleIfEmpty() {
        // app shell title is computed from the title tag in index.html
        if ((title == null || title.isEmpty()) && appShellTitle != null
                && !appShellTitle.isEmpty()) {
            cancelPendingTitleUpdate();
            setTitle(appShellTitle);
        }
    }

    /**
     * Populate the routerTargetChain with RouterLayouts, but only if the target
     * chain is empty. If the chain contains elements the given list is ignored.
     *
     * @param layouts
     *            stored router target chain to set as last navigated chain
     * @since 24.8
     */
    public void setRouterTargetChain(List<RouterLayout> layouts) {
        if (routerTargetChain.isEmpty()) {
            routerTargetChain.addAll(layouts);
        }
    }

    /**
     * Shows a route target in the related UI. This method is intended for
     * framework use only. Use {@link UI#navigate(String)} to change the route
     * target that is shown in a UI.
     *
     * @param viewLocation
     *            the location of the route target relative to the servlet
     *            serving the UI, not <code>null</code>
     * @param target
     *            the component to show, not <code>null</code>
     * @param layouts
     *            the parent layouts
     * @since 4.0
     */
    public void showRouteTarget(Location viewLocation, Component target,
            List<RouterLayout> layouts) {
        assert target != null;
        assert viewLocation != null;

        HasElement oldRoot = null;
        if (!routerTargetChain.isEmpty()) {
            oldRoot = routerTargetChain.get(routerTargetChain.size() - 1);
        }

        this.viewLocation = viewLocation;

        // Assemble previous parent-child relationships to enable detecting
        // changes
        Map<RouterLayout, HasElement> oldChildren = new IdentityHashMap<>();
        for (int i = 0; i < routerTargetChain.size() - 1; i++) {
            HasElement child = routerTargetChain.get(i);
            RouterLayout parent = (RouterLayout) routerTargetChain.get(i + 1);

            oldChildren.put(parent, child);
        }

        routerTargetChain = new ArrayList<>();
        routerTargetChain.add(target);

        if (layouts != null) {
            routerTargetChain.addAll(layouts);
        }

        // If the old and the new router target chains are not intersect,
        // meaning that the new chain doesn't contain the root router
        // layout node of the old chain, this aims to recursively remove
        // content of the all nested router layouts of the given old content
        // to be detached. This is needed to let Dependency Injection
        // frameworks to re-create managed components with no
        // duplicates/leftovers.
        if (oldRoot != null && !routerTargetChain.contains(oldRoot)) {
            oldChildren.forEach(RouterLayout::removeRouterLayoutContent);
        }

        // Ensure the entire chain is connected
        HasElement previous = null;
        for (HasElement current : routerTargetChain) {
            if (previous != null || oldChildren.containsKey(current)) {
                /*
                 * Either we're beyond the initial leaf entry, or then it's now
                 * the leaf but was previously a non-leaf.
                 *
                 * In either case, we should update the contents of the current
                 * entry based on its current position in the chain.
                 */
                assert current instanceof RouterLayout
                        : "All parts of the chain except the first must implement "
                                + RouterLayout.class.getSimpleName();

                HasElement oldContent = oldChildren.get(current);
                HasElement newContent = previous;

                if (oldContent != newContent) {
                    RouterLayout layout = (RouterLayout) current;
                    removeChildrenContentFromRouterLayout(layout, oldChildren);
                    layout.showRouterLayoutContent(newContent);
                }
            }
            previous = current;
        }
        if (getSession().getService().getDeploymentConfiguration()
                .isReactEnabled()
                && getRouter().getRegistry()
                        .getNavigationTarget(viewLocation.getPath()).isEmpty()
                && target instanceof RouterLayout) {
            // Add ReactRouterOutlet to RouterLayout if not targeting a server
            // route when using react.
            try {
                Component reactOutlet = Instantiator.get(ui)
                        .createComponent((Class<? extends Component>) getClass()
                                .getClassLoader().loadClass(
                                        "com.vaadin.flow.component.react.ReactRouterOutlet"));
                RouterLayout layout = (RouterLayout) target;
                layout.getElement().getChildren()
                        .filter(element -> element.getTag()
                                .equals(reactOutlet.getClass()
                                        .getAnnotation(Tag.class).value()))
                        .forEach(Element::removeFromParent);
                layout.showRouterLayoutContent(reactOutlet);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(
                        "No ReactRouterOutlet available on classpath", e);
            }
        }

        // Final "previous" from the chain is the root component
        HasElement root = previous;

        if (root == null) {
            throw new IllegalArgumentException(
                    "Root can't be null here since we know there's at least one item in the chain");
        }

        internalsHandler.updateRoot(ui, oldRoot, root);
    }

    /**
     * Move all the children of the other UI to this current UI.
     *
     * @param otherUI
     *            the other UI to transfer content from.
     * @since 3.0
     */
    public void moveElementsFrom(UI otherUI) {
        internalsHandler.moveToNewUI(otherUI, ui);
    }

    /**
     * Gets the id of the UI that this UI last took a preserved navigation chain
     * from.
     * <p>
     * The router hands the navigation chain of a
     * {@link com.vaadin.flow.router.PreserveOnRefresh} route over to a new UI
     * of the same browser window, e.g. when the page is reloaded. Integrations
     * that keep state for the components of the chain use this to move that
     * state along with the components.
     *
     * @return the id of the UI that the preserved navigation chain was taken
     *         from, or {@code -1} if this UI has not taken a preserved chain
     *         from another UI
     * @since 25.5
     */
    public int getPreservedChainSourceUIId() {
        return preservedChainSourceUIId;
    }

    /**
     * Records that this UI has taken the preserved navigation chain of another
     * UI. Called by the router when it hands the chain over.
     *
     * @param sourceUIId
     *            the id of the UI that the preserved navigation chain was taken
     *            from
     * @see #getPreservedChainSourceUIId()
     * @since 25.5
     */
    public void setPreservedChainSourceUIId(int sourceUIId) {
        preservedChainSourceUIId = sourceUIId;
    }

    /**
     * Gets the currently active router target and parent layouts.
     *
     * @return a list of active router target and parent layout instances,
     *         starting from the innermost part
     */
    public List<HasElement> getActiveRouterTargetsChain() {
        return Collections.unmodifiableList(routerTargetChain);
    }

    /**
     * Gets the location of the currently shown view. The location is relative
     * the servlet mapping used for serving the related UI.
     *
     * @return the view location, not <code>null</code>
     */
    public Location getActiveViewLocation() {
        return viewLocation;
    }

    /**
     * Gets the cached read-only {@link Signal} that holds the current
     * {@link RouterState} for this UI. Backs
     * {@link com.vaadin.flow.component.UI#routerStateSignal()}.
     *
     * @return the read-only router state signal, not <code>null</code>
     * @since 25.2
     */
    public Signal<RouterState> getRouterStateSignal() {
        return readonlyRouterStateSignal;
    }

    /**
     * Updates the {@link RouterState} value held by this UI's router state
     * signal. Called by the navigation pipeline whenever a navigation
     * completes, immediately before {@link AfterNavigationListener}s are
     * notified.
     *
     * @param state
     *            the new router state, not <code>null</code>
     * @since 25.2
     */
    public void updateRouterState(RouterState state) {
        routerStateSignal.set(state);
    }

    /**
     * Gets the VaadinSession to which the related UI is attached.
     *
     * <p>
     * The method will return {@code null} if the UI is not currently attached
     * to a VaadinSession.
     *
     * @return the VaadinSession to which the related UI is attached
     */
    public VaadinSession getSession() {
        return session;
    }

    /**
     * Checks whether the current thread may use the related UI directly: the UI
     * is the current UI and the current thread holds the lock of its session.
     * <p>
     * The current UI alone is not enough, as code that sets the current UI
     * without locking the session would otherwise use the UI without the lock.
     *
     * @return {@code true} if the related UI is the current UI and its session
     *         is locked by the current thread, {@code false} otherwise
     * @since 25.4
     */
    public boolean isCurrentAndLocked() {
        return UI.getCurrent() == ui && session != null && session.hasLock();
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(UIInternals.class.getName());
    }

    /**
     * Returns the helper which handles loading of dependencies (css, js).
     *
     * @return the dependency list helper
     */
    public DependencyList getDependencyList() {
        return dependencyList;
    }

    /**
     * Removes a stylesheet by its dependency ID.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     *
     * @param dependencyId
     *            the ID of the stylesheet dependency to remove
     * @since 25.0
     */
    public void removeStyleSheet(String dependencyId) {
        // Always add to pending removals - the client gracefully handles
        // removal of non-existent IDs. This ensures duplicate registrations
        // work.
        if (dependencyId != null) {
            pendingStyleSheetRemovals.add(dependencyId);
            dependencyList.remove(dependencyId);
        }
    }

    /**
     * Gets the pending stylesheet removals to be sent to the client.
     *
     * @return the set of dependency IDs to remove
     * @since 25.0
     */
    public Set<String> getPendingStyleSheetRemovals() {
        return new HashSet<>(pendingStyleSheetRemovals);
    }

    /**
     * Clears the pending stylesheet removals.
     * 
     * @since 25.0
     */
    public void clearPendingStyleSheetRemovals() {
        pendingStyleSheetRemovals.clear();
    }

    /**
     * Checks whether the changes sent to the client in the response currently
     * being built should be applied within a view transition.
     *
     * @return {@code true} if the changes should be applied within a view
     *         transition, {@code false} otherwise
     * @since 25.4.1
     */
    public boolean isViewTransitionRequested() {
        return viewTransitionRequested;
    }

    /**
     * Sets whether the changes sent to the client in the response currently
     * being built should be applied within a view transition.
     * <p>
     * The flag is reset once the response has been written, so it only affects
     * a single response.
     *
     * @param viewTransitionRequested
     *            {@code true} to apply the changes within a view transition,
     *            {@code false} otherwise
     * @since 25.4.1
     */
    public void setViewTransitionRequested(boolean viewTransitionRequested) {
        session.checkHasLock();
        this.viewTransitionRequested = viewTransitionRequested;
    }

    /**
     * Adds the dependencies defined using {@link StyleSheet} or
     * {@link JavaScript} on the given Component class.
     *
     * @param componentClass
     *            the component class to read annotations from
     */
    public void addComponentDependencies(
            Class<? extends Component> componentClass) {
        Page page = ui.getPage();
        DependencyInfo dependencies = ComponentUtil
                .getDependencies(session.getService(), componentClass);
        // In npm mode, add external JavaScripts directly to the page.
        addRuntimeDependencies(componentClass, dependencies);
        if (mightHaveChunk(componentClass, dependencies)) {
            triggerChunkLoading(componentClass);
        }

        dependencies.getStyleSheets().forEach(styleSheet -> {
            String resolved = FrontendDependencyUrlResolver
                    .resolveToContextRoot(styleSheet.value());
            if (resolved != null) {
                page.addStyleSheet(resolved, styleSheet.loadMode(),
                        styleSheet.layer().isEmpty() ? null
                                : styleSheet.layer());
            }
        });

        VaadinService service = session.getService();
        if (!service.getDeploymentConfiguration().isProductionMode()) {
            dependencies.getStyleSheets().forEach(styleSheet -> {
                String resolved = FrontendDependencyUrlResolver
                        .resolveToContextRoot(styleSheet.value());
                if (resolved != null) {
                    ActiveStyleSheetTracker.get(service)
                            .trackAddForComponent(resolved);
                }
            });
        }

        warnForUnavailableBundledDependencies(componentClass, dependencies);
    }

    private boolean mightHaveChunk(Class<? extends Component> componentClass,
            DependencyInfo dependencies) {
        if (!dependencies.isEmpty()) {
            return true;
        }
        return componentClass.getAnnotation(Route.class) != null;
    }

    private void triggerChunkLoading(
            Class<? extends Component> componentClass) {
        boolean isProductionMode = ui.getSession() != null
                && ui.getSession().getConfiguration().isProductionMode();
        Set<String> chunkIds = new LinkedHashSet<>();
        if (isProductionMode) {
            collectProductionChunkIds(componentClass, chunkIds,
                    new HashSet<>());
        } else {
            chunkIds.add(BundleUtils.getChunkId(componentClass));
        }
        // What Page.addDynamicImport(JsFunction) adds, created once per chunk
        // rather than every time a response attaches a component of it
        chunkIds.forEach(chunkId -> dependencyList
                .add(chunkDependencies.computeIfAbsent(chunkId,
                        id -> new Dependency(CHUNK_JS.loadChunk(id)))));
    }

    private static void collectProductionChunkIds(
            Class<? extends Component> componentClass, Set<String> chunkIds,
            Set<Class<?>> visited) {
        if (!visited.add(componentClass)) {
            return;
        }
        // When using the default production bundle, the chunk for a specific
        // Flow component subclass may not be present (e.g. MyChart < Chart)
        // However, the required imports are in the bundle, associated with
        // the chunk id of the parent class.
        // Force loading of potential chunks for all parent classes in the
        // component hierarchy. DependencyList takes care to prevent loading
        // the same chunk multiple times.
        Class<?> clazz = componentClass;
        while (clazz != Component.class) {
            chunkIds.add(BundleUtils.getChunkId(clazz.getName()));
            clazz = clazz.getSuperclass();
        }
        // The default production bundle has a chunk per component class, so
        // the imports of a @Uses target are only loaded through its own chunk
        for (Uses uses : AnnotationReader.getAnnotationsFor(componentClass,
                Uses.class)) {
            // Only components have chunks of their own
            if (Component.class.isAssignableFrom(uses.value())) {
                collectProductionChunkIds(
                        uses.value().asSubclass(Component.class), chunkIds,
                        visited);
            }
        }
    }

    private void warnForUnavailableBundledDependencies(
            Class<? extends Component> componentClass,
            DependencyInfo dependencies) {
        if (ui.getSession() == null
                || !ui.getSession().getConfiguration().isProductionMode()) {
            return;
        }

        List<String> jsDeps = new ArrayList<>();
        // type=MODULE values and values with a runtime prefix are deliberately
        // kept out of the bundle and are loaded at runtime instead, so their
        // absence is not a problem
        jsDeps.addAll(dependencies.getJavaScripts().stream().filter(
                js -> !FrontendDependencyUrlResolver.isRuntimeJavaScript(js))
                .map(JavaScript::value).toList());
        jsDeps.addAll(dependencies.getJsModules().stream().map(JsModule::value)
                .filter(src -> !FrontendDependencyUrlResolver
                        .isRuntimeDependencyUrl(src))
                .toList());

        if (!jsDeps.isEmpty()) {
            maybeWarnAboutDependencies(componentClass, jsDeps);
        }
    }

    private void maybeWarnAboutDependencies(
            Class<? extends Component> componentClass, List<String> jsDeps) {
        if (warnedAboutDeps.add(componentClass)) {
            for (String jsDep : jsDeps) {
                if (bundledImports != null && !bundledImports.contains(jsDep)) {
                    getLogger().error("The component class "
                            + componentClass.getName() + " includes '" + jsDep
                            + "' but this file was not included when creating the production bundle. The component will not work properly. Check that you have a reference to the component and that you are not using it only through reflection. If needed add a @Uses("
                            + componentClass.getSimpleName()
                            + ".class) where it is used.");
                    // Only warn for one file
                    return;
                }
            }

        }

    }

    private void addRuntimeDependencies(
            Class<? extends Component> componentClass,
            DependencyInfo dependency) {
        Page page = ui.getPage();
        boolean productionMode = ui.getSession() != null
                && ui.getSession().getConfiguration().isProductionMode();
        // Bundled developmentOnly values are left out of the production bundle
        // by the build. Runtime values never go through the bundle, so the
        // same rule has to be applied here (for both @JavaScript and
        // @JsModule), otherwise a developmentOnly script would be loaded in
        // production too.
        dependency.getJavaScripts().stream()
                .filter(FrontendDependencyUrlResolver::isRuntimeJavaScript)
                .filter(js -> !productionMode || !js.developmentOnly())
                .forEach(js -> {
                    // Checked before resolving the value so that an
                    // unsupported combination is reported even when the value
                    // itself would be rejected
                    if (js.type() == JavaScript.Type.MODULE
                            && js.loadMode() == LoadMode.INLINE) {
                        throw new IllegalArgumentException("The @JavaScript('"
                                + js.value() + "') annotation on "
                                + componentClass.getName()
                                + " uses LoadMode.INLINE together with Type.MODULE, which is not supported. Use LoadMode.EAGER or LoadMode.LAZY, or Type.SCRIPT if the contents must be inlined into the page.");
                    }
                    String resolved = FrontendDependencyUrlResolver
                            .resolveRuntimeJavaScript(js.value());
                    if (resolved == null) {
                        return;
                    }
                    page.addJavaScript(resolved, js.loadMode(), js.type());
                });
        // Must match the runtime URL check that keeps @JsModule values out of
        // the bundle at build time (FrontendClassVisitor and
        // FullDependenciesScanner), so each value is loaded exactly once.
        dependency.getJsModules().stream()
                .filter(js -> FrontendDependencyUrlResolver
                        .isRuntimeDependencyUrl(js.value()))
                .filter(js -> !productionMode || !js.developmentOnly())
                // Resolved like a runtime @JavaScript value, so that the same
                // value is accepted or rejected for both annotations
                .map(js -> FrontendDependencyUrlResolver
                        .resolveRuntimeJavaScript(js.value()))
                .filter(Objects::nonNull)
                .forEach(resolved -> page.addJavaScript(resolved,
                        LoadMode.EAGER, JavaScript.Type.MODULE));
    }

    /**
     * Gets the constant pool that is used for keeping track of constants shared
     * with the client for this UI.
     *
     * @return the constant pool to use, not <code>null</code>
     */
    public ConstantPool getConstantPool() {
        return constantPool;
    }

    /**
     * Get the latest handled location or empty optional if no active
     * navigation.
     *
     * @return location if navigated during active navigation or {@code null}
     */
    public Location getLastHandledLocation() {
        return lastHandledNavigation;
    }

    /**
     * Set the latest navigation location for active navigation.
     *
     * @param location
     *            last location navigated to
     */
    public void setLastHandledNavigation(Location location) {
        lastHandledNavigation = location;
        if (location != null) {
            setLocationForRefresh(location);
        }
    }

    /**
     * Store refresh location for refreshCurrentRoute.
     *
     * @param location
     *            current location.
     * @since 24.7.1
     */
    public void setLocationForRefresh(Location location) {
        locationForRefresh = location;
    }

    /**
     * Re-navigates to the current route. Also re-instantiates the route target
     * component, and optionally all layouts in the route chain.
     * <p>
     *
     * If components with modality are currently defined for the UI, the whole
     * route chain will be refreshed regardless the {@code refreshRouteChain}
     * parameter, because otherwise it would not be possible to preserve the
     * correct modality cardinality and order.
     *
     * @param refreshRouteChain
     *            {@code true} to refresh all layouts in the route chain,
     *            {@code false} to only refresh the route instance
     * @since 24.4
     */
    public void refreshCurrentRoute(boolean refreshRouteChain) {
        if (locationForRefresh == null) {
            getLogger().warn("Latest navigation location is not set. "
                    + "Unable to refresh the current route.");
        } else {
            getRouter().navigate(ui, locationForRefresh,
                    NavigationTrigger.REFRESH_ROUTE, (BaseJsonNode) null, true,
                    refreshRouteChain || hasModalityComponent());
        }
    }

    /**
     * Checks if an error view is currently being displayed. An error view is a
     * component that implements HasErrorParameter.
     *
     * @return true if showing an error view, false otherwise
     * @since 25.0.6
     */
    public boolean isShowingErrorView() {
        if (routerTargetChain.isEmpty()) {
            return false;
        }
        // The first element in the chain is the actual view component
        HasElement target = routerTargetChain.get(0);
        return target instanceof com.vaadin.flow.router.HasErrorParameter;
    }

    /**
     * Check if we have already started navigation to some location on this
     * roundtrip.
     *
     * @return true if the last navigation location {@code !=} null
     */
    public boolean hasLastHandledLocation() {
        return lastHandledNavigation != null;
    }

    /**
     * Clear latest handled navigation location.
     */
    public void clearLastHandledNavigation() {
        lastHandledNavigation = null;
    }

    /**
     * Get stored {@link ContinueNavigationAction} if any.
     *
     * @return continue navigation action object
     */
    public ContinueNavigationAction getContinueNavigationAction() {
        return continueNavigationAction;
    }

    /**
     * Set a {@link ContinueNavigationAction} or null to clear existing action.
     *
     * @param continueNavigationAction
     *            continue navigation action to store or null
     */
    public void setContinueNavigationAction(
            ContinueNavigationAction continueNavigationAction) {
        this.continueNavigationAction = continueNavigationAction;
    }

    /**
     * Marks that the router has started handling a navigation for this UI.
     * Every call must be matched by a call to {@link #exitNavigation()}, also
     * when the navigation fails. For framework use only.
     *
     * @return {@code true} if this is the outermost navigation, {@code false}
     *         if it is nested inside a navigation that is already being
     *         handled, such as a forward, a reroute or an error view
     * @since 25.4
     */
    public boolean enterNavigation() {
        return navigationDepth++ == 0;
    }

    /**
     * Marks that the router has finished handling a navigation started with
     * {@link #enterNavigation()}. For framework use only.
     * 
     * @since 25.4
     */
    public void exitNavigation() {
        navigationDepth--;
        if (navigationDepth == 0) {
            navigationFailure = null;
        }
    }

    /**
     * Records the exception for which an error view is rendered during the
     * ongoing navigation. Only the first exception of a navigation is kept,
     * since any later one comes from handling the first. Nothing is recorded
     * outside a navigation started with {@link #enterNavigation()}. For
     * framework use only.
     *
     * @param exception
     *            the exception the error view is rendered for, not {@code null}
     * @since 25.4
     */
    public void recordNavigationFailure(Exception exception) {
        if (navigationDepth > 0 && navigationFailure == null) {
            navigationFailure = exception;
        }
    }

    /**
     * Gets the exception for which an error view was rendered during the
     * ongoing navigation. For framework use only.
     *
     * @return the exception, or {@code null} if no error view has been rendered
     *         during the ongoing navigation
     * @since 25.4
     */
    public @Nullable Exception getNavigationFailure() {
        return navigationFailure;
    }

    /**
     * Sets the application id tied with this UI. Different applications in the
     * same page have different unique ids.
     *
     * @param fullAppId
     *            the (full, not stripped) id of the application tied with this
     *            UI
     * @since 24.1
     */
    public void setFullAppId(String fullAppId) {
        this.fullAppId = fullAppId;
        this.appId = APP_ID_REPLACE_PATTERN.matcher(fullAppId).replaceAll("");
    }

    /**
     * Gets the application id tied with this UI. Different applications in the
     * same page have different unique ids.
     *
     * @return the id of the application tied with this UI
     */
    public String getAppId() {
        return appId;
    }

    /**
     * Gets the full app id, which funnily enough is not the same as appId. This
     * really should be removed but not right now. Don't use this method, it
     * will be gone.
     *
     * @return the full app id
     * @since 24.1
     */
    public String getFullAppId() {
        return fullAppId;
    }

    /**
     * Gets the router used for navigating in this UI, if the router was active
     * when this UI was initialized.
     *
     * @return the router used for this UI, or <code>null</code> if there is no
     *         router or the UI doesn't support navigation.
     */
    public Router getRouter() {
        return ui.isNavigationSupported()
                ? getSession().getService().getRouter()
                : null;
    }

    /**
     * Checks if there are changes waiting to be sent to the client side.
     *
     * @return <code>true</code> if there are pending changes,
     *         <code>false</code> otherwise
     */
    public boolean isDirty() {
        return getStateTree().isDirty() || getPendingJavaScriptInvocations()
                .anyMatch(invocation -> invocation.getOwner().isVisible());
    }

    /**
     * Sets the relative path from the UI (servlet) path to the context root.
     *
     * @param contextRootRelativePath
     *            the relative path from servlet to context root
     */
    public void setContextRoot(String contextRootRelativePath) {
        this.contextRootRelativePath = contextRootRelativePath;
    }

    /**
     * Gets the relative path from the UI (servlet) path to the context root.
     *
     * @return the relative path from servlet to context root
     */
    public String getContextRootRelativePath() {
        return contextRootRelativePath;
    }

    /**
     * Sets the drag source of an active HTML5 drag event.
     *
     * @param activeDragSourceComponent
     *            the drag source component
     * @since 2.0
     */
    public void setActiveDragSourceComponent(
            Component activeDragSourceComponent) {
        this.activeDragSourceComponent = activeDragSourceComponent;
    }

    /**
     * Gets the drag source of an active HTML5 drag event.
     *
     * @return Extension of the drag source component if the drag event is
     *         active and originated from this UI, {@literal null} otherwise.
     * @since 2.0
     */
    public Component getActiveDragSourceComponent() {
        return activeDragSourceComponent;
    }

    /**
     * Gets the UI that this instance belongs to.
     *
     * @return the UI instance.
     */
    public UI getUI() {
        return ui;
    }

    /**
     * Returns the extended client details. If browser details have not been
     * received yet, returns a placeholder instance with default values (all
     * dimensions set to -1). The placeholder will be updated with actual values
     * when the browser details are received.
     *
     * @return the extended client details (never {@code null})
     * @since 2.0
     */
    public ExtendedClientDetails getExtendedClientDetails() {
        if (extendedClientDetails == null) {
            // Create placeholder with default values
            extendedClientDetails = new ExtendedClientDetails(ui, null, null,
                    null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null);
        }
        return extendedClientDetails;
    }

    /**
     * Updates the extended client details.
     *
     * @param details
     *            the updated extended client details.
     * @since 2.0
     */
    public void setExtendedClientDetails(ExtendedClientDetails details) {
        this.extendedClientDetails = details;
    }

    /**
     * Returns the reactive signal holding the geolocation availability for this
     * UI. Starts as {@link GeolocationAvailability#UNKNOWN} before the first
     * client bootstrap report, then transitions to the value the browser
     * reports and reflects subsequent updates. Application code reads it via
     * {@link com.vaadin.flow.component.geolocation.Geolocation#availabilityHintSignal()}.
     *
     * @return the availability signal
     * @since 25.2
     */
    public ValueSignal<GeolocationAvailability> getGeolocationAvailabilitySignal() {
        return geolocationAvailabilitySignal;
    }

    /**
     * Updates the geolocation availability signal. For framework use only.
     *
     * @param availability
     *            the new availability
     * @since 25.2
     */
    public void setGeolocationAvailability(
            GeolocationAvailability availability) {
        this.geolocationAvailabilitySignal.set(availability);
    }

    /**
     * Returns the read-only reactive signal holding the Web Share API support
     * state for this UI. Starts as {@link WebShareSupport#UNKNOWN} before the
     * first client bootstrap report, then transitions to the value the browser
     * reports. Application code reads it via
     * {@link com.vaadin.flow.component.webshare.WebShare#supportSignal()}.
     *
     * @return the support signal
     * @since 25.2
     */
    public Signal<WebShareSupport> getWebShareSupportSignalReadOnly() {
        return webShareSupportReadOnly;
    }

    /**
     * Updates the Web Share support signal. For framework use only.
     *
     * @param support
     *            the new support state
     * @since 25.2
     */
    public void setWebShareSupport(WebShareSupport support) {
        this.webShareSupportSignal.set(support);
    }

    /**
     * Returns the geolocation client currently bound to this UI, or
     * {@code null} if none has been installed yet. Framework-internal:
     * application code resolves the client through the static
     * {@link com.vaadin.flow.component.geolocation.Geolocation} API, which
     * lazily installs a default client on first use.
     *
     * @return the installed geolocation client, or {@code null}
     * @since 25.2
     */
    public GeolocationClient getGeolocationClient() {
        return geolocationClient;
    }

    /**
     * Installs the given geolocation client on this UI, replacing any previous
     * one. The previous client is closed; the availability signal is seeded
     * with the new client's current availability and updated whenever the
     * client reports a change. Framework-internal entry point used by the
     * default {@code Geolocation} bootstrap and by external test drivers that
     * substitute a browserless client.
     *
     * @param client
     *            the client to install, never {@code null}
     * @since 25.2
     */
    public void setGeolocationClient(GeolocationClient client) {
        if (geolocationClient != null) {
            geolocationClient.close();
        }
        if (geolocationClientAvailabilityRegistration != null) {
            geolocationClientAvailabilityRegistration.remove();
        }
        geolocationClient = client;
        setGeolocationAvailability(client.currentAvailability());
        geolocationClientAvailabilityRegistration = client
                .subscribeAvailability(this::setGeolocationAvailability);
    }

    /**
     * Returns the read-only view of the wake-lock active signal for this UI.
     * Application code reads it via
     * {@link com.vaadin.flow.component.wakelock.WakeLock#activeSignal()}.
     *
     * @return the read-only active signal
     * @since 25.2
     */
    public Signal<Boolean> getWakeLockActiveSignalReadOnly() {
        return wakeLockActiveReadOnly;
    }

    /**
     * Updates the wake-lock active signal. For framework use only.
     *
     * @param active
     *            the new active state
     * @since 25.2
     */
    public void setWakeLockActive(boolean active) {
        this.wakeLockActiveSignal.set(active);
    }

    /**
     * Returns the read-only view of the wake-lock availability signal for this
     * UI. Application code reads it via
     * {@link com.vaadin.flow.component.wakelock.WakeLock#availabilitySignal()}.
     *
     * @return the read-only availability signal
     * @since 25.2
     */
    public Signal<WakeLockAvailability> getWakeLockAvailabilitySignalReadOnly() {
        return wakeLockAvailabilityReadOnly;
    }

    /**
     * Updates the wake-lock availability signal. For framework use only.
     *
     * @param availability
     *            the new availability
     * @since 25.2
     */
    public void setWakeLockAvailability(WakeLockAvailability availability) {
        this.wakeLockAvailabilitySignal.set(availability);
    }

    /**
     * Returns whether the per-UI DOM listener that bridges
     * {@code vaadin-wake-lock-change} events into
     * {@link #setWakeLockActive(boolean)} has already been installed. For
     * framework use only.
     *
     * @return {@code true} if the listener has been installed
     * @since 25.2
     */
    public boolean isWakeLockListenerInstalled() {
        return wakeLockListenerInstalled;
    }

    /**
     * Marks the per-UI wake-lock DOM listener as installed so subsequent
     * {@link com.vaadin.flow.component.wakelock.WakeLock} calls do not install
     * a duplicate. For framework use only.
     * 
     * @since 25.2
     */
    public void markWakeLockListenerInstalled() {
        this.wakeLockListenerInstalled = true;
    }

    /**
     * Returns the read-only view of the screen orientation signal for this UI.
     * Application code reads it via
     * {@link com.vaadin.flow.component.screenorientation.ScreenOrientation#orientationSignal()}.
     *
     * @return the read-only screen orientation signal
     * @since 25.2
     */
    public Signal<ScreenOrientationData> getScreenOrientationSignalReadOnly() {
        return screenOrientationReadOnly;
    }

    /**
     * Checks whether the listener that keeps the web notification permission
     * signal up to date is installed. Can be called from any thread. For
     * framework use only.
     *
     * @return {@code true} if the listener is installed
     */
    public boolean isWebNotificationPermissionWired() {
        return webNotificationPermissionWired;
    }

    /**
     * Installs, once per UI, the DOM listener that bridges
     * {@code vaadin-screen-orientation-change} events into the screen
     * orientation signal. Guarded by a flag so repeated calls do not attach
     * duplicate listeners. For framework use only.
     * 
     * @since 25.2
     */
    public void ensureScreenOrientationWired() {
        if (screenOrientationListenerInstalled) {
            return;
        }
        screenOrientationListenerInstalled = true;
        ui.getElement().addEventListener(SCREEN_ORIENTATION_CHANGE_EVENT,
                e -> applyScreenOrientation(
                        e.getEventDetail(ScreenOrientationDetail.class)))
                .addEventDetail().allowInert();
    }

    /**
     * Seeds the screen orientation signal from raw client-side values (e.g.
     * from the initial bootstrap parameters) and ensures the change listener is
     * installed. A {@code null} or empty type leaves the current value
     * untouched; an unparseable angle is treated as {@code 0} so a valid type
     * is still applied. For framework use only.
     *
     * @param type
     *            the raw orientation type from the client, or {@code null}
     * @param angle
     *            the raw orientation angle from the client, or {@code null}
     * @since 25.2
     */
    public void setScreenOrientationFromClient(@Nullable String type,
            @Nullable String angle) {
        ensureScreenOrientationWired();
        int angleValue;
        try {
            angleValue = angle == null ? 0 : Integer.parseInt(angle);
        } catch (NumberFormatException e) {
            getLogger().debug(
                    "Unparseable screen orientation angle from client: {}",
                    angle);
            angleValue = 0;
        }
        applyScreenOrientation(type, angleValue);
    }

    private void applyScreenOrientation(
            @Nullable ScreenOrientationDetail detail) {
        if (detail != null) {
            applyScreenOrientation(detail.type(), detail.angle());
        }
    }

    private void applyScreenOrientation(@Nullable String type, int angle) {
        if (type == null || type.isEmpty()) {
            return;
        }
        try {
            screenOrientationSignal.set(new ScreenOrientationData(
                    ScreenOrientationType.fromClientValue(type), angle));
        } catch (IllegalArgumentException e) {
            getLogger().debug("Unknown screen orientation type from client: {}",
                    type);
        }
    }

    private record ScreenOrientationDetail(@Nullable String type,
            int angle) implements Serializable {
    }

    /**
     * Returns the read-only view of the web notification permission signal for
     * this UI. Application code reads it via
     * {@link com.vaadin.flow.component.webnotification.WebNotification#permissionSignal()}.
     *
     * @return the read-only permission signal
     */
    public Signal<WebNotificationPermission> getWebNotificationPermissionSignalReadOnly() {
        return webNotificationPermissionReadOnly;
    }

    /**
     * Seeds the web notification permission signal from the raw client-side
     * value (e.g. from the initial bootstrap parameters) and ensures the
     * listener for subsequent permission changes is installed. A {@code null}
     * or unknown value leaves the current permission untouched. For framework
     * use only.
     *
     * @param permission
     *            the raw permission from the client, or {@code null}
     */
    public void setWebNotificationPermissionFromClient(
            @Nullable String permission) {
        ensureWebNotificationPermissionWired();
        applyWebNotificationPermission(permission);
    }

    /**
     * Installs, once per UI, the DOM listener that bridges
     * {@code vaadin-web-notification-permission-change} events into the web
     * notification permission signal. Guarded by a flag so repeated calls do
     * not attach duplicate listeners. Like other methods that change the UI, it
     * needs the session lock. For framework use only.
     */
    public void ensureWebNotificationPermissionWired() {
        if (webNotificationPermissionWired) {
            return;
        }
        ui.getElement()
                .addEventListener(WEB_NOTIFICATION_PERMISSION_CHANGE_EVENT,
                        e -> applyWebNotificationPermission(
                                e.getEventDetail(String.class)))
                .addEventDetail().allowInert();
        webNotificationPermissionWired = true;
    }

    private void applyWebNotificationPermission(@Nullable String permission) {
        if (permission == null) {
            return;
        }
        try {
            webNotificationPermissionSignal
                    .set(WebNotificationPermission.valueOf(permission));
        } catch (IllegalArgumentException e) {
            getLogger().debug(
                    "Unknown web notification permission from " + "client: {}",
                    permission);
        }
    }

    /**
     * Check if we have a modal component defined for the UI.
     *
     * @return {@code true} if modal component is defined
     * @since 23.0
     */
    public boolean hasModalComponent() {
        return getActiveModalComponent() != null;
    }

    /**
     * Check if we have a component with modality defined for the UI, that is a
     * child component set either {@link ModalityMode#STRICT} or
     * {@link ModalityMode#VISUAL}.
     * <p>
     * Differently from {@link #hasModalComponent()}, this also takes into
     * account components that show a modality curtain on the client side
     * without making the UI inert.
     *
     * @return {@code true} if a component with modality is defined
     * @since 25.3.5
     */
    public boolean hasModalityComponent() {
        return modalityStack != null && !modalityStack.isEmpty();
    }

    /**
     * Gets all child components with modality, that is components set either
     * {@link ModalityMode#STRICT} or {@link ModalityMode#VISUAL}, most recently
     * set first.
     *
     * @return the components with modality, never {@code null}
     * @since 25.3.5
     */
    public List<Component> getModalityComponents() {
        if (!hasModalityComponent()) {
            return Collections.emptyList();
        }
        return modalityStack.stream().map(ModalityEntry::component).toList();
    }

    /**
     * Gets the most recently set child component with modality, that is a
     * component set either {@link ModalityMode#STRICT} or
     * {@link ModalityMode#VISUAL}.
     * <p>
     * Differently from {@link #getActiveModalComponent()}, which only returns
     * the component that escapes the inert state of the UI, this also returns
     * components that show a modality curtain on the client side without making
     * the UI inert. Overlays opened while such a component is showing have to
     * be added inside it, since the curtain blocks pointer events and traps
     * focus outside of it.
     *
     * @return the most recently set component with modality, or {@code null} if
     *         there is none
     * @since 25.3.5
     */
    public Component getActiveModalityComponent() {
        if (!hasModalityComponent()) {
            return null;
        }
        return modalityStack.peek().component();
    }

    /**
     * Get the active modal component if modal components set.
     *
     * @return the current active modal component
     * @since 23.0
     */
    public Component getActiveModalComponent() {
        if (modalityStack == null) {
            return null;
        }
        return modalityStack.stream()
                .filter(entry -> entry.mode() == ModalityMode.STRICT)
                .map(ModalityEntry::component).findFirst().orElse(null);
    }

    /**
     * Makes an existing child component modal. This will make the UI and the
     * other components inside it inert - they will not react to any user
     * interaction until the modal component is removed.
     * <p>
     * In case there was an existing modal component in the UI already, that is
     * made inert until the given new component is removed. The UI is no longer
     * inert after all modal components have been removed from it. Inert state
     * is updated automatically when a component is removed from the UI, no need
     * to call anything. Moving an inert component will remove inert status.
     *
     * @param child
     *            the child component to toggle modal
     * @see #setChildModal(Component, ModalityMode)
     * @since 23.0
     */
    public void setChildModal(Component child) {
        setModality(child, ModalityMode.STRICT);
    }

    /**
     * Changes the modality of an existing child component by modality mode.
     * Differently from {@link #setChildModal(Component)}, which always makes
     * the component strictly modal, this also supports
     * {@link ModalityMode#VISUAL}: the UI and the other components inside it
     * are not made inert, so they still react to client side requests, but the
     * component is tracked as a component with modality, since it covers the UI
     * with a modality curtain on the client side. {@link ModalityMode#MODELESS}
     * is the same as {@link #setChildModeless(Component)}.
     * <p>
     * Tracking is removed automatically when the component is removed from the
     * UI, no need to call anything.
     *
     * @param child
     *            the child component to change modality for
     * @param mode
     *            the modality mode, not {@code null}
     * @since 25.3.5
     */
    public void setChildModal(Component child, ModalityMode mode) {
        setModality(child, Objects.requireNonNull(mode));
    }

    /**
     * Sets the given child modeless. The inert state of the UI and other child
     * components is updated. This method is called automatically when a modal
     * child component is removed from the UI.
     *
     * @param child
     *            the child component to make modeless
     * @since 23.0
     */
    public void setChildModeless(Component child) {
        setModality(child, ModalityMode.MODELESS);
    }

    private void setModality(Component child, ModalityMode mode) {
        Component previousActiveModal = getActiveModalComponent();

        ModalityEntry previousEntry = null;
        if (modalityStack != null) {
            previousEntry = modalityStack.stream()
                    .filter(entry -> entry.component() == child).findFirst()
                    .orElse(null);
            modalityStack.remove(previousEntry);
        }
        if (mode != ModalityMode.MODELESS) {
            if (modalityStack == null) {
                modalityStack = new ArrayDeque<>();
            }
            /*
             * Handle removal automatically on element level always due to
             * possible component.getElement().removeFromParent() usage. The
             * listener is registered only once, so that repeatedly changing the
             * modality of a component does not pile up detach listeners.
             */
            Registration detachRegistration = previousEntry != null
                    ? previousEntry.detachRegistration()
                    : child.getElement().addDetachListener(
                            event -> setChildModeless(child));
            modalityStack
                    .push(new ModalityEntry(child, mode, detachRegistration));
        } else if (previousEntry != null) {
            previousEntry.detachRegistration().remove();
        }

        updateInert(previousActiveModal, getActiveModalComponent());
    }

    private void updateInert(Component previousActiveModal,
            Component activeModal) {
        if (previousActiveModal == activeModal) {
            return;
        }
        if (previousActiveModal != null) {
            ElementUtil.setIgnoreParentInert(previousActiveModal.getElement(),
                    false);
        }
        if (activeModal != null) {
            ElementUtil.setIgnoreParentInert(activeModal.getElement(), true);
        }
        if ((previousActiveModal == null) != (activeModal == null)) {
            ElementUtil.setInert(ui.getElement(), activeModal != null);
        }
    }

    private record ModalityEntry(Component component, ModalityMode mode,
            Registration detachRegistration) implements Serializable {
    }

    private void removeChildrenContentFromRouterLayout(
            final RouterLayout targetRouterLayout,
            final Map<RouterLayout, HasElement> oldChildren) {
        HasElement oldContent = oldChildren.get(targetRouterLayout);
        RouterLayout removeFrom = targetRouterLayout;
        // Recursively remove content of the all nested router
        // layouts of the given old content to be detached. This
        // is needed to let Dependency Injection frameworks to
        // re-create managed components with no
        // duplicates/leftovers.
        while (oldContent != null) {
            removeFrom.removeRouterLayoutContent(oldContent);
            if (oldContent instanceof RouterLayout) {
                removeFrom = (RouterLayout) oldContent;
            }
            oldContent = oldChildren.get(oldContent);
        }
    }

    public String getContainerTag() {
        return "flow-container-" + getFullAppId().toLowerCase(Locale.ENGLISH);

    }

    /**
     * Returns the Deployment Configuration for the application
     *
     * @return The Deployment Configuration
     * @since 24.8
     */
    public DeploymentConfiguration getDeploymentConfiguration() {
        return getSession().getService().getDeploymentConfiguration();
    }

    /**
     * Create flow reference for the client outlet element if not already
     * generated.
     * 
     * @since 25.1
     */
    public void createWrapperElement() {
        if (this.wrapperElement == null) {
            this.wrapperElement = new Element(getContainerTag());
            getUI().wrapperElement = this.wrapperElement;
        }
    }

    /**
     * Get outlet element reference wrapper if set.
     *
     * @return wrapperElement if set else {@code null}
     * @since 25.1
     */
    public Element getWrapperElement() {
        return wrapperElement;
    }

    /**
     * Registers an upload or download request that is currently being served
     * for this UI.
     * <p>
     * A UI that has active transfers is not detached from its session even if
     * it is closed, so that listeners and callbacks bound to this UI are still
     * effective while a transfer is ongoing. The returned registration must
     * therefore be removed when the request has been served, so that a closed
     * UI is eventually detached.
     *
     * @param transfer
     *            the transfer to register, not {@code null}
     * @return a registration for removing the transfer
     * @since 25.4
     */
    public Registration registerActiveTransfer(ActiveTransfer transfer) {
        return Registration.addAndRemove(activeTransfers, transfer);
    }

    /**
     * Checks whether there are upload or download requests currently being
     * served for this UI.
     *
     * @return {@code true} if there is at least one active transfer,
     *         {@code false} otherwise
     * @since 25.4
     */
    public boolean hasActiveTransfers() {
        return !activeTransfers.isEmpty();
    }

    /**
     * Terminates the upload and download requests that are currently being
     * served for this UI, since the session they belong to is no longer valid.
     * <p>
     * The reason for the invalidation is not known here, so a session that has
     * merely timed out is treated in the same way as one that has been
     * invalidated for a security critical reason such as a password reset.
     * 
     * @since 25.4
     */
    public void terminateActiveTransfers() {
        /*
         * Terminating every transfer before logging about any of them, so that
         * a failure while describing one cannot leave the rest running.
         */
        List<ActiveTransfer> terminated = List.copyOf(activeTransfers);
        terminated.forEach(ActiveTransfer::terminate);

        terminated.forEach(transfer -> getLogger().warn(
                "Terminating an ongoing transfer for UI {} because the session has been invalidated: {}",
                ui.getUIId(), transfer.getDescription()));
    }

    /**
     * How the title of the page is set, as a JavaScript definition for
     * {@link Page#executeJs(Class)}.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     * 
     * @since 25.4
     */
    @JsDefinition
    public interface TitleJs extends JsInvokers {

        /**
         * What setting the title does, shared by the plain call and the one
         * that waits for the navigation. The indentation ends up inside the
         * body of the function the bundle carries, where JavaScript ignores it.
         */
        String SET_TITLE = """
                    document.title = $0;
                    if(window?.Vaadin?.documentTitleSignal) {
                        window.Vaadin.documentTitleSignal.value = $0;
                    }
                """;

        /**
         * Sets the title of the page.
         *
         * @param title
         *            the title to set
         * @return the pending result, which is what cancels the update when a
         *         later one replaces it
         */
        @JsExpression(SET_TITLE)
        PendingJavaScriptResult setTitle(String title);

        /**
         * Sets the title of the page once the client side router has finished
         * navigating, so that the title of the page it navigated away from is
         * not the one that sticks.
         *
         * @param title
         *            the title to set
         * @return the pending result, which is what cancels the update when a
         *         later one replaces it
         */
        @JsExpression("if(window.Vaadin.Flow.navigation) { window.addEventListener('vaadin-navigated', function(event) {"
                + SET_TITLE + "}, {once:true}); }  else { " + SET_TITLE + " }")
        PendingJavaScriptResult setTitleAfterNavigation(String title);
    }

    /**
     * How the chunk of a component is loaded, as a JavaScript definition for
     * {@link JsSnippets#of(Class)}, so that loading it compiles nothing in the
     * browser.
     * <p>
     * For internal use only. May be renamed or removed in a future release.
     * 
     * @since 25.4
     */
    @JsDefinition
    public interface ChunkJs extends JsSnippets {

        /**
         * Declares the function that loads a chunk, for
         * {@link Page#addDynamicImport(JsFunction)}.
         *
         * @param chunkId
         *            the id of the chunk to load
         * @return the function, which returns the promise of the chunk
         */
        @JsExpression("return window.Vaadin.Flow.loadOnDemand($0);")
        JsFunction loadChunk(String chunkId);
    }
}
