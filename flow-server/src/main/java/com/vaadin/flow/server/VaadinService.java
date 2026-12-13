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

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Serializable;
import java.lang.Thread.Builder.OfVirtual;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EventObject;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.stream.StreamSupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.di.DefaultInstantiator;
import com.vaadin.flow.di.Instantiator;
import com.vaadin.flow.di.InstantiatorFactory;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.function.SerializableBiConsumer;
import com.vaadin.flow.i18n.I18NProvider;
import com.vaadin.flow.i18n.TranslationFileRequestHandler;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.LocaleUtil;
import com.vaadin.flow.internal.SessionLockScope;
import com.vaadin.flow.router.Router;
import com.vaadin.flow.router.internal.AbstractNavigationStateRenderer;
import com.vaadin.flow.router.internal.RouteUtil;
import com.vaadin.flow.server.HandlerHelper.RequestType;
import com.vaadin.flow.server.communication.AbstractRpcInvocationEvent;
import com.vaadin.flow.server.communication.AtmospherePushConnection;
import com.vaadin.flow.server.communication.HeartbeatHandler;
import com.vaadin.flow.server.communication.IndexHtmlRequestListener;
import com.vaadin.flow.server.communication.IndexHtmlResponse;
import com.vaadin.flow.server.communication.JavaScriptBootstrapHandler;
import com.vaadin.flow.server.communication.PwaHandler;
import com.vaadin.flow.server.communication.RpcInvocationEndedEvent;
import com.vaadin.flow.server.communication.RpcInvocationEvent;
import com.vaadin.flow.server.communication.RpcInvocationFailedEvent;
import com.vaadin.flow.server.communication.RpcInvocationListener;
import com.vaadin.flow.server.communication.RpcInvocationStartedEvent;
import com.vaadin.flow.server.communication.SessionRequestHandler;
import com.vaadin.flow.server.communication.StreamRequestHandler;
import com.vaadin.flow.server.communication.UidlRequestHandler;
import com.vaadin.flow.server.communication.WebComponentBootstrapHandler;
import com.vaadin.flow.server.communication.WebComponentProvider;
import com.vaadin.flow.server.dau.DAUCustomizer;
import com.vaadin.flow.server.dau.DAUUtils;
import com.vaadin.flow.server.dau.DAUVaadinRequestInterceptor;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.shared.communication.PushMode;
import com.vaadin.flow.signals.SignalEnvironment;
import com.vaadin.flow.signals.impl.Transaction;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * An abstraction of the underlying technology, e.g. servlets, for handling
 * browser requests.
 *
 * @author Vaadin Ltd
 * @since 1.0.
 */
public abstract class VaadinService implements Serializable {

    private static final String SEPARATOR = "\n=================================================================";

    public static final String INVALID_ATMOSPHERE_VERSION_WARNING = SEPARATOR
            + "\nVaadin depends on Atmosphere {} but version {} was found.\n"
            + "This might cause compatibility problems if push is used."
            + SEPARATOR;

    public static final String ATMOSPHERE_MISSING_ERROR = SEPARATOR
            + "\nAtmosphere could not be loaded. When using push with Vaadin, the\n"
            + "Atmosphere framework must be present on the classpath.\n"
            + "If using a dependency management system, please add a dependency\n"
            + "to vaadin-push.\n"
            + "If managing dependencies manually, please make sure Atmosphere\n"
            + Constants.REQUIRED_ATMOSPHERE_RUNTIME_VERSION
            + " is included on the classpath.\n" + "Will fall back to using "
            + PushMode.class.getSimpleName() + "." + PushMode.DISABLED.name()
            + "." + SEPARATOR;

    /**
     * Attribute name for telling
     * {@link VaadinSession#valueUnbound(jakarta.servlet.http.HttpSessionBindingEvent)}
     * that it should not close a {@link VaadinSession} even though it gets
     * unbound. If a {@code VaadinSession} has an attribute with this name and
     * the attribute value is {@link Boolean#TRUE}, that session will not be
     * closed when it is unbound from the underlying session.
     */
    // Use the old name.reinitializing value for backwards compatibility
    static final String PRESERVE_UNBOUND_SESSION_ATTRIBUTE = VaadinService.class
            .getName() + ".reinitializing";

    private static final String REQUEST_START_TIME_ATTRIBUTE = "requestStartTime";

    private static final String REQUEST_HANDLER_ATTRIBUTE = VaadinService.class
            .getName() + ".requestHandler";

    private static final String SESSIONLESS_REQUEST_HANDLER_ATTRIBUTE = VaadinService.class
            .getName() + ".sessionlessRequestHandler";

    private static final String REQUEST_FAILURE_ATTRIBUTE = VaadinService.class
            .getName() + ".requestFailure";

    /**
     * Should never be used directly, always use
     * {@link #getDeploymentConfiguration()}.
     */
    private final DeploymentConfiguration deploymentConfiguration;

    /*
     * All listeners registered on the service live in this bus. It can't be an
     * EventRouter since that one isn't thread safe; one option would be to use
     * an EventRouter instance guarded with a lock, but then we would needlessly
     * hold a "global" lock while invoking potentially slow listener
     * implementations.
     */
    private final VaadinServiceEventBus eventBus = new VaadinServiceEventBus(
            this);

    private SystemMessagesProvider systemMessagesProvider = DefaultSystemMessagesProvider
            .get();

    private ClassLoader classLoader;

    private Iterable<RequestHandler> requestHandlers;

    private Collection<SessionlessRequestHandler> sessionlessRequestHandlers;

    private transient Iterable<IndexHtmlRequestListener> indexHtmlRequestListeners;

    private Iterable<DependencyFilter> dependencyFilters;

    private boolean atmosphereAvailable = checkAtmosphereSupport();

    private BootstrapInitialPredicate bootstrapInitialPredicate;
    private BootstrapUrlPredicate bootstrapUrlPredicate;

    /**
     * Keeps track of whether a warning about missing push support has already
     * been logged. This is used to avoid spamming the log with the same message
     * every time a new UI is bootstrapped.
     */
    private boolean pushWarningEmitted = false;

    /**
     * Set to true when {@link #init()} has been run.
     * <p>
     * Volatile because it is written by the thread that starts the application,
     * but read by threads serving connections that can be established before
     * the application has been started, such as push connections.
     */
    private volatile boolean initialized = false;

    /**
     * Completed when {@link #init()} has finished, normally when it succeeded
     * and exceptionally when it failed, so that connections arriving while the
     * service is starting can be handled once it is ready instead of being
     * rejected.
     * <p>
     * Transient because it cannot be serialized, and not restored when reading
     * a service back, as a service is not meant to be serialized in the first
     * place.
     */
    private final transient CompletableFuture<Void> initCompleted = new CompletableFuture<>();

    /**
     * How long the actions registered for when initialization has finished wait
     * before the first of them runs. Short enough not to be noticed by a client
     * that has already been waiting for the service to start, long enough to
     * give the work a deployment does after initializing the service a head
     * start.
     * <p>
     * A head start only: the delay is not synchronized with that work, which
     * can take longer than this on a loaded machine.
     */
    private static final long INIT_NOTIFICATION_DELAY_MS = 50;

    /**
     * The sessions that have served a request through this service and have not
     * been destroyed, so that their UIs, and then the sessions, can be closed
     * when no request comes anymore. Weak, so that a session the container has
     * dropped or swapped out to disk can still be garbage collected. Only
     * filled when
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosed()} is not
     * {@link SessionCloseTrigger#NEVER}.
     * <p>
     * <b>Security:</b> this collection reaches state of other users' sessions.
     * It must stay private: never expose it through API, events or logging.
     * Otherwise code running for one session could reach all others. The
     * servlet specification removed {@code HttpSessionContext} for this reason.
     * <p>
     * Transient for the same reason as {@link #initCompleted}.
     */
    private final transient Set<VaadinSession> sessionsServed = Collections
            .synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    /**
     * The UIs that the cleanup closed because {@link #isUIActive(UI)}
     * considered them inactive, normally for missed heartbeats. UIs closed by
     * the application or by the browser's close notice are not in it. With
     * {@link SessionCloseTrigger#HEARTBEAT_TIMEOUT}, only a session whose UIs
     * all ended this way is closed. It is only filled with that trigger. Weak,
     * as a closed UI is soon removed from its session.
     * <p>
     * <b>Security:</b> this collection reaches state of other users' sessions.
     * It must stay private: never expose it through API, events or logging.
     * Otherwise code running for one session could reach all others. The
     * servlet specification removed {@code HttpSessionContext} for this reason.
     */
    private final transient Set<UI> uisClosedAsInactive = Collections
            .synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    /**
     * The sessions to close once their delay has passed without a new UI, with
     * the one check that is due to close each. A check acts only while its
     * entry is still the one in this map, so a check left over from before a
     * new UI appeared does nothing. Entries are only added with the session
     * locked.
     * <p>
     * <b>Security:</b> this collection reaches state of other users' sessions.
     * It must stay private: never expose it through API, events or logging.
     * Otherwise code running for one session could reach all others. The
     * servlet specification removed {@code HttpSessionContext} for this reason.
     */
    private final transient Map<VaadinSession, PendingSessionClose> pendingSessionCloses = Collections
            .synchronizedMap(new WeakHashMap<>());

    /**
     * A scheduled check for closing a session. A request without a UI that
     * comes before it is due makes it wait once more instead of closing the
     * session.
     */
    private static final class PendingSessionClose implements Serializable {
        private volatile boolean restarted;
        private volatile long scheduledAt = System.currentTimeMillis();
    }

    private volatile boolean destroyed;

    private Router router;

    private Instantiator instantiator;

    private Executor executor;

    private boolean defaultExecutorInUse;

    private VaadinContext vaadinContext;

    private Iterable<VaadinRequestInterceptor> vaadinRequestInterceptors;

    /**
     * Creates a new vaadin service based on a deployment configuration.
     *
     * @param deploymentConfiguration
     *            the deployment configuration for the service
     */
    public VaadinService(DeploymentConfiguration deploymentConfiguration) {
        this.deploymentConfiguration = deploymentConfiguration;
    }

    /**
     * Creates a service. This method is for use by dependency injection
     * frameworks etc. and must be followed by a call to
     * {@link #setClassLoader(ClassLoader)} or {@link #setDefaultClassLoader()}
     * before use. Furthermore {@link #getDeploymentConfiguration()} and
     * {@link #getContext()} should be overridden (or otherwise intercepted) not
     * to return <code>null</code>.
     */
    protected VaadinService() {
        deploymentConfiguration = null;
        vaadinContext = null;
    }

    /**
     * Initializes this service. The service should be initialized before it is
     * used.
     *
     * @throws ServiceException
     *             if a problem occurs when creating the service
     */
    public void init() throws ServiceException {
        try {
            doInit();
        } catch (Throwable e) {
            // Reported also on failure, so that connections waiting for the
            // service to become ready are not left hanging
            initCompleted.completeExceptionally(e);
            throw e;
        }
        initCompleted.complete(null);
    }

    private void doInit() throws ServiceException {
        JacksonUtils.checkJacksonCompatibility();
        doSetClassLoader();
        instantiator = createInstantiator();

        // init the router now so that registry will be available for
        // modifications
        router = new Router(getRouteRegistry());

        List<RequestHandler> handlers = createRequestHandlers();
        List<SessionlessRequestHandler> sessionlessHandlers = new ArrayList<>(
                createSessionlessRequestHandlers());

        // If the user has already provided interceptors we will add them to the
        // list
        // and append ones from the ServiceInitEvent
        List<VaadinRequestInterceptor> requestInterceptors = createVaadinRequestInterceptors();

        ServiceInitEvent event = new ServiceInitEvent(this);

        VaadinRequestInterceptor dauInterceptorWrapper;
        if (DAUUtils.isDauEnabled(this)) {
            getLogger().info("Daily Active User tracking enabled");

            DAUCustomizer dauCustomizer;
            try {
                dauCustomizer = instantiator.getOrCreate(DAUCustomizer.class);
                getContext().setAttribute(DAUCustomizer.class, dauCustomizer);
            } catch (Exception e) {
                getLogger().debug("DAUCustomizer not available");
                if (getLogger().isTraceEnabled()) {
                    getLogger().trace("Cannot get an instance of DAUCustomizer",
                            e);
                }
                dauCustomizer = null;
            }

            DAUVaadinRequestInterceptor dauInterceptor = new DAUVaadinRequestInterceptor(
                    getDeploymentConfiguration(), dauCustomizer);
            dauInterceptor.serviceInit(event);
            dauInterceptorWrapper = new VaadinSessionOnRequestStartInterceptorWrapper(
                    dauInterceptor);
        } else {
            dauInterceptorWrapper = null;
        }

        // allow service init listeners and DI to use thread local access to
        // e.g. application scoped route registry
        runWithServiceContext(() -> {
            instantiator.getServiceInitListeners()
                    .forEach(listener -> listener.serviceInit(event));

            this.executor = event.getExecutor()
                    .orElseGet(this::createDefaultExecutor);

            event.getAddedRequestHandlers().forEach(handlers::add);

            Collections.reverse(handlers);

            requestHandlers = Collections.unmodifiableCollection(handlers);

            sessionlessHandlers.addAll(
                    event.getAddedSessionlessRequestHandlers().toList());
            Collections.reverse(sessionlessHandlers);
            sessionlessRequestHandlers = Collections
                    .unmodifiableCollection(sessionlessHandlers);

            event.getAddedVaadinRequestInterceptor()
                    .forEach(requestInterceptors::add);
            // DAU interceptor should always run first
            if (dauInterceptorWrapper != null) {
                requestInterceptors.add(dauInterceptorWrapper);
            }
            Collections.reverse(requestInterceptors);

            vaadinRequestInterceptors = Collections
                    .unmodifiableCollection(requestInterceptors);

            dependencyFilters = Collections.unmodifiableCollection(instantiator
                    .getDependencyFilters(event.getAddedDependencyFilters())
                    .toList());
            indexHtmlRequestListeners = instantiator
                    .getIndexHtmlRequestListeners(
                            event.getAddedIndexHtmlRequestListeners())
                    .toList();
        });

        if (this.executor == null) {
            throw new ServiceException(
                    "Unable to create the default Executor for "
                            + getClass().getName()
                            + ". This is most likely a bug in a custom VaadinService implementation "
                            + "that overrides the createDefaultExecutor() method "
                            + "but returns a null Executor instance. "
                            + "As a workaround, you can register a "
                            + VaadinServiceInitListener.class.getSimpleName()
                            + " providing a custom Executor instance.");
        }

        initSignalsEnvironment();

        DeploymentConfiguration configuration = getDeploymentConfiguration();
        if (!configuration.isProductionMode()) {
            Logger logger = getLogger();
            logger.debug("The application has the following routes: ");
            getRouteRegistry().getRegisteredRoutes().stream()
                    .map(Object::toString).forEach(logger::debug);
            DevToolsToken.init(this);
        }
        UsageStatisticsCollector.collect(this);

        if (getDeploymentConfiguration().isProductionMode()) {
            // Postpone the check until dev-server is fully initialized and
            // client routes are computed.
            RouteUtil.checkForClientRouteCollisions(this,
                    getRouteRegistry().getRegisteredRoutes());
        }

        initialized = true;
        scheduleAbandonedUICleanup();
    }

    /**
     * Checks whether {@link #init()} has completed and this service is
     * therefore able to process requests.
     * <p>
     * Endpoints that can be reached before the servlet has been fully started,
     * such as the push endpoint registered during servlet context
     * initialization, can use this to handle incoming traffic gracefully
     * instead of failing.
     *
     * @return {@code true} if this service can process requests, {@code false}
     *         otherwise
     * @see #whenInitialized(Consumer)
     * @since 25.4
     */
    public boolean isInitialized() {
        return initialized;
    }

    /**
     * Runs the given action once {@link #init()} has finished, or as soon as
     * possible if it already has.
     * <p>
     * The action is given whether the service ended up being able to process
     * requests; when it was not, initialization failed and the service never
     * will be. Actions run shortly after initialization has finished, on the
     * service executor and independently of each other, with this service as
     * the current one. They do not run on the thread that was initializing, so
     * that a slow action does not hold up the application starting, unless no
     * executor could be given out. A failure in an action is logged and does
     * not affect the other actions.
     * <p>
     * This lets an endpoint that can be reached before the servlet has been
     * fully started, such as the push endpoint registered during servlet
     * context initialization, hold on to a request instead of rejecting it,
     * without tying up the thread that is serving the connection.
     * <p>
     * Actions should be short. They run on the executor that the application
     * uses for its own tasks, at the moment the application is starting, so a
     * slow action delays the requests the application is about to serve. If
     * there is a lot of work to do, start it from the action instead of doing
     * it there.
     * <p>
     * Actions run once {@link #init()} has completed, so everything it does,
     * including running the {@link VaadinServiceInitListener}s, has been done
     * by the time they do. A service that initializes further things of its own
     * after that, as the Spring one does when it registers its listener beans,
     * may still be finishing: actions get a short head start over that work
     * rather than waiting for it, so an action should only depend on this
     * service being ready.
     *
     * @param action
     *            the action to run, given whether the service was initialized
     *            successfully
     * @see #isInitialized()
     * @since 25.4
     */
    public void whenInitialized(Consumer<Boolean> action) {
        // handle() absorbs an initialization failure into the action itself, so
        // that the action still runs and can react to the service not being
        // usable. The delay gives the work a deployment does after initializing
        // the service, such as a Spring application registering its listener
        // beans, a head start, without waiting for it: init() completing is the
        // last point this class knows about.
        initCompleted.handle((ignored, initFailure) -> null).thenRunAsync(
                () -> runInitializedAction(action),
                CompletableFuture.delayedExecutor(INIT_NOTIFICATION_DELAY_MS,
                        TimeUnit.MILLISECONDS, this::runOnExecutor));
    }

    /**
     * Runs one action registered through {@link #whenInitialized(Consumer)},
     * keeping a failure in it to itself.
     *
     * @param action
     *            the action to run
     */
    private void runInitializedAction(Consumer<Boolean> action) {
        try {
            runWithServiceContext(() -> action.accept(initialized));
        } catch (Throwable e) {
            // Caught rather than let out, as it would otherwise only end up in
            // the future this action runs from, which nothing reads
            getLogger().error(
                    "Error running an action registered to run once the service has been initialized",
                    e);
        }
    }

    /**
     * Runs the given command on the service executor, so that the actions
     * registered for when initialization has finished do not run on the thread
     * that is still starting the application.
     *
     * @param command
     *            the command to run
     */
    private void runOnExecutor(Runnable command) {
        try {
            Executor executor = getExecutor();
            if (executor != null) {
                executor.execute(command);
                return;
            }
            // Initialization did not get as far as creating the executor
        } catch (RuntimeException e) {
            // The executor turning the command down, or a service that cannot
            // give one out at all, must not stop the action: the connections
            // waiting for the service would be left hanging
            getLogger().debug(
                    "Could not run an action registered to run once the service has been initialized on the service executor",
                    e);
        }
        // Not run here: this method is called from the thread shared by
        // everything that schedules a delayed task in this JVM, which must not
        // be held up by application code. A shared pool rather than a thread of
        // its own, as an initialization that failed leaves every held
        // connection to come through here.
        CompletableFuture.runAsync(command);
    }

    private void initSignalsEnvironment() {
        // Trigger check for multiple TaskExecutor candidates
        getExecutor();

        class VaadinServiceEnvironment extends SignalEnvironment
                implements Serializable {
            @Override
            public boolean isActive() {
                return VaadinService.getCurrent() == VaadinService.this;
            }

            private Executor createCurrentUiDispatcher() {
                UI owner = UI.getCurrent();
                if (owner == null) {
                    return getExecutor();
                }

                return task -> {
                    if (owner.getInternals().isCurrentAndLocked()) {
                        task.run();
                    } else {
                        try {
                            getExecutor().execute(() -> {
                                try {
                                    owner.access(task::run);
                                } catch (UIDetachedException e) {
                                    // UI got detached while we were
                                    // waiting to access it, ignore
                                }
                            });
                        } catch (Exception e) {
                            // submitted when executor is shut down, ignore
                        }
                    }
                };
            }

            @Override
            public Executor getResultNotifier() {
                return createCurrentUiDispatcher();
            }

            @Override
            public Executor getEffectDispatcher() {
                return getExecutor();
            }
        }

        Runnable unregister = SignalEnvironment
                .register(new VaadinServiceEnvironment());

        Transaction.setTransactionFallback(() -> {
            VaadinSession session = VaadinSession.getCurrent();
            if (session == null || session.getLockInstance() == null
                    || !session.hasLock()) {
                return null;
            }
            return session.getOrCreateSessionScopedTransaction();
        });

        addServiceDestroyListener(event -> {
            unregister.run();
            Transaction.setTransactionFallback(null);
        });
    }

    /**
     * Find a route registry to use for this service.
     *
     * @return the route registry to use, not <code>null</code>
     */
    protected abstract RouteRegistry getRouteRegistry();

    protected abstract PwaRegistry getPwaRegistry();

    /**
     * Returns relative context path for given request. Override this method in
     * subclasses.
     *
     * @param request
     *            Request.
     * @return Relative context root path for that request.
     * @since 2.0
     */
    public abstract String getContextRootRelativePath(VaadinRequest request);

    /**
     * Called during initialization to add the request handlers for the service.
     * Note that the returned list will be reversed so the last handler will be
     * called first. This enables overriding this method and using add on the
     * returned list to add a custom request handler which overrides any
     * predefined handler.
     *
     * @return The list of request handlers used by this service.
     * @throws ServiceException
     *             if a problem occurs when creating the request handlers
     */
    protected List<RequestHandler> createRequestHandlers()
            throws ServiceException {
        List<RequestHandler> handlers = new ArrayList<>();
        handlers.add(new JavaScriptBootstrapHandler());
        handlers.add(new SessionRequestHandler());
        handlers.add(new HeartbeatHandler());
        handlers.add(new UidlRequestHandler());
        handlers.add(new UnsupportedBrowserHandler());
        handlers.add(new StreamRequestHandler());
        handlers.add(new PwaHandler(() -> getPwaRegistry()));
        handlers.add(new WebComponentBootstrapHandler());

        return handlers;
    }

    /**
     * Called during initialization to add the sessionless request handlers for
     * the service. Note that the returned list will be reversed so the last
     * handler will be called first. This enables overriding this method and
     * using add on the returned list to add a custom sessionless request
     * handler which overrides any predefined handler.
     *
     * @return The list of sessionless request handlers used by this service.
     * @throws ServiceException
     *             if a problem occurs when creating the request handlers
     * @see SessionlessRequestHandler
     * @since 25.4
     */
    protected List<SessionlessRequestHandler> createSessionlessRequestHandlers()
            throws ServiceException {
        List<SessionlessRequestHandler> handlers = new ArrayList<>();
        handlers.add(new TranslationFileRequestHandler(
                getInstantiator().getI18NProvider(), getClassLoader()));
        handlers.add(new WebComponentProvider());
        return handlers;
    }

    /**
     * Called during initialization to add the request handlers for the service.
     * Note that the returned list will be reversed so the last interceptor will
     * be called first. This enables overriding this method and using add on the
     * returned list to add a custom request interceptors which overrides any
     * predefined handler.
     *
     * @return The list of request handlers used by this service.
     * @throws ServiceException
     *             if a problem occurs when creating the request interceptors
     * @since 24.3
     */
    protected List<VaadinRequestInterceptor> createVaadinRequestInterceptors()
            throws ServiceException {
        return new ArrayList<>();
    }

    /**
     * Creates an instantiator to use with this service.
     * <p>
     * A custom Vaadin service implementation can override this method to pick
     * an instantiator. The method {@link #loadInstantiators()} is used to find
     * a custom instantiator. If there is no one found then the default is used.
     * You may override this method or {@link #loadInstantiators()} in your
     * custom service.
     *
     * @return an instantiator to use, not <code>null</code>
     * @throws ServiceException
     *             if there are multiple applicable instantiators
     * @see #loadInstantiators()
     * @see Instantiator
     */
    protected Instantiator createInstantiator() throws ServiceException {
        return loadInstantiators()
                .orElseGet(() -> new DefaultInstantiator(this));
    }

    /**
     * Loads and initializes instantiators.
     * <p>
     * A custom Vaadin service implementation can override this method to pick
     * an instantiator in some other way instead of the default implementation
     * that uses {@link ServiceLoader}.
     * <p>
     * There may be only one applicable instantiator. Otherwise
     * {@link ServiceException} will be thrown.
     *
     * @return an optional instantator, or an empty optional if no instantiator
     *         found
     * @throws ServiceException
     *             if there are multiple applicable instantiators
     * @see #createInstantiator()
     * @see Instantiator
     */
    protected Optional<Instantiator> loadInstantiators()
            throws ServiceException {
        Lookup lookup = getContext().getAttribute(Lookup.class);
        List<Instantiator> instantiators = null;
        if (lookup != null) {
            // lookup may be null in tests
            Collection<InstantiatorFactory> factories = lookup
                    .lookupAll(InstantiatorFactory.class);
            instantiators = new ArrayList<>(factories.size());
            for (InstantiatorFactory factory : factories) {
                Instantiator instantiator = factory.createInstantitor(this);
                // if the existing instantiator is converted to new API then
                // let's respect its deprecated method
                if (instantiator != null) {
                    instantiators.add(instantiator);
                }
            }
        }

        if (instantiators == null) {
            instantiators = new ArrayList<>();
        }

        // the code to support previous way of loading instantiators
        StreamSupport
                .stream(ServiceLoader.load(Instantiator.class, getClassLoader())
                        .spliterator(), false)
                .forEach(instantiators::add);
        if (instantiators.size() > 1) {
            throw new ServiceException(
                    "Cannot init VaadinService because there are multiple eligible instantiator implementations: "
                            + instantiators);
        }
        return instantiators.stream().findFirst();
    }

    /**
     * Gets the instantiator used by this service.
     *
     * @return the used instantiator, or <code>null</code> if this service has
     *         not yet been initialized
     * @see #createInstantiator()
     * @see Instantiator
     */
    public Instantiator getInstantiator() {
        return instantiator;
    }

    /**
     * Creates a default executor instance to use with this service. This
     * default implementation creates a virtual tread executor.
     * <p>
     * A custom {@link VaadinService} implementation can override this method to
     * provide its own ad-hoc executor tailored to specific environments like
     * CDI or Spring.
     * <p>
     * Implementors should never return {@literal null}; if an executor instance
     * cannot be provided, the method should call
     * {@code super.createDefaultExecutor()}.
     * <p>
     * The application can provide a more appropriate executor implementation
     * through a {@link VaadinServiceInitListener} and calling
     * {@link ServiceInitEvent#setExecutor(Executor)}.
     *
     * @return a default executor instance to use, never {@literal null}.
     * @see VaadinServiceInitListener
     * @see ServiceInitEvent#setExecutor(Executor)
     * @since 24.8
     */
    protected Executor createDefaultExecutor() {
        this.defaultExecutorInUse = true;
        ThreadFactory namedVirtualThreadFactory = defaultExecutorFactory()
                .factory();
        return Executors.newThreadPerTaskExecutor(namedVirtualThreadFactory);
    }

    /*
     * Package private to allow overriding with an uncaught exception handler in
     * tests
     */
    OfVirtual defaultExecutorFactory() {
        return Thread.ofVirtual().name("VaadinTaskExecutor-thread-", 1);
    }

    /**
     * Gets the executor instance used by Vaadin for managing concurrent tasks.
     * <p>
     * By default, a thread pool executor with a custom with core pool size of
     * 8, an unbounded maximum pool size, and a keep-alive time of 60 seconds
     * for idle threads is provided. The thread pool grows dynamically as
     * required, and idle core threads are allowed to time out.
     * <p>
     * {@link VaadinService} implementations for specific environments like CDI
     * or Spring might provide their own ad-hoc Executors tailored to those
     * environments.
     * <p>
     * A custom executor can be configured by registering a
     * {@link VaadinServiceInitListener} and providing the executor instance to
     * the {@link ServiceInitEvent}.
     * <p>
     * A Vaadin application can also benefit from this executor to submit
     * asynchronous tasks.
     *
     * @return the Executor instance, never {@literal null}.
     * @see VaadinServiceInitListener
     * @see ServiceInitEvent#setExecutor(Executor)
     * @since 24.8
     */
    public Executor getExecutor() {
        return executor;
    }

    /**
     * Creates and configures a default instance of {@link ObjectMapper}. The
     * configured {@link ObjectMapper} handle serialization and deserialization
     * of Java time API objects.
     *
     * @return the configured {@link ObjectMapper} instance
     * @since 24.8
     */
    protected ObjectMapper createDefaultObjectMapper() {
        return JacksonUtils.getMapper();
    }

    /**
     * Gets the class loader to use for loading classes loaded by name, e.g.
     * custom UI classes. This is by default the class loader that was used to
     * load the Servlet class to which this service belongs.
     *
     * @return the class loader to use, or <code>null</code>
     * @see #setClassLoader(ClassLoader)
     */
    public ClassLoader getClassLoader() {
        return classLoader;
    }

    /**
     * Sets the class loader to use for loading classes loaded by name, e.g.
     * custom UI classes. Invokers of this method should be careful to not break
     * any existing class loader hierarchy, e.g. by ensuring that a class loader
     * set for this service delegates to the previously set class loader if the
     * class is not found.
     *
     * @param classLoader
     *            the new class loader to set, not <code>null</code>.
     * @see #getClassLoader()
     */
    public void setClassLoader(ClassLoader classLoader) {
        if (classLoader == null) {
            throw new IllegalArgumentException(
                    "Can not set class loader to null");
        }
        this.classLoader = classLoader;
    }

    /**
     * Returns the MIME type of the specified file, or null if the MIME type is
     * not known. The MIME type is determined by the configuration of the
     * container, and may be specified in a deployment descriptor. Common MIME
     * types are "text/html" and "image/gif".
     *
     * @param resourceName
     *            a String specifying the name of a file
     * @return a String specifying the file's MIME type
     * @see jakarta.servlet.ServletContext#getMimeType(String)
     */
    public abstract String getMimeType(String resourceName);

    /**
     * Gets the deployment configuration. Should be overridden (or otherwise
     * intercepted) if the no-arg constructor is used in order to prevent NPEs.
     *
     * @return the deployment configuration
     */
    public DeploymentConfiguration getDeploymentConfiguration() {
        return deploymentConfiguration;
    }

    /**
     * Sets the system messages provider to use for getting system messages to
     * display to users of this service.
     *
     * @param systemMessagesProvider
     *            the system messages provider; <code>null</code> is not
     *            allowed.
     * @see #getSystemMessagesProvider()
     */
    public void setSystemMessagesProvider(
            SystemMessagesProvider systemMessagesProvider) {
        if (systemMessagesProvider == null) {
            throw new IllegalArgumentException(
                    "SystemMessagesProvider can not be null.");
        }
        this.systemMessagesProvider = systemMessagesProvider;
    }

    /**
     * Gets the system messages provider currently defined for this service.
     * <p>
     * By default, the {@link DefaultSystemMessagesProvider} which always
     * provides the built-in default {@link SystemMessages} is used.
     *
     * @return the system messages provider; not <code>null</code>
     * @see #setSystemMessagesProvider(SystemMessagesProvider)
     * @see SystemMessagesProvider
     * @see SystemMessages
     */
    public SystemMessagesProvider getSystemMessagesProvider() {
        return systemMessagesProvider;
    }

    /**
     * Gets the system message to use for a specific locale. This method may
     * also be implemented to use information from current instances of various
     * objects, which means that this method might return different values for
     * the same locale under different circumstances.
     *
     * @param locale
     *            the desired locale for the system messages
     * @param request
     *            the request being processed
     * @return the system messages to use
     */
    public SystemMessages getSystemMessages(Locale locale,
            VaadinRequest request) {
        SystemMessagesInfo systemMessagesInfo = new SystemMessagesInfo(locale,
                request, this);
        return getSystemMessagesProvider()
                .getSystemMessages(systemMessagesInfo);
    }

    /**
     * Adds a listener that gets notified when a new Vaadin service session is
     * initialized for this service.
     * <p>
     * Because of the way different service instances share the same session,
     * the listener is not necessarily notified immediately when the session is
     * created but only when the first request for that session is handled by
     * this service.
     *
     * @param listener
     *            the Vaadin service session initialization listener
     * @return a handle that can be used for removing the listener
     * @see SessionInitListener
     */
    public Registration addSessionInitListener(SessionInitListener listener) {
        return eventBus.addListener(SessionInitEvent.class, event -> {
            try {
                listener.sessionInit(event);
            } catch (ServiceException e) {
                // A bus listener cannot declare the checked exception that
                // sessionInit does, so it is caught and handed to the session
                // error handler here instead
                event.getSession().getErrorHandler().error(new ErrorEvent(e));
            }
        });
    }

    /**
     * Gets the event bus of this service, through which events can be fired to
     * the listeners registered on the service.
     * <p>
     * Anything that wants to notify service-level listeners can define its own
     * event type and fire it through the bus, without the service needing a
     * dedicated {@code fireXyz} method for it:
     *
     * <pre>
     * service.getEventBus().addListener(MyEvent.class, event -&gt; doSomething());
     * service.getEventBus().fireEvent(new MyEvent(service));
     * </pre>
     *
     * @return the event bus of this service, not {@code null}
     * @since 25.3
     */
    public VaadinServiceEventBus getEventBus() {
        return eventBus;
    }

    /**
     * Adds a listener that gets notified when a new UI has been initialized.
     *
     * @param listener
     *            the UI initialization listener
     * @return a handle that can be used for removing the listener
     * @see UIInitListener
     */
    public Registration addUIInitListener(UIInitListener listener) {
        return eventBus.addListener(UIInitEvent.class, listener::uiInit);
    }

    /**
     * Adds a listener that gets notified around the handling of individual
     * client-to-server RPC invocations, enabling per-invocation observation
     * (for example to emit a tracing span per DOM event or
     * {@code @ClientCallable} call).
     * <p>
     * Register typically from a {@link VaadinServiceInitListener}; see
     * {@link RpcInvocationListener} for the callback contract.
     *
     * @param listener
     *            the RPC invocation listener
     * @return a handle that can be used for removing the listener
     * @see RpcInvocationListener
     * @since 25.2
     * @deprecated add listeners for {@link RpcInvocationStartedEvent},
     *             {@link RpcInvocationFailedEvent} and
     *             {@link RpcInvocationEndedEvent} through
     *             {@link #getEventBus()} instead
     */
    @Deprecated(since = "25.3", forRemoval = true)
    public Registration addRpcInvocationListener(
            RpcInvocationListener listener) {
        return Registration.combine(
                eventBus.addListener(RpcInvocationStartedEvent.class,
                        event -> listener
                                .invocationStarted(rpcInvocationEvent(event))),
                eventBus.addListener(RpcInvocationFailedEvent.class,
                        event -> listener.invocationFailed(
                                rpcInvocationEvent(event), event.getError())),
                eventBus.addListener(RpcInvocationEndedEvent.class,
                        event -> listener
                                .invocationEnded(rpcInvocationEvent(event))));
    }

    @SuppressWarnings("removal")
    private static RpcInvocationEvent rpcInvocationEvent(
            AbstractRpcInvocationEvent event) {
        return new RpcInvocationEvent(event.getUI(), event.getType(),
                event.getNodeId(), event.getName());
    }

    /**
     * Creates an error handler that routes exceptions thrown by listeners to
     * the error handler of the given session.
     * <p>
     * For now, the session error handler is used; in the future, there could be
     * an API for using some other handler for session init and destroy
     * listeners.
     */
    private static SerializableBiConsumer<EventObject, Exception> sessionErrorHandler(
            VaadinSession session) {
        return (event, error) -> session.getErrorHandler()
                .error(new ErrorEvent(error));
    }

    /**
     * Adds a listener that gets notified when a session lock for this service
     * is acquired and released, enabling observation of session-lock contention
     * (for example to publish lock wait and hold-time metrics).
     * <p>
     * Register typically from a {@link VaadinServiceInitListener}. Listeners
     * are notified for the outermost lock acquisition only; see
     * {@link SessionLockListener} for the callback contract.
     *
     * @param listener
     *            the session lock listener
     * @return a handle that can be used for removing the listener
     * @see SessionLockListener
     * @since 25.2
     * @deprecated add listeners for {@link SessionLockRequestedEvent},
     *             {@link SessionLockAcquiredEvent} and
     *             {@link SessionLockReleasedEvent} through
     *             {@link #getEventBus()} instead
     */
    @Deprecated(since = "25.3", forRemoval = true)
    public Registration addSessionLockListener(SessionLockListener listener) {
        return Registration.combine(
                eventBus.addListener(SessionLockRequestedEvent.class,
                        event -> listener.lockRequested(
                                new SessionLockEvent(event.getService()))),
                eventBus.addListener(SessionLockAcquiredEvent.class,
                        event -> listener.lockAcquired(
                                new SessionLockEvent(event.getService()))),
                eventBus.addListener(SessionLockReleasedEvent.class,
                        event -> listener.lockReleased(
                                new SessionLockEvent(event.getService()))));
    }

    /**
     * Adds a listener that gets notified when a Vaadin service session that has
     * been initialized for this service is destroyed.
     *
     * <p>
     * The session being destroyed is locked and its UIs have been removed when
     * the listeners are called.
     *
     * <p>
     * This method delivers notifications for all associated sessions. To be
     * notified for only one specific session, use
     * {@link VaadinSession#addSessionDestroyListener}.
     *
     * @param listener
     *            the vaadin service session destroy listener
     * @return a handle that can be used for removing the listener
     * @see #addSessionInitListener(SessionInitListener)
     * @see VaadinSession#addSessionDestroyListener
     */
    public Registration addSessionDestroyListener(
            SessionDestroyListener listener) {
        return eventBus.addListener(SessionDestroyEvent.class,
                listener::sessionDestroy);
    }

    /**
     * Fires the
     * {@link IndexHtmlRequestListener#modifyIndexHtmlResponse(IndexHtmlResponse)}
     * event to all registered {@link IndexHtmlRequestListener}. This is called
     * internally when the Index HTML response is created, so listeners can
     * intercept the creation and change the result HTML.
     *
     * @param response
     *            The object containing all relevant info needed by listeners to
     *            change the Index HTML response.
     * @since 3.0
     */
    public void modifyIndexHtmlResponse(IndexHtmlResponse response) {
        indexHtmlRequestListeners.forEach(
                listener -> listener.modifyIndexHtmlResponse(response));
    }

    /**
     * Handles destruction of the given session. Internally ensures proper
     * locking is done.
     *
     * @param vaadinSession
     *            The session to destroy
     */
    public void fireSessionDestroy(VaadinSession vaadinSession) {
        final VaadinSession session = vaadinSession;
        sessionsServed.remove(session);
        pendingSessionCloses.remove(session);
        session.access(() -> {
            if (session.getState() == VaadinSessionState.CLOSED) {
                return;
            }
            if (session.getState() == VaadinSessionState.OPEN) {
                closeSession(session);
            }
            List<UI> uis = new ArrayList<>(session.getUIs());
            for (final UI ui : uis) {
                try {
                    ui.getInternals().terminateActiveTransfers();
                    ui.accessSynchronously(() -> {
                        /*
                         * close() called here for consistency so that it is
                         * always called before a UI is removed. UI.isClosing()
                         * is thus always true in UI.detach() and associated
                         * detach listeners.
                         */
                        if (!ui.isClosing()) {
                            ui.close();
                        }
                        session.removeUI(ui);
                    });
                } catch (Exception e) {
                    session.getErrorHandler().error(new ErrorEvent(e));
                }
            }
            SessionDestroyEvent event = new SessionDestroyEvent(
                    VaadinService.this, session);
            // Listeners registered on the session are notified before the ones
            // registered on the service
            session.destroyListeners.forEach(listener -> {
                try {
                    listener.sessionDestroy(event);
                } catch (Exception e) {
                    session.getErrorHandler().error(new ErrorEvent(e));
                }
            });
            eventBus.fireEvent(event, sessionErrorHandler(session));

            session.setState(VaadinSessionState.CLOSED);
        });
    }

    /**
     * Attempts to find a Vaadin service session associated with this request.
     * <p>
     * Handles locking of the session internally to avoid creation of duplicate
     * sessions by two threads simultaneously.
     *
     * @param request
     *            the request to get a vaadin service session for.
     * @return the vaadin service session for the request, or <code>null</code>
     *         if no session is found and this is a request for which a new
     *         session shouldn't be created.
     * @throws SessionExpiredException
     *             if the session has already expired
     * @see VaadinSession
     */
    public VaadinSession findVaadinSession(VaadinRequest request)
            throws SessionExpiredException {
        VaadinSession vaadinSession = findOrCreateVaadinSession(request);
        if (vaadinSession == null) {
            return null;
        }

        VaadinSession.setCurrent(vaadinSession);
        request.setAttribute(VaadinSession.class.getName(), vaadinSession);

        return vaadinSession;
    }

    /**
     * Associates the given lock with this service and the given wrapped
     * session. This method should not be called more than once when the lock is
     * initialized for the session.
     *
     * @param wrappedSession
     *            The wrapped session the lock is associated with
     * @param lock
     *            The lock object
     * @see #getSessionLock(WrappedSession)
     */
    private void setSessionLock(WrappedSession wrappedSession, Lock lock) {
        if (wrappedSession == null) {
            throw new IllegalArgumentException(
                    "Can't set a lock for a null session");
        }
        Object currentSessionLock = wrappedSession
                .getAttribute(getLockAttributeName());
        assert (currentSessionLock == null || currentSessionLock == lock)
                : "Changing the lock for a session is not allowed";

        wrappedSession.setAttribute(getLockAttributeName(), lock);
    }

    /**
     * Returns the name used to store the lock in the HTTP session.
     *
     * @return The attribute name for the lock
     */
    private String getLockAttributeName() {
        return getServiceName() + ".lock";
    }

    /**
     * Gets the lock instance used to lock the VaadinSession associated with the
     * given wrapped session.
     * <p>
     * This method uses the wrapped session instead of VaadinSession to be able
     * to lock even before the VaadinSession has been initialized.
     *
     * @param wrappedSession
     *            The wrapped session
     * @return A lock instance used for locking access to the wrapped session
     */
    protected Lock getSessionLock(WrappedSession wrappedSession) {
        Object lock = wrappedSession.getAttribute(getLockAttributeName());

        if (lock instanceof ReentrantLock) {
            return (ReentrantLock) lock;
        }

        if (lock == null) {
            return null;
        }

        throw new RuntimeException(
                "Something else than a ReentrantLock was stored in the "
                        + getLockAttributeName() + " in the session");
    }

    /**
     * Locks the given session for this service instance. Typically you want to
     * call {@link VaadinSession#lock()} instead of this method.
     * <p>
     * Note: The method and its signature has been changed to return lock
     * instance in Vaadin X.X.X. If you have overriden this method, you need to
     * update your implementation.
     * <p>
     * Note: Overriding this method is not recommended, for custom lock storage
     * strategy override {@link #getSessionLock(WrappedSession)} and
     * {@link #setSessionLock(WrappedSession, Lock)} instead.
     *
     * @param wrappedSession
     *            The session to lock
     * @return Lock instance
     * @throws IllegalStateException
     *             if the session is invalidated before it can be locked
     */
    protected Lock lockSession(WrappedSession wrappedSession) {
        Lock lock = getSessionLock(wrappedSession);
        if (lock == null) {
            /*
             * No lock found in the session attribute. Ensure only one lock is
             * created and used by everybody by doing double checked locking.
             * Assumes there is a memory barrier for the attribute (i.e. that
             * the CPU flushes its caches and reads the value directly from main
             * memory).
             */
            synchronized (VaadinService.class) {
                lock = getSessionLock(wrappedSession);
                if (lock == null) {
                    lock = new InstrumentedReentrantLock(this);
                    setSessionLock(wrappedSession, lock);
                }
            }
        }
        lock.lock();

        try {
            // Someone might have invalidated the session between fetching the
            // lock and acquiring it. Guard for this by calling a method that's
            // specified to throw IllegalStateException if invalidated
            // (#12282)
            wrappedSession.getAttribute(getLockAttributeName());
        } catch (IllegalStateException e) {
            lock.unlock();
            throw e;
        }
        return lock;
    }

    /**
     * Releases the lock for the given session for this service instance.
     * Typically, you want to call {@link VaadinSession#unlock()} instead of
     * this method.
     * <p>
     * Note: The method and its signature has been changed to get lock instance
     * as parameter in Vaadin X.X.0. If you have overriden this method, you need
     * to update your implementation.
     * <p>
     * Note: Overriding this method is not recommended, for custom lock storage
     * strategy override {@link #getSessionLock(WrappedSession)} and
     * {@link #setSessionLock(WrappedSession, Lock)} instead.
     *
     * @param wrappedSession
     *            The session to unlock
     * @param lock
     *            Lock instance to unlock
     * @since 8.0.5
     */
    protected void unlockSession(WrappedSession wrappedSession, Lock lock) {
        assert ((ReentrantLock) lock).isHeldByCurrentThread()
                : "Trying to unlock the session but it has not been locked by this thread";
        lock.unlock();
    }

    private VaadinSession findOrCreateVaadinSession(VaadinRequest request)
            throws SessionExpiredException {
        boolean requestCanCreateSession = requestCanCreateSession(request);
        WrappedSession wrappedSession = getWrappedSession(request,
                requestCanCreateSession);

        final Lock lock;
        try {
            lock = lockSession(wrappedSession);
        } catch (IllegalStateException e) {
            throw new SessionExpiredException();
        }

        try {
            return doFindOrCreateVaadinSession(request,
                    requestCanCreateSession);
        } finally {
            unlockSession(wrappedSession, lock);
        }

    }

    /**
     * Finds or creates a Vaadin session. Assumes necessary synchronization has
     * been done by the caller to ensure this is not called simultaneously by
     * several threads.
     *
     * @param request
     * @param requestCanCreateSession
     * @return
     * @throws SessionExpiredException
     * @throws ServiceException
     */
    private VaadinSession doFindOrCreateVaadinSession(VaadinRequest request,
            boolean requestCanCreateSession) throws SessionExpiredException {
        assert ((ReentrantLock) getSessionLock(request.getWrappedSession()))
                .isHeldByCurrentThread()
                : "Session has not been locked by this thread";

        /* Find an existing session for this request. */
        VaadinSession session = getExistingSession(request,
                requestCanCreateSession);

        if (session != null) {
            /*
             * There is an existing session. We can use this as long as the user
             * not specifically requested to close or restart it.
             */

            final boolean restartApplication = hasParameter(request,
                    Constants.URL_PARAMETER_RESTART_APPLICATION);
            final boolean closeApplication = hasParameter(request,
                    Constants.URL_PARAMETER_CLOSE_APPLICATION);

            if (closeApplication) {
                closeSession(session, request.getWrappedSession(false));
                return null;
            } else if (restartApplication) {
                closeSession(session, request.getWrappedSession(false));
                return createAndRegisterSession(request);
            } else {
                return session;
            }
        }

        // No existing session was found

        if (requestCanCreateSession) {
            /*
             * If the request is such that it should create a new session if one
             * as not found, we do that.
             */
            return createAndRegisterSession(request);
        } else {
            /*
             * The session was not found and a new one should not be created.
             * Assume the session has expired.
             */
            throw new SessionExpiredException();
        }

    }

    private static boolean hasParameter(VaadinRequest request,
            String parameterName) {
        return request.getParameter(parameterName) != null;
    }

    /**
     * Creates and registers a new VaadinSession for this service. Assumes
     * proper locking has been taken care of by the caller.
     *
     * @param request
     *            The request which triggered session creation.
     * @return A new VaadinSession instance
     */
    private VaadinSession createAndRegisterSession(VaadinRequest request) {
        assert ((ReentrantLock) getSessionLock(request.getWrappedSession()))
                .isHeldByCurrentThread()
                : "Session has not been locked by this thread";

        VaadinSession session = createVaadinSession(request);

        VaadinSession.setCurrent(session);

        storeSession(session, request.getWrappedSession());

        // Initial WebBrowser data comes from the request
        session.setBrowser(new WebBrowser(request));

        applySessionLockCheckStrategy(session);

        // Initial locale comes from the request
        if (getInstantiator().getI18NProvider() != null) {
            setLocale(request, session);
        }

        onVaadinSessionStarted(request, session);

        return session;
    }

    /**
     * Sets the strategy that the given session uses to check that it is locked
     * when its state is accessed.
     * <p>
     * In development mode, the session always uses
     * {@link SessionLockCheckStrategy#THROW}, so that accessing a session or UI
     * without holding its lock fails right away. In production mode, it uses
     * the strategy configured with
     * {@link InitParameters#SERVLET_PARAMETER_SESSION_LOCK_CHECK_STRATEGY}.
     * <p>
     * The framework calls this for every session it creates while handling a
     * request. Call it for a session created with
     * {@link #createVaadinSession(VaadinRequest)} outside that flow, for
     * example in a test framework, so that the session checks its lock the same
     * way. A session that this method was not called for uses
     * {@link SessionLockCheckStrategy#ASSERT}.
     *
     * @param session
     *            the session to set the lock check strategy for, not
     *            {@code null}
     * @see VaadinSession#checkHasLock()
     * @since 25.4
     */
    protected void applySessionLockCheckStrategy(VaadinSession session) {
        SessionLockCheckStrategy sessionLockCheckStrategy = getDeploymentConfiguration()
                .isProductionMode()
                        ? getDeploymentConfiguration()
                                .getSessionLockCheckStrategy()
                        : SessionLockCheckStrategy.THROW;
        session.applyLockStrategy(sessionLockCheckStrategy);
    }

    private void setLocale(VaadinRequest request, VaadinSession session) {
        I18NProvider provider = getInstantiator().getI18NProvider();
        List<Locale> providedLocales = provider.getProvidedLocales();

        if (providedLocales.size() == 1) {
            session.setLocale(providedLocales.get(0));
        } else {
            Optional<Locale> foundLocale = LocaleUtil
                    .getExactLocaleMatch(request, providedLocales);

            if (foundLocale.isEmpty()) {
                foundLocale = LocaleUtil.getLocaleMatchByLanguage(request,
                        providedLocales);
            }

            // Set locale by match found in I18N provider, locale provided by
            // I18nProvider.getDefaultLocale or else leave as default locale
            if (foundLocale.isPresent()) {
                session.setLocale(foundLocale.get());
            } else if (!providedLocales.isEmpty()) {
                session.setLocale(provider.getDefaultLocale());
            }
        }
    }

    /**
     * Creates a new Vaadin session for this service and request.
     *
     * @param request
     *            The request for which to create a VaadinSession
     * @return A new VaadinSession
     */
    protected VaadinSession createVaadinSession(VaadinRequest request) {
        return new VaadinSession(this);
    }

    private void onVaadinSessionStarted(VaadinRequest request,
            VaadinSession session) {
        SessionInitEvent event = new SessionInitEvent(this, session, request);
        eventBus.fireEvent(event, sessionErrorHandler(session));
    }

    private void closeSession(VaadinSession vaadinSession,
            WrappedSession session) {
        if (vaadinSession == null) {
            return;
        }

        if (session != null) {
            removeSession(session);
        }
    }

    protected VaadinSession getExistingSession(VaadinRequest request,
            boolean allowSessionCreation) throws SessionExpiredException {

        final WrappedSession session = getWrappedSession(request,
                allowSessionCreation);

        return loadSession(session);
    }

    /**
     * Retrieves the wrapped session for the request.
     *
     * @param request
     *            The request for which to retrieve a session
     * @param requestCanCreateSession
     *            true to create a new session if one currently does not exist
     * @return The retrieved (or created) wrapped session
     * @throws SessionExpiredException
     *             If the request is not associated to a session and new session
     *             creation is not allowed
     */
    private WrappedSession getWrappedSession(VaadinRequest request,
            boolean requestCanCreateSession) throws SessionExpiredException {
        final WrappedSession session = request
                .getWrappedSession(requestCanCreateSession);
        if (session == null) {
            throw new SessionExpiredException();
        }
        return session;
    }

    /**
     * Checks whether it's valid to create a new service session as a result of
     * the given request.
     *
     * @param request
     *            the request
     * @return <code>true</code> if it's valid to create a new service session
     *         for the request; else <code>false</code>
     */
    protected abstract boolean requestCanCreateSession(VaadinRequest request);

    /**
     * Gets the currently used Vaadin service. The current service is
     * automatically defined when processing requests related to the service
     * (see {@link ThreadLocal}) and in {@link VaadinSession#access(Command)}
     * and {@link UI#access(Command)}. In other cases, (e.g. from background
     * threads), the current service is not automatically defined.
     *
     * @return the current Vaadin service instance if available, otherwise
     *         <code>null</code>
     * @see #setCurrentInstances(VaadinRequest, VaadinResponse)
     */
    public static VaadinService getCurrent() {
        return CurrentInstance.get(VaadinService.class);
    }

    /**
     * Gets the currently used Vaadin service, throwing an exception if none is
     * available. Use this method when the code must run within an active
     * service context.
     * <p>
     * If the code can work without a service, use {@link #getCurrent()} instead
     * and check for null.
     *
     * @return the current Vaadin service instance, never <code>null</code>
     * @throws IllegalStateException
     *             if no service is bound to the current thread
     * @see #getCurrent()
     * @since 25.4
     */
    public static VaadinService getCurrentOrThrow() {
        VaadinService service = getCurrent();
        if (service == null) {
            throw new IllegalStateException(
                    "No currently active VaadinService found. This code must be run while a request is handled "
                            + "or within UI.access() or VaadinSession.access().");
        }
        return service;
    }

    /**
     * Sets the this Vaadin service as the current service and also sets the
     * current Vaadin request and Vaadin response. This method is used by the
     * framework to set the current instances when a request related to the
     * service is processed and they are cleared when the request has been
     * processed.
     * <p>
     * The application developer can also use this method to define the current
     * instances outside the normal request handling, e.g. when initiating
     * custom background threads.
     *
     * @param request
     *            the Vaadin request to set as the current request, or
     *            <code>null</code> if no request should be set.
     * @param response
     *            the Vaadin response to set as the current response, or
     *            <code>null</code> if no response should be set.
     * @see #getCurrent()
     * @see #getCurrentRequest()
     * @see #getCurrentResponse()
     */
    public void setCurrentInstances(VaadinRequest request,
            VaadinResponse response) {
        setCurrent(this);
        CurrentInstance.set(VaadinRequest.class, request);
        CurrentInstance.set(VaadinResponse.class, response);
    }

    /**
     * Sets the given Vaadin service as the current service.
     *
     * @param service
     *            the service to set
     */
    public static void setCurrent(VaadinService service) {
        CurrentInstance.set(VaadinService.class, service);
    }

    /**
     * Gets the currently processed Vaadin request. The current request is
     * automatically defined when the request is started. The current request
     * can not be used in e.g. background threads because of the way server
     * implementations reuse request instances.
     *
     * @return the current Vaadin request instance if available, otherwise
     *         <code>null</code>
     * @see #setCurrentInstances(VaadinRequest, VaadinResponse)
     */
    public static VaadinRequest getCurrentRequest() {
        return VaadinRequest.getCurrent();
    }

    /**
     * Gets the currently processed Vaadin response. The current response is
     * automatically defined when the request is started. The current response
     * can not be used in e.g. background threads because of the way server
     * implementations reuse response instances.
     *
     * @return the current Vaadin response instance if available, otherwise
     *         <code>null</code>
     * @see #setCurrentInstances(VaadinRequest, VaadinResponse)
     */
    public static VaadinResponse getCurrentResponse() {
        return VaadinResponse.getCurrent();
    }

    /**
     * Gets a unique name for this service. The name should be unique among
     * different services of the same type but the same for corresponding
     * instances running in different JVMs in a cluster. This is typically based
     * on e.g. the configured servlet's name.
     *
     * @return the unique name of this service instance.
     */
    public abstract String getServiceName();

    /**
     * Finds the {@link UI} that belongs to the provided request. This is
     * generally only supported for UIDL requests as other request types are not
     * related to any particular UI or have the UI information encoded in a
     * non-standard way. The returned UI is also set as the current UI (
     * {@link UI#setCurrent(UI)}).
     * <p>
     * The caller must hold the session lock, and must restore the current
     * instances it had before locking right after it unlocks the session, so
     * that no code runs with the UI as current without holding its session
     * lock.
     *
     * @param request
     *            the request for which a UI is desired
     * @return the UI belonging to the request or null if no UI is found
     */
    public UI findUI(VaadinRequest request) {
        // getForSession asserts that the lock is held
        VaadinSession session = loadSession(request.getWrappedSession());

        // Get UI id from the request
        String uiIdString = request
                .getParameter(ApplicationConstants.UI_ID_PARAMETER);
        UI ui = null;
        if (uiIdString != null && session != null) {
            int uiId = Integer.parseInt(uiIdString);
            ui = session.getUIById(uiId);
        }

        UI.setCurrent(ui);
        return ui;
    }

    /**
     * Discards the current session and creates a new session with the same
     * contents. The purpose of this is to introduce a new session key in order
     * to avoid session fixation attacks.
     * <p>
     * Please note that this method makes certain assumptions about how data is
     * stored in the underlying session and may thus not be compatible with some
     * environments.
     *
     * @param request
     *            The Vaadin request for which the session should be
     *            reinitialized
     * @deprecated use
     *             {@link jakarta.servlet.http.HttpServletRequest#changeSessionId()}
     *             instead, which changes the session id in place without
     *             copying the session attributes
     */
    @Deprecated(since = "25.4", forRemoval = true)
    public static void reinitializeSession(VaadinRequest request) {
        WrappedSession oldSession = request.getWrappedSession();

        // Stores all attributes (security key, reference to this context
        // instance) so they can be added to the new session
        Set<String> attributeNames = oldSession.getAttributeNames();
        Map<String, Object> attrs = new HashMap<>(attributeNames.size() * 2);
        for (String name : attributeNames) {
            Object value = oldSession.getAttribute(name);
            if (value instanceof VaadinSession) {
                // set flag to avoid cleanup
                VaadinSession serviceSession = (VaadinSession) value;
                serviceSession.lock();
                try {
                    serviceSession.setAttribute(
                            PRESERVE_UNBOUND_SESSION_ATTRIBUTE, Boolean.TRUE);
                } finally {
                    serviceSession.unlock();
                }
            }
            attrs.put(name, value);
        }

        // Invalidate the current session
        oldSession.invalidate();

        // Create a new session
        WrappedSession newSession = request.getWrappedSession();

        // Restores all attributes (security key, reference to this context
        // instance)
        for (Entry<String, Object> entry : attrs.entrySet()) {
            String name = entry.getKey();
            Object value = entry.getValue();
            newSession.setAttribute(name, value);

            // Ensure VaadinServiceSession knows where it's stored
            if (value instanceof VaadinSession) {
                VaadinSession serviceSession = (VaadinSession) value;
                VaadinService service = serviceSession.getService();
                // Use the same lock instance in the new session
                service.setSessionLock(newSession,
                        serviceSession.getLockInstance());

                service.storeSession(serviceSession, newSession);
                serviceSession.lock();
                try {
                    serviceSession.setAttribute(
                            PRESERVE_UNBOUND_SESSION_ATTRIBUTE, null);
                } finally {
                    serviceSession.unlock();
                }
            }
        }

    }

    /**
     * Creates and returns a unique ID for the DIV where the UI is to be
     * rendered.
     *
     * @param session
     *            The service session to which the bootstrapped UI will belong.
     * @param request
     *            The request for which a div id is needed
     * @return the id to use in the DOM
     */
    public abstract String getMainDivId(VaadinSession session,
            VaadinRequest request);

    /**
     * Sets the given session to be closed and all its UI state to be discarded
     * at the end of the current request, or at the end of the next request if
     * there is no ongoing one.
     * <p>
     * After the session has been discarded, any UIs that have been left open
     * will give a Session Expired error and a new session will be created for
     * serving new UIs.
     *
     * @param session
     *            the session to close
     * @see SystemMessages#getSessionExpiredCaption()
     */
    public void closeSession(VaadinSession session) {
        session.close();
    }

    /**
     * Called at the end of a request, after sending the response. Closes
     * inactive UIs in the given session, removes closed UIs from the session,
     * and closes the session if it is itself inactive.
     * <p>
     * Unless {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosed()} is
     * {@link SessionCloseTrigger#NEVER}, a session that stays active is
     * remembered, so that {@link #closeAbandonedUIs()} can close its UIs if no
     * request comes anymore. When this removes the last UIs of a session and
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosed()} says so,
     * the session is closed after
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosedDelay()},
     * unless a UI has appeared by then.
     *
     * @param session
     */
    void cleanupSession(VaadinSession session) {
        if (isSessionActive(session)) {
            if (isClosingSessionsWhenUIsClosed()) {
                sessionsServed.add(session);
            }
            boolean hadUIs = !session.getUIs().isEmpty();
            if (closeAndRemoveInactiveUIs(session)) {
                requestSessionClose(session);
            } else if (hadUIs) {
                // A UI has appeared since, or the last one was closed for a
                // reason the configuration does not count
                pendingSessionCloses.remove(session);
            } else if (pendingSessionCloses.containsKey(session)) {
                // Another request without a UI, possibly for a page that is
                // about to create one, so the wait starts again
                requestSessionClose(session);
            }
        } else {
            destroyInactiveSession(session);
        }
    }

    /**
     * Closes the inactive UIs of the given locked session and removes the
     * closed ones.
     *
     * @return {@code true} if this removed the last UIs of the session, closed
     *         for a reason that
     *         {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosed()}
     *         counts, so the session is to be closed
     */
    private boolean closeAndRemoveInactiveUIs(VaadinSession session) {
        SessionCloseTrigger trigger = getDeploymentConfiguration()
                .getCloseSessionsWhenUIsClosed();
        boolean hadUIs = !session.getUIs().isEmpty();
        closeInactiveUIs(session,
                trigger == SessionCloseTrigger.HEARTBEAT_TIMEOUT);
        // A UI closed by the application, or by the browser reporting that the
        // page was left
        boolean closedForOtherReason = trigger == SessionCloseTrigger.HEARTBEAT_TIMEOUT
                && session.getUIs().stream().anyMatch(ui -> ui.isClosing()
                        && !uisClosedAsInactive.contains(ui));
        removeClosedUIs(session);
        if (!hadUIs || !session.getUIs().isEmpty()) {
            return false;
        }
        return switch (trigger) {
        case NEVER -> false;
        case HEARTBEAT_TIMEOUT -> !closedForOtherReason;
        case ALWAYS -> true;
        };
    }

    /**
     * Schedules the given locked session to be closed once
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosedDelay()} has
     * passed without a new UI. A session that is already waiting starts its
     * wait again.
     */
    private void requestSessionClose(VaadinSession session) {
        PendingSessionClose pending = pendingSessionCloses.get(session);
        if (pending != null && !isOverdue(pending)) {
            pending.restarted = true;
        } else {
            // A check that is long overdue was lost, for example dropped by
            // an executor, so a new one replaces it
            pending = new PendingSessionClose();
            pendingSessionCloses.put(session, pending);
            scheduleSessionCloseCheck(session, pending);
        }
    }

    private boolean isClosingSessionsWhenUIsClosed() {
        return getDeploymentConfiguration()
                .getCloseSessionsWhenUIsClosed() != SessionCloseTrigger.NEVER;
    }

    private boolean isOverdue(PendingSessionClose pending) {
        return getCloseCheckTime() - pending.scheduledAt > 2000L
                * getCloseSessionsDelay();
    }

    /**
     * Returns the current time in milliseconds for telling whether a check that
     * closes a session has been lost. Tests override this to move time forward.
     */
    long getCloseCheckTime() {
        return System.currentTimeMillis();
    }

    private int getCloseSessionsDelay() {
        return Math.max(
                DefaultDeploymentConfiguration.MIN_CLOSE_SESSIONS_WHEN_UIS_CLOSED_DELAY,
                getDeploymentConfiguration()
                        .getCloseSessionsWhenUIsClosedDelay());
    }

    /**
     * Schedules the check that closes the given session. The check refers to
     * the session and the service weakly, so that neither is kept for it.
     */
    private void scheduleSessionCloseCheck(VaadinSession session,
            PendingSessionClose pending) {
        WeakReference<VaadinService> serviceRef = new WeakReference<>(this);
        WeakReference<VaadinSession> sessionRef = new WeakReference<>(session);
        pending.scheduledAt = getCloseCheckTime();
        scheduleSessionCloseCheck(
                () -> runSessionCloseCheck(serviceRef, sessionRef, pending),
                getCloseSessionsDelay());
    }

    /**
     * Runs the given check on the service executor once the given number of
     * seconds has passed. If the executor rejects or fails the check, it is
     * scheduled again. Nothing is scheduled once the service has been
     * destroyed.
     *
     * @param check
     *            the check to run
     * @param delaySeconds
     *            how many seconds to wait first
     */
    void scheduleSessionCloseCheck(Runnable check, int delaySeconds) {
        Executor serviceExecutor = getExecutor();
        if (destroyed || serviceExecutor == null) {
            return;
        }
        WeakReference<VaadinService> serviceRef = new WeakReference<>(this);
        CompletableFuture.runAsync(check, CompletableFuture.delayedExecutor(
                delaySeconds, TimeUnit.SECONDS,
                task -> dispatchToExecutor(serviceRef, serviceExecutor, task,
                        "closing a session without UIs",
                        service -> service.scheduleSessionCloseCheck(check,
                                delaySeconds))));
    }

    private static void runSessionCloseCheck(
            WeakReference<VaadinService> serviceRef,
            WeakReference<VaadinSession> sessionRef,
            PendingSessionClose pending) {
        VaadinService service = serviceRef.get();
        VaadinSession session = sessionRef.get();
        if (service == null || session == null || service.destroyed) {
            return;
        }
        try {
            service.runWithServiceContext(
                    () -> service.closeSessionIfStillEmpty(session, pending));
        } catch (Exception e) {
            getLogger().error("Closing a session without UIs failed", e);
        }
    }

    /**
     * Closes the given session if it is still waiting to be closed and has no
     * UIs. If a request has restarted the wait, or one is using the session or
     * waiting for it, the session is checked again after the delay.
     */
    private void closeSessionIfStillEmpty(VaadinSession session,
            PendingSessionClose pending) {
        if (pendingSessionCloses.get(session) != pending) {
            return;
        }
        // A request waiting for the lock may be the one of a page about to
        // create a UI, and the lock is not fair, so let it go first
        Lock lockInstance = session.getLockInstance();
        SessionLockScope lock = lockInstance instanceof ReentrantLock reentrant
                && reentrant.hasQueuedThreads() ? null
                        : SessionLockScope.tryLock(session);
        if (lock == null) {
            scheduleSessionCloseCheck(session, pending);
            return;
        }
        lock.onUnlockFailure(e -> getLogger()
                .error("Unlocking a session after closing it failed", e));
        try (lock) {
            try {
                if (pendingSessionCloses.get(session) != pending) {
                    return;
                }
                if (pending.restarted) {
                    pending.restarted = false;
                    scheduleSessionCloseCheck(session, pending);
                    return;
                }
                pendingSessionCloses.remove(session);
                if (session.getState() == VaadinSessionState.OPEN
                        && session.getSession() != null
                        && session.getUIs().isEmpty()) {
                    destroyInactiveSession(session);
                }
            } catch (Exception e) {
                session.getErrorHandler().error(new ErrorEvent(e));
            }
        }
    }

    /**
     * Closes the given session, removes it from its HTTP session and fires the
     * session destroy event. The HTTP session itself stays open until it is
     * invalidated or times out.
     *
     * @param session
     *            the locked session to destroy
     */
    private void destroyInactiveSession(VaadinSession session) {
        if (session.getState() == VaadinSessionState.OPEN) {
            closeSession(session);
            if (session.getSession() != null) {
                getLogger().debug(
                        "Closing inactive Vaadin session bound to HTTP session {}",
                        session.getSession().getId());
            }
        }
        if (session.getSession() != null) {
            /*
             * If the VaadinSession has no WrappedSession then it has already
             * been removed from the HttpSession and we do not have to do it
             * again
             */
            removeSession(session.getSession());
        }

        /*
         * The container did not invalidate the HTTP session, so it sends no
         * destroy event. Removing the attribute outside a request may already
         * have fired one; a second call does nothing for a closed session.
         */
        fireSessionDestroy(session);
    }

    /**
     * Removes those UIs from the given session for which {@link UI#isClosing()
     * isClosing} yields true.
     *
     * @param session
     */
    private void removeClosedUIs(final VaadinSession session) {
        List<UI> uis = new ArrayList<>(session.getUIs());
        for (final UI ui : uis) {
            if (ui.isClosing()) {
                if (ui.getInternals().hasActiveTransfers()) {
                    /*
                     * Keep the UI attached so that listeners and callbacks
                     * bound to it are still effective for the ongoing upload or
                     * download. The request that serves the last transfer
                     * detaches the UI through its own cleanup.
                     */
                    getLogger().debug(
                            "Not removing closed UI {} since it has ongoing transfers",
                            ui.getUIId());
                    continue;
                }
                ui.accessSynchronously(() -> {
                    getLogger().debug("Removing closed UI {}", ui.getUIId());
                    session.removeUI(ui);
                });
            }
        }
    }

    /**
     * Closes those UIs in the given session for which {@link #isUIActive}
     * yields false.
     *
     * @param trackClosed
     *            whether to remember the closed UIs as closed for being
     *            inactive, which only
     *            {@link SessionCloseTrigger#HEARTBEAT_TIMEOUT} needs
     */
    private void closeInactiveUIs(VaadinSession session, boolean trackClosed) {
        final String sessionId = session.getSession().getId();
        for (final UI ui : session.getUIs()) {
            if (!isUIActive(ui) && !ui.isClosing()) {
                ui.accessSynchronously(() -> {
                    getLogger().debug("Closing inactive UI #{} in session {}",
                            ui.getUIId(), sessionId);
                    if (trackClosed) {
                        uisClosedAsInactive.add(ui);
                    }
                    ui.close();
                    AbstractNavigationStateRenderer
                            .purgeInactiveUIPreservedChainCache(ui);
                });
            }
        }

    }

    /**
     * Schedules the next {@link #closeAbandonedUIs()} one heartbeat interval
     * from now, on the service executor. Nothing is scheduled when heartbeats
     * are disabled, when sessions are not closed when their UIs are closed, or
     * when the service has been destroyed.
     * <p>
     * The scheduled task refers to the service weakly, so that a service that
     * is no longer used, such as one that was not destroyed when its
     * application was undeployed, can be garbage collected without waiting for
     * the task.
     */
    private void scheduleAbandonedUICleanup() {
        int interval = getDeploymentConfiguration().getHeartbeatInterval();
        Executor serviceExecutor = getExecutor();
        if (interval <= 0 || destroyed || serviceExecutor == null
                || !isClosingSessionsWhenUIsClosed()) {
            return;
        }
        WeakReference<VaadinService> serviceRef = new WeakReference<>(this);
        CompletableFuture.runAsync(() -> runAbandonedUICleanup(serviceRef),
                CompletableFuture.delayedExecutor(interval, TimeUnit.SECONDS,
                        task -> dispatchToExecutor(serviceRef, serviceExecutor,
                                task, "closing abandoned UIs",
                                VaadinService::scheduleAbandonedUICleanup)));
    }

    /**
     * Hands a task to the service executor. If the executor rejects or fails
     * it, for example because its queue is full, the given retry is called, so
     * that one failure does not end a task that schedules itself again. Nothing
     * is retried once the service has been garbage collected. The retry itself
     * does nothing once the service has been destroyed, which is also when the
     * default executor starts rejecting.
     */
    private static void dispatchToExecutor(
            WeakReference<VaadinService> serviceRef, Executor serviceExecutor,
            Runnable task, String taskName, Consumer<VaadinService> retry) {
        // Either the task runs, or the failure below retries it: an executor
        // may throw after starting the task
        AtomicBoolean claimed = new AtomicBoolean();
        try {
            serviceExecutor.execute(() -> {
                if (claimed.compareAndSet(false, true)) {
                    task.run();
                }
            });
        } catch (Exception e) {
            // The executor can be one the application provides, so any
            // failure is handled, not only a rejection
            VaadinService service = serviceRef.get();
            boolean ran = !claimed.compareAndSet(false, true);
            if (ran || service == null || service.destroyed
                    || e instanceof RejectedExecutionException) {
                getLogger().debug(ran ? "The executor threw after running {}"
                        : "The executor did not run {}", taskName, e);
            } else {
                getLogger().error("The executor failed to run {}", taskName, e);
            }
            if (!ran && service != null) {
                retry.accept(service);
            }
        }
    }

    private static void runAbandonedUICleanup(
            WeakReference<VaadinService> serviceRef) {
        VaadinService service = serviceRef.get();
        if (service == null || service.destroyed) {
            return;
        }
        try {
            service.runWithServiceContext(service::closeAbandonedUIs);
        } catch (Exception e) {
            getLogger().error("Closing abandoned UIs failed", e);
        } finally {
            service.scheduleAbandonedUICleanup();
        }
    }

    /**
     * Closes and removes the UIs of sessions where every UI has missed its
     * heartbeats, without waiting for a request to the session.
     * <p>
     * Inactive UIs are otherwise only closed at the end of a request to their
     * session. When the user closes the whole browser and the browser does not
     * report it, no such request comes, and the UIs stay attached until the
     * session expires. This runs periodically for that case, unless
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosed()} is
     * {@link SessionCloseTrigger#NEVER}.
     * <p>
     * A session where at least one UI is still active is skipped: that UI's
     * next heartbeat ends with the same cleanup, with the request context in
     * place. A session whose lock is held is skipped too, and tried again by
     * the next check. So is one whose lock another thread waits for, as
     * {@link #isUIActive(UI)} then considers every UI active. The UIs are
     * closed with the session locked and the session and UI current, as when a
     * session expires, but without a current request.
     * <p>
     * When this removes the last UIs of a session and
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosed()} says so,
     * the session is closed after
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosedDelay()},
     * unless a UI has appeared by then. It is closed and removed from its HTTP
     * session, and its destroy listeners are called, whatever
     * {@link DeploymentConfiguration#isCloseIdleSessions()} says. The HTTP
     * session itself, with any other state stored in it, is left to the
     * container.
     */
    void closeAbandonedUIs() {
        List<VaadinSession> sessions;
        synchronized (sessionsServed) {
            sessions = new ArrayList<>(sessionsServed);
        }
        for (VaadinSession session : sessions) {
            closeAbandonedUIs(session);
        }
    }

    private void closeAbandonedUIs(VaadinSession session) {
        SessionLockScope lock = SessionLockScope.tryLock(session);
        if (lock == null) {
            return;
        }
        lock.onUnlockFailure(e -> getLogger().error(
                "Unlocking a session after closing its abandoned UIs failed",
                e));
        try (lock) {
            try {
                closeAbandonedUIsWithLock(session);
            } catch (Exception e) {
                session.getErrorHandler().error(new ErrorEvent(e));
            }
        }
    }

    private void closeAbandonedUIsWithLock(VaadinSession session) {
        // Not isSessionActive: with closeIdleSessions, an expired UIDL timeout
        // would otherwise keep abandoned UIs until the HTTP session expires
        if (session.getState() != VaadinSessionState.OPEN
                || session.getSession() == null) {
            return;
        }
        Collection<UI> uis = session.getUIs();
        if (uis.isEmpty()) {
            PendingSessionClose pending = pendingSessionCloses.get(session);
            if (pending != null && isOverdue(pending)) {
                // The check was lost, and no request may come to notice it
                requestSessionClose(session);
            }
            return;
        }
        if (uis.stream().anyMatch(this::isUIActive)) {
            pendingSessionCloses.remove(session);
        } else if (closeAndRemoveInactiveUIs(session)) {
            requestSessionClose(session);
        }
    }

    /**
     * Returns the number of seconds that must pass without a valid heartbeat or
     * UIDL request being received from a UI before that UI is removed from its
     * session. This is a lower bound; it might take longer to close an inactive
     * UI. Returns a negative number if heartbeat is disabled and timeout never
     * occurs.
     *
     * @return The heartbeat timeout in seconds or a negative number if timeout
     *         never occurs.
     * @see DeploymentConfiguration#getHeartbeatInterval()
     */
    private int getHeartbeatTimeout() {
        // Permit three missed heartbeats before closing the UI
        return (int) (getDeploymentConfiguration().getHeartbeatInterval()
                * (3.1));
    }

    /**
     * Returns the number of seconds that must pass without a valid UIDL request
     * being received for the given session before the session is closed, even
     * though heartbeat requests are received. This is a lower bound; it might
     * take longer to close an inactive session.
     * <p>
     * Returns a negative number if there is no timeout. In this case heartbeat
     * requests suffice to keep the session alive, but it will still eventually
     * expire in the regular manner if there are no requests at all (see
     * {@link WrappedSession#getMaxInactiveInterval()}).
     *
     * @return The UIDL request timeout in seconds, or a negative number if
     *         timeout never occurs.
     * @see DeploymentConfiguration#isCloseIdleSessions()
     * @see #getHeartbeatTimeout()
     */
    private int getUidlRequestTimeout(VaadinSession session) {
        return getDeploymentConfiguration().isCloseIdleSessions()
                ? session.getSession().getMaxInactiveInterval()
                : -1;
    }

    /**
     * Returns whether the given UI is active (the client-side actively
     * communicates with the server) or whether it can be removed from the
     * session and eventually collected.
     * <p>
     * A UI is active if and only if its {@link UI#isClosing() isClosing}
     * returns false and {@link #getHeartbeatTimeout() getHeartbeatTimeout} is
     * negative or has not yet expired.
     * <p>
     * This is called with the session locked at the end of a request. Unless
     * {@link DeploymentConfiguration#getCloseSessionsWhenUIsClosed()} is
     * {@link SessionCloseTrigger#NEVER}, it is also called periodically outside
     * of any request, with only the service and the session current.
     *
     * @param ui
     *            The UI whose status to check
     * @return true if the UI is active, false if it could be removed.
     */
    public boolean isUIActive(UI ui) {
        if (ui.isClosing()) {
            return false;
        }

        // Check for long running tasks
        Lock lockInstance = ui.getSessionOrThrow().getLockInstance();
        if (lockInstance instanceof ReentrantLock
                && ((ReentrantLock) lockInstance).hasQueuedThreads()) {
            /*
             * Someone is trying to access the session. Leaving all UIs alive
             * for now. A possible kill decision will be made at a later time
             * when the session access has ended.
             */
            return true;
        }

        // Check timeout
        long now = System.currentTimeMillis();
        int timeout = 1000 * getHeartbeatTimeout();
        return timeout < 0 || now
                - ui.getInternals().getLastHeartbeatTimestamp() < timeout;
    }

    /**
     * Returns whether the given session is active or whether it can be closed.
     * <p>
     * A session is active if and only if its {@link VaadinSession#getState()}
     * returns {@link VaadinSessionState#OPEN} and
     * {@link #getUidlRequestTimeout(VaadinSession) getUidlRequestTimeout} is
     * negative or has not yet expired.
     *
     * @param session
     *            The session whose status to check
     * @return true if the session is active, false if it could be closed.
     */
    private boolean isSessionActive(VaadinSession session) {
        if (session.getState() != VaadinSessionState.OPEN
                || session.getSession() == null) {
            return false;
        } else {
            long now = System.currentTimeMillis();
            int timeout = 1000 * getUidlRequestTimeout(session);
            return timeout < 0
                    || now - session.getLastRequestTimestamp() < timeout;
        }
    }

    private static final Logger getLogger() {
        return LoggerFactory.getLogger(VaadinService.class.getName());
    }

    /**
     * Called before the framework starts handling a request.
     *
     * @param request
     *            The request
     * @param response
     *            The response
     */
    public void requestStart(VaadinRequest request, VaadinResponse response) {
        if (!initialized) {
            throw new IllegalStateException(
                    "Can not process requests before init() has been called");
        }
        setCurrentInstances(request, response);
        request.setAttribute(REQUEST_START_TIME_ATTRIBUTE, System.nanoTime());
        vaadinRequestInterceptors
                .forEach(requestInterceptor -> requestInterceptor
                        .requestStart(request, response));
        if (eventBus.hasListener(RequestStartedEvent.class)) {
            eventBus.fireEvent(
                    new RequestStartedEvent(this, request, response));
        }
    }

    /**
     * Records the exception that made handling a request fail, so that the
     * {@link RequestEndedEvent} of the request reports it.
     * <p>
     * Failures in {@link #handleRequest(VaadinRequest, VaadinResponse)} are
     * recorded automatically. Code that handles a request between its own calls
     * to {@link #requestStart(VaadinRequest, VaadinResponse)} and
     * {@link #requestEnd(VaadinRequest, VaadinResponse, VaadinSession)}, such
     * as the handling of push messages, calls this method when it catches an
     * exception, typically next to passing it to the session
     * {@link ErrorHandler}.
     *
     * @param request
     *            the request that failed, not {@code null}
     * @param failure
     *            the exception that made handling the request fail, not
     *            {@code null}
     * @since 25.4
     */
    public void recordRequestFailure(VaadinRequest request, Exception failure) {
        if (eventBus.hasListener(RequestEndedEvent.class)) {
            request.setAttribute(REQUEST_FAILURE_ATTRIBUTE, failure);
        }
    }

    /**
     * Called after the framework has handled a request and the response has
     * been written.
     *
     * @param request
     *            The request object
     * @param response
     *            The response object
     * @param session
     *            The session which was used during the request or null if the
     *            request did not use a session
     */
    public void requestEnd(VaadinRequest request, VaadinResponse response,
            VaadinSession session) {
        if (eventBus.hasListener(RequestEndedEvent.class)) {
            Duration duration = Duration
                    .ofNanos(System.nanoTime() - (Long) request
                            .getAttribute(REQUEST_START_TIME_ATTRIBUTE));
            eventBus.fireEventInReverseOrder(new RequestEndedEvent(this,
                    request, response, session,
                    (RequestHandler) request
                            .getAttribute(REQUEST_HANDLER_ATTRIBUTE),
                    (SessionlessRequestHandler) request.getAttribute(
                            SESSIONLESS_REQUEST_HANDLER_ATTRIBUTE),
                    (Exception) request.getAttribute(REQUEST_FAILURE_ATTRIBUTE),
                    duration));
        }
        vaadinRequestInterceptors.forEach(requestInterceptor -> {
            try {
                requestInterceptor.requestEnd(request, response, session);
            } catch (Exception ex) {
                getLogger().error(
                        "Error occurred while processing Vaadin request interceptor {}",
                        requestInterceptor.getClass().getName(), ex);
            }
        });
        try {
            if (session != null) {
                assert VaadinSession.getCurrent() == session;
                session.lock();
                try {
                    cleanupSession(session);
                    final long duration = (System.nanoTime() - (Long) request
                            .getAttribute(REQUEST_START_TIME_ATTRIBUTE))
                            / 1000000;
                    session.setLastRequestDuration(duration);
                } finally {
                    session.unlock();
                }
            }
        } finally {
            CurrentInstance.clearAll();
        }
    }

    /**
     * Returns the request handlers that are registered with this service. The
     * iteration order of the returned collection is the same as the order in
     * which the request handlers will be invoked when a request is handled.
     *
     * @return a collection of request handlers in the order they are invoked
     * @see #createRequestHandlers()
     */
    public Iterable<RequestHandler> getRequestHandlers() {
        return requestHandlers;
    }

    /**
     * Returns the sessionless request handlers that are registered with this
     * service. They are asked, in the iteration order of the returned
     * collection, before the session of a request is looked up and before any
     * of the {@link #getRequestHandlers() request handlers} is called.
     *
     * @return a collection of sessionless request handlers in the order they
     *         are invoked
     * @see #createSessionlessRequestHandlers()
     * @since 25.4
     */
    public Iterable<SessionlessRequestHandler> getSessionlessRequestHandlers() {
        return sessionlessRequestHandlers;
    }

    /**
     * Returns the request interceptors that are registered with this service.
     * The iteration order of the returned collection is the same as the order
     * in which the request handlers will be invoked when a request is handled.
     *
     * @return a collection of request interceptors in the order they are
     *         invoked
     * @see #createVaadinRequestInterceptors()
     * @since 24.3
     */
    public Iterable<VaadinRequestInterceptor> getVaadinRequestInterceptors() {
        return vaadinRequestInterceptors;
    }

    /**
     * Gets the filters which all resource dependencies are passed through
     * before being sent to the client for loading.
     *
     * @return the dependency filters to pass resources dependencies through
     *         before loading
     */
    public Iterable<DependencyFilter> getDependencyFilters() {
        return dependencyFilters;
    }

    /**
     * Handles the incoming request and writes the response into the response
     * object. Uses {@link #getRequestHandlers()} for handling the request.
     * <p>
     * The {@link #getSessionlessRequestHandlers() sessionless handlers} are
     * asked first, before the session of the request is looked up. The request
     * handlers are then called with the session, which is created if the
     * request can create one.
     * <p>
     * If a session expiration is detected during request handling then each
     * {@link RequestHandler request handler} has an opportunity to handle the
     * expiration event if it implements {@link SessionExpiredHandler}. If no
     * request handler handles session expiration a default expiration message
     * will be written.
     *
     * @param request
     *            The incoming request
     * @param response
     *            The outgoing response
     * @throws ServiceException
     *             Any exception that occurs during response handling will be
     *             wrapped in a ServiceException
     */
    public void handleRequest(VaadinRequest request, VaadinResponse response)
            throws ServiceException {
        requestStart(request, response);

        VaadinSession vaadinSession = null;
        try {
            // Requests that do not need a session are handled before looking
            // it up, so that they neither create a session nor wait for its
            // lock
            // The handler is recorded before it runs, so that a request
            // ended event names the handler that threw if handling fails
            boolean observed = eventBus.hasListener(RequestEndedEvent.class);
            for (SessionlessRequestHandler handler : getSessionlessRequestHandlers()) {
                if (observed) {
                    request.setAttribute(SESSIONLESS_REQUEST_HANDLER_ATTRIBUTE,
                            handler);
                }
                if (handler.handleRequest(request, response)) {
                    return;
                }
            }
            if (observed) {
                request.setAttribute(SESSIONLESS_REQUEST_HANDLER_ATTRIBUTE,
                        null);
            }

            // Find out the service session this request is related to
            vaadinSession = findVaadinSession(request);
            if (vaadinSession == null) {
                return;
            }

            for (RequestHandler handler : getRequestHandlers()) {
                if (observed) {
                    request.setAttribute(REQUEST_HANDLER_ATTRIBUTE, handler);
                }
                if (handler.handleRequest(vaadinSession, request, response)) {
                    return;
                }
            }
            if (observed) {
                request.setAttribute(REQUEST_HANDLER_ATTRIBUTE, null);
            }

            // Request not handled by any RequestHandler
            response.sendError(HttpStatusCode.NOT_FOUND.getCode(),
                    "Request was not handled by any registered handler.");

        } catch (final SessionExpiredException e) {
            handleSessionExpired(request, response);
        } catch (final FailedUIRequestException e) {
            recordRequestFailure(request, e.getCause());
            handleExceptionDuringRequest(request, response, vaadinSession,
                    e.getCause(), e.getUI());
        } catch (final Exception e) {
            recordRequestFailure(request, e);
            handleExceptionDuringRequest(request, response, vaadinSession, e,
                    null);
        } finally {
            requestEnd(request, response, vaadinSession);
        }
    }

    /*
     * The failed UI is the UI that was current when the request handler failed.
     * It is made current again while the error is handled, as the handler
     * restored the current instances when it unlocked the session.
     */
    private void handleExceptionDuringRequest(VaadinRequest request,
            VaadinResponse response, VaadinSession vaadinSession, Exception t,
            UI failedUI) throws ServiceException {
        try (SessionLockScope lock = lockForErrorHandling(vaadinSession,
                failedUI)) {
            try {
                vaadinRequestInterceptors
                        .forEach(requestInterceptor -> requestInterceptor
                                .handleException(request, response,
                                        vaadinSession, t));
            } catch (Exception ex) {
                // An exception occurred while handling an exception. Log
                // it and continue handling only the original error.
                getLogger().warn(
                        "Failed to handle an exception using request interceptors",
                        ex);
            }
            if (vaadinSession != null) {
                vaadinSession.getErrorHandler().error(new ErrorEvent(t));
            }
            // if this was an UIDL request, send UIDL back to the client
            if (HandlerHelper.isRequestType(request, RequestType.UIDL)) {
                SystemMessages ci = getSystemMessages(
                        HandlerHelper.findLocale(vaadinSession, request),
                        request);
                try {
                    writeUncachedStringResponse(response,
                            JsonConstants.JSON_CONTENT_TYPE,
                            createCriticalNotificationJSON(
                                    ci.getInternalErrorCaption(),
                                    ci.getInternalErrorMessage(), null,
                                    ci.getInternalErrorURL()));
                } catch (IOException e) {
                    // An exception occurred while writing the response. Log
                    // it and continue handling only the original error.
                    getLogger().warn(
                            "Failed to write critical notification response to the client",
                            e);
                }
            } else {
                // Re-throw other exceptions
                throw new ServiceException(t);
            }
        }

    }

    private static SessionLockScope lockForErrorHandling(VaadinSession session,
            UI failedUI) {
        if (session == null) {
            return null;
        }
        return failedUI == null ? SessionLockScope.lock(session)
                : SessionLockScope.lock(session, failedUI);
    }

    /**
     * Writes the given string as a response using the given content type.
     *
     * @param response
     *            The response reference
     * @param contentType
     *            The content type of the response
     * @param responseString
     *            The actual response
     * @throws IOException
     *             If an error occurred while writing the response
     */
    public void writeStringResponse(VaadinResponse response, String contentType,
            String responseString) throws IOException {

        response.setContentType(contentType);

        final OutputStream out = response.getOutputStream();
        final PrintWriter outWriter = new PrintWriter(
                new BufferedWriter(new OutputStreamWriter(out, UTF_8)));
        outWriter.print(responseString);
        outWriter.close();
    }

    /**
     * Writes the given string as a response with headers to prevent caching and
     * using the given content type.
     *
     * @param response
     *            The response reference
     * @param contentType
     *            The content type of the response
     * @param responseString
     *            The actual response
     * @throws IOException
     *             If an error occurred while writing the response
     */
    public void writeUncachedStringResponse(VaadinResponse response,
            String contentType, String responseString) throws IOException {
        // Response might contain sensitive information, so prevent all forms of
        // caching
        response.setNoCacheHeaders();

        writeStringResponse(response, contentType, responseString);
    }

    /**
     * Called when the session has expired and the request handling is therefore
     * aborted.
     *
     * @param request
     *            The request
     * @param response
     *            The response
     * @throws ServiceException
     *             Thrown if there was any problem handling the expiration of
     *             the session
     */
    protected void handleSessionExpired(VaadinRequest request,
            VaadinResponse response) throws ServiceException {
        for (RequestHandler handler : getRequestHandlers()) {
            if (handler instanceof SessionExpiredHandler) {
                try {
                    if (((SessionExpiredHandler) handler)
                            .handleSessionExpired(request, response)) {
                        return;
                    }
                } catch (IOException e) {
                    throw new ServiceException(
                            "Handling of session expired failed", e);
                }
            }
        }

        // No request handlers handled the request. Write a normal HTTP response

        try {
            // If there is a URL, try to redirect there
            SystemMessages systemMessages = getSystemMessages(
                    HandlerHelper.findLocale(null, request), request);
            String sessionExpiredURL = systemMessages.getSessionExpiredURL();
            if (sessionExpiredURL != null
                    && (response instanceof VaadinServletResponse)) {
                ((VaadinServletResponse) response)
                        .sendRedirect(sessionExpiredURL);
            } else {
                /*
                 * Session expired as a result of a standard http request and we
                 * have nowhere to redirect. Reloading would likely cause an
                 * endless loop. This can at least happen if refreshing a
                 * resource when the session has expired.
                 */

                // Ensure that the browser does not cache expired responses.
                // iOS 6 Safari requires this
                // (https://github.com/vaadin/framework/issues/3226)
                response.setHeader("Cache-Control", "no-cache");
                // If Content-Type is not set, browsers assume text/html and may
                // complain about the empty response body
                // (https://github.com/vaadin/framework/issues/4167)
                response.setHeader("Content-Type", "text/plain");

                response.sendError(HttpStatusCode.FORBIDDEN.getCode(),
                        "Session expired");
            }
        } catch (IOException e) {
            throw new ServiceException(e);
        }
    }

    /**
     * Creates a JSON message which, when sent to client as-is, will cause a
     * critical error to be shown with the given details.
     *
     * @param caption
     *            The caption of the error or null to omit
     * @param message
     *            The error message or null to omit
     * @param details
     *            Additional error details or null to omit
     * @param url
     *            A url to redirect to. If no other details are given then the
     *            user will be immediately redirected to this URL. Otherwise the
     *            message will be shown and the browser will redirect to the
     *            given URL only after the user acknowledges the message. If
     *            null then the browser will refresh the current page.
     * @return A JSON string to be sent to the client
     */
    public static String createCriticalNotificationJSON(String caption,
            String message, String details, String url) {
        return createCriticalNotificationJSON(caption, message, details, url,
                null);
    }

    /**
     * Creates a JSON message which, when sent to client as-is, will cause a
     * critical error to be shown with the given details.
     *
     * @param caption
     *            The caption of the error or null to omit
     * @param message
     *            The error message or null to omit
     * @param details
     *            Additional error details or null to omit
     * @param url
     *            A url to redirect to. If no other details are given then the
     *            user will be immediately redirected to this URL. Otherwise the
     *            message will be shown and the browser will redirect to the
     *            given URL only after the user acknowledges the message. If
     *            null then the browser will refresh the current page.
     * @param querySelector
     *            Query selector to find the element under which the error will
     *            be added. If the element is not found the message is not
     *            shown. If the selector is {@code null}, the body element is
     *            used.
     * @return A JSON string to be sent to the client
     * @since 2.2
     */
    public static String createCriticalNotificationJSON(String caption,
            String message, String details, String url, String querySelector) {
        try {
            ObjectNode appError = JacksonUtils.createObjectNode();
            putValueOrJsonNull(appError, "caption", caption);
            putValueOrJsonNull(appError, "url", url);
            putValueOrJsonNull(appError, "message", message);
            putValueOrJsonNull(appError, "details", details);
            putValueOrJsonNull(appError, "querySelector", querySelector);

            ObjectNode meta = JacksonUtils.createObjectNode();
            meta.set("appError", appError);

            ObjectNode json = JacksonUtils.createObjectNode();
            json.set("changes", JacksonUtils.createObjectNode());
            json.set("resources", JacksonUtils.createObjectNode());
            json.set("locales", JacksonUtils.createObjectNode());
            json.set("meta", meta);
            json.put(ApplicationConstants.SERVER_SYNC_ID, -1);
            return json.toString();
        } catch (Exception e) {
            getLogger().warn(
                    "Error creating critical notification JSON message", e);
            return JacksonUtils.createObjectNode().toString();
        }

    }

    /**
     * Creates the JSON to send to the client when the session has expired.
     *
     * @param async
     *            a boolean indicating whether the message is sent synchronously
     *            or asynchronously.
     * @return the JSON used to inform the client about a session expiration, as
     *         a string
     * @since 2.2
     */
    public static String createSessionExpiredJSON(boolean async) {
        ObjectNode json = JacksonUtils.createObjectNode();
        ObjectNode meta = JacksonUtils.createObjectNode();
        json.set("meta", meta);

        if (async) {
            meta.put(JsonConstants.META_ASYNC, true);
        }

        meta.put(JsonConstants.META_SESSION_EXPIRED, true);
        return json.toString();
    }

    /**
     * Creates the JSON to send to the client when the UI cannot be found.
     *
     * @param async
     *            a boolean indicating whether the message is sent synchronously
     *            or asynchronously.
     * @return the JSON used to inform the client that the UI cannot be found,
     *         as a string
     * @since 2.2
     */
    public static String createUINotFoundJSON(boolean async) {
        // Session Expired is technically not really the correct thing as
        // the session exists but the requested UI does not. Still we want
        // to handle it the same way on the client side.
        return createSessionExpiredJSON(async);
    }

    private static void putValueOrJsonNull(ObjectNode json, String key,
            String value) {
        if (value == null) {
            json.set(key, JacksonUtils.nullNode());
        } else {
            json.put(key, value);
        }
    }

    /**
     * Enables push if push support is available and push has not yet been
     * enabled.
     *
     * If push support is not available, a warning explaining the situation will
     * be logged at least the first time this method is invoked.
     *
     * @return <code>true</code> if push can be used; <code>false</code> if push
     *         is not available.
     */
    public boolean ensurePushAvailable() {
        if (atmosphereAvailable) {
            return true;
        } else {
            if (!pushWarningEmitted) {
                pushWarningEmitted = true;
                getLogger().warn(ATMOSPHERE_MISSING_ERROR);
            }
            return false;
        }
    }

    private static boolean checkAtmosphereSupport() {
        String rawVersion = AtmospherePushConnection.getAtmosphereVersion();
        if (rawVersion == null) {
            return false;
        }

        if (!Constants.REQUIRED_ATMOSPHERE_RUNTIME_VERSION.equals(rawVersion)) {
            getLogger().warn(INVALID_ATMOSPHERE_VERSION_WARNING,
                    new Object[] {
                            Constants.REQUIRED_ATMOSPHERE_RUNTIME_VERSION,
                            rawVersion });
        }
        return true;
    }

    /**
     * Checks whether Atmosphere is available for use.
     *
     * @return true if Atmosphere is available, false otherwise
     */
    protected boolean isAtmosphereAvailable() {
        return atmosphereAvailable;
    }

    /**
     * Checks that another {@link VaadinSession} instance is not locked. This is
     * internally used by {@link VaadinSession#accessSynchronously(Command)} and
     * {@link UI#accessSynchronously(Command)} to help avoid causing deadlocks.
     *
     * @param session
     *            the session that is being locked
     * @throws IllegalStateException
     *             if the current thread holds the lock for another session
     */
    public static void verifyNoOtherSessionLocked(VaadinSession session) {
        if (isOtherSessionLocked(session)) {
            throw new IllegalStateException(
                    "Can't access session while another session is locked by the same thread. This restriction is intended to help avoid deadlocks.");
        }
    }

    /**
     * Checks whether there might be some {@link VaadinSession} other than the
     * provided one for which the current thread holds a lock. This method might
     * not detect all cases where some other session is locked, but it should
     * cover the most typical situations.
     *
     * @param session
     *            the session that is expected to be locked
     * @return <code>true</code> if another session is also locked by the
     *         current thread; <code>false</code> if no such session was found
     */
    public static boolean isOtherSessionLocked(VaadinSession session) {
        VaadinSession otherSession = VaadinSession.getCurrent();
        if (otherSession == null || otherSession == session) {
            return false;
        }
        return otherSession.hasLock();
    }

    /**
     * Verifies that the given CSRF token (synchronizer token pattern) is valid
     * for the given UI. This is used to protect against Cross Site Request
     * Forgery attacks.
     * <p>
     * This protection is enabled by default, but it might need to be disabled
     * to allow a certain type of testing. For these cases, the check can be
     * disabled by setting the init parameter
     * <code>disable-xsrf-protection</code> to <code>true</code>.
     *
     * @param ui
     *            the UI for which the check should be done
     * @param requestToken
     *            the CSRF token provided in the request
     * @return <code>true</code> if the token is valid or if the protection is
     *         disabled; <code>false</code> if protection is enabled and the
     *         token is invalid
     * @see DeploymentConfiguration#isXsrfProtectionEnabled()
     * @since 2.0
     */
    public static boolean isCsrfTokenValid(UI ui, String requestToken) {

        if (ui.getSessionOrThrow().getService().getDeploymentConfiguration()
                .isXsrfProtectionEnabled()) {
            String uiToken = ui.getCsrfToken();

            if (uiToken == null || !MessageDigest.isEqual(
                    uiToken.getBytes(StandardCharsets.UTF_8),
                    requestToken.getBytes(StandardCharsets.UTF_8))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Implementation for {@link VaadinSession#access(Command)}. This method is
     * implemented here instead of in {@link VaadinSession} to enable overriding
     * the implementation without using a custom subclass of VaadinSession.
     *
     * @param session
     *            the vaadin session to access
     * @param command
     *            the command to run with the session locked
     * @return a future that can be used to check for task completion and to
     *         cancel the task
     * @see VaadinSession#access(Command)
     */
    public Future<Void> accessSession(VaadinSession session, Command command) {
        FutureAccess future = new FutureAccess(session, command);
        session.getPendingAccessQueue().add(future);

        ensureAccessQueuePurged(session);

        return future;
    }

    /**
     * Makes sure the pending access queue is purged for the provided session.
     * If the session is currently locked by the current thread or some other
     * thread, the queue will be purged when the session is unlocked. If the
     * lock is not held by any thread, it is acquired and the queue is purged
     * right away.
     *
     * @param session
     *            the session for which the access queue should be purged
     */
    public void ensureAccessQueuePurged(VaadinSession session) {
        /*
         * If no thread is currently holding the lock, pending changes for UIs
         * with automatic push would not be processed and pushed until the next
         * time there is a request or someone does an explicit push call.
         *
         * To remedy this, we try to get the lock at this point. If the lock is
         * currently held by another thread, we just back out as the queue will
         * get purged once it is released. If the lock is held by the current
         * thread, we just release it knowing that the queue gets purged once
         * the lock is ultimately released. If the lock is not held by any
         * thread and we acquire it, we just release it again to purge the queue
         * right away.
         */
        try {
            // tryLock() would be shorter, but it does not guarantee fairness
            if (session.getLockInstance().tryLock(0, TimeUnit.SECONDS)) {
                // unlock triggers runPendingAccessTasks
                session.unlock();
            }
        } catch (InterruptedException e) {
            // Restore the interrupted flag
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Purges the queue of pending access invocations enqueued with
     * {@link VaadinSession#access(Command)}.
     * <p>
     * This method is automatically run by the framework at appropriate
     * situations and is not intended to be used by application developers.
     *
     * @param session
     *            the vaadin session to purge the queue for
     */
    public void runPendingAccessTasks(VaadinSession session) {
        session.checkHasLock();

        if (session.getPendingAccessQueue().isEmpty()) {
            return;
        }

        FutureAccess pendingAccess;

        // Dump all current instances, not only the ones dumped by setCurrent
        Map<Class<?>, CurrentInstance> oldInstances = CurrentInstance
                .getInstances();
        try {
            while ((pendingAccess = session.getPendingAccessQueue()
                    .poll()) != null) {
                if (!pendingAccess.isCancelled()) {
                    CurrentInstance.clearAll();
                    CurrentInstance.setCurrent(session);
                    // Clear session-scoped transaction so each task gets fresh
                    // reads from shared signals instead of stale cached values
                    session.clearSessionScopedTransaction();
                    pendingAccess.run();

                    try {
                        pendingAccess.get();

                    } catch (CancellationException ignored) { // NOSONAR
                        // Ignore canceled UI access tasks exceptions and don't
                        // let it to be processed by the error handler and shown
                        // on the UI
                    } catch (Exception exception) {
                        pendingAccess.handleError(exception);
                    }
                }
            }
        } finally {
            CurrentInstance.clearAll();
            CurrentInstance.restoreInstances(oldInstances);
        }
    }

    /**
     * Adds a service destroy listener that gets notified when this service is
     * destroyed.
     * <p>
     * The listeners may be invoked in a non-deterministic order. In particular,
     * it is not guaranteed that listeners will be invoked in the order they
     * were added.
     *
     * @param listener
     *            the service destroy listener to add
     * @return a handle that can be used for removing the listener
     * @see #destroy()
     * @see ServiceDestroyListener
     */
    public Registration addServiceDestroyListener(
            ServiceDestroyListener listener) {
        return eventBus.addListener(ServiceDestroyEvent.class,
                listener::serviceDestroy);
    }

    /**
     * Called when the servlet or similar for this service is being destroyed.
     * After this method has been called, no more requests will be handled by
     * this service.
     *
     * @see #addServiceDestroyListener(ServiceDestroyListener)
     * @see jakarta.servlet.Servlet#destroy()
     */
    public void destroy() {
        destroyed = true;
        sessionsServed.clear();
        pendingSessionCloses.clear();
        uisClosedAsInactive.clear();
        ServiceDestroyEvent event = new ServiceDestroyEvent(this);
        if (defaultExecutorInUse && executor instanceof ExecutorService cast) {
            cast.shutdownNow();
            this.executor = null;
        }
        // All listeners are notified even if some of them throw; the first
        // failure is rethrown with the later ones suppressed
        AtomicReference<Exception> failure = new AtomicReference<>();
        eventBus.fireEvent(event, (destroyEvent, error) -> {
            if (!failure.compareAndSet(null, error)) {
                failure.get().addSuppressed(error);
            }
        });
        Exception error = failure.get();
        if (error instanceof RuntimeException runtimeException) {
            throw runtimeException;
        } else if (error != null) {
            throw new RuntimeException(error);
        }
    }

    /**
     * Tries to acquire default class loader and sets it as a class loader for
     * this {@link VaadinService} if found. If current security policy disallows
     * acquiring class loader instance it will log a message and re-throw
     * {@link SecurityException}
     *
     * @throws SecurityException
     *             If current security policy forbids acquiring class loader
     */
    protected void setDefaultClassLoader() {
        setClassLoader(Thread.currentThread().getContextClassLoader());
    }

    /**
     * Called when the VaadinSession should be stored.
     * <p>
     * By default stores the VaadinSession in the underlying HTTP session.
     *
     * @param session
     *            the VaadinSession to store
     * @param wrappedSession
     *            the underlying HTTP session
     */
    protected void storeSession(VaadinSession session,
            WrappedSession wrappedSession) {
        assert VaadinSession.hasLock(this, wrappedSession);
        writeToHttpSession(wrappedSession, session);
        session.refreshTransients(wrappedSession, this);
    }

    /**
     * Performs the actual write of the VaadinSession to the underlying HTTP
     * session after sanity checks have been performed.
     * <p>
     * Called by {@link #storeSession(VaadinSession, WrappedSession)}
     *
     * @param wrappedSession
     *            the underlying HTTP session
     * @param session
     *            the VaadinSession to store
     */
    protected void writeToHttpSession(WrappedSession wrappedSession,
            VaadinSession session) {
        wrappedSession.setAttribute(getSessionAttributeName(), session);
    }

    /**
     * Called when the VaadinSession should be loaded from the underlying HTTP
     * session.
     *
     * @param wrappedSession
     *            the underlying HTTP session
     * @return the VaadinSession in the HTTP session or null if not found
     */
    protected VaadinSession loadSession(WrappedSession wrappedSession) {
        assert VaadinSession.hasLock(this, wrappedSession);

        VaadinSession vaadinSession = readFromHttpSession(wrappedSession);
        if (vaadinSession == null) {
            return null;
        }
        vaadinSession.refreshTransients(wrappedSession, this);
        return vaadinSession;
    }

    /**
     * Performs the actual read of the VaadinSession from the underlying HTTP
     * session after sanity checks have been performed.
     * <p>
     * If a VaadinSession that was ignored during serialization is found, it is
     * removed from the session and {@code null} is returned so a new, proper
     * session can be created.
     * <p>
     * Called by {@link #loadSession(WrappedSession)}.
     *
     * @param wrappedSession
     *            the underlying HTTP session
     * @return the VaadinSession or null if no session was found
     */
    protected VaadinSession readFromHttpSession(WrappedSession wrappedSession) {
        VaadinSession session = (VaadinSession) wrappedSession
                .getAttribute(getSessionAttributeName());
        return session;
    }

    /**
     * Called when the VaadinSession should be removed from the underlying HTTP
     * session.
     *
     * @param wrappedSession
     *            the underlying HTTP session
     */
    public void removeSession(WrappedSession wrappedSession) {
        assert VaadinSession.hasLock(this, wrappedSession);
        removeFromHttpSession(wrappedSession);
    }

    /**
     * Performs the actual removal of the VaadinSession from the underlying HTTP
     * session after sanity checks have been performed.
     *
     * @param wrappedSession
     *            the underlying HTTP session
     */
    protected void removeFromHttpSession(WrappedSession wrappedSession) {
        VaadinSession vaadinSession = readFromHttpSession(wrappedSession);
        if (vaadinSession != null) {
            // mark Vaadin session as closed explicitly (opposite to closing as
            // a result of invalidated HTTP session)
            vaadinSession.sessionClosedExplicitly = true;
        }
        wrappedSession.removeAttribute(getSessionAttributeName());

    }

    /**
     * Returns the name used for storing the VaadinSession in the underlying
     * HTTP session.
     *
     * @return the attribute name used for storing the VaadinSession
     */
    protected String getSessionAttributeName() {
        return VaadinSession.class.getName() + "." + getServiceName();
    }

    /**
     * Gets the router used for UIs served by this service.
     *
     * @return the router, not <code>null</code>
     */
    public Router getRouter() {
        return router;
    }

    /**
     * Fire UI initialization event to all registered {@link UIInitListener}s.
     *
     * @param ui
     *            the initialized {@link UI}
     * @deprecated fire a {@link UIInitEvent} through {@link #getEventBus()}
     *             instead
     */
    @Deprecated(since = "25.3", forRemoval = true)
    public void fireUIInitListeners(UI ui) {
        eventBus.fireEvent(new UIInitEvent(ui, this));
    }

    /**
     * Returns a URL to the static resource at the given URI or null if no file
     * found. The path must start with a {@code /} character for servlet-based
     * implementations, as required by the Jakarta Servlet specification for
     * {@code ServletContext.getResource()}.
     *
     * @param url
     *            the URL for the resource, must start with {@code /}
     * @return the resource located at the named path, or <code>null</code> if
     *         there is no resource at that path
     */
    public abstract URL getStaticResource(String url);

    /**
     * Returns a URL to the resource at the given Vaadin URI.
     *
     * @param url
     *            the untranslated Vaadin URL for the resource
     * @return the resource located at the named path, or <code>null</code> if
     *         there is no resource at that path
     * @since 3.0
     */
    public abstract URL getResource(String url);

    /**
     * Opens a stream to to the resource at the given Vaadin URI.
     *
     * @param url
     *            the untranslated Vaadin URL for the resource
     * @return a stream for the resource or <code>null</code> if no resource
     *         exists at the specified path
     * @since 3.0
     */
    public abstract InputStream getResourceAsStream(String url);

    /**
     * Checks if a resource is available at the given Vaadin URI.
     *
     * @param url
     *            the untranslated Vaadin URL for the resource
     * @return <code>true</code> if a resource is found and can be read using
     *         {@link #getResourceAsStream(String)}, <code>false</code> if it is
     *         not found
     * @since 3.0
     */
    public boolean isResourceAvailable(String url) {
        return getResource(url) != null;
    }

    /**
     * Resolves the given {@code url} resource to be useful for
     * {@link #getResource(String)} and {@link #getResourceAsStream(String)}.
     *
     * @param url
     *            the resource to resolve, not <code>null</code>
     * @return the resolved URL or the same as the input url if no translation
     *         was performed
     * @since 3.0
     */
    public abstract String resolveResource(String url);

    /**
     * Constructs {@link VaadinContext} for this service.
     *
     * This method will be called only once, upon first call to
     * {@link #getContext()}.
     *
     * @return Context. This may never be {@code null}.
     * @since 2.0
     */
    protected abstract VaadinContext constructVaadinContext();

    /**
     * Returns {@link VaadinContext} for this service.
     *
     * @return A non-null context instance.
     * @since 2.0
     */
    public VaadinContext getContext() {
        if (vaadinContext == null) {
            vaadinContext = constructVaadinContext();
        }
        return vaadinContext;
    }

    /**
     * Executes a {@code runnable} with a {@link VaadinService} available in the
     * {@link CurrentInstance} context.
     *
     * @param runnable
     *            command to execute
     */

    private void runWithServiceContext(Runnable runnable) {
        setCurrent(this);
        try {
            runnable.run();
        } finally {
            setCurrent(null);
        }
    }

    /**
     * Get the predicate for including the initial Uidl fragment in the
     * bootstrap page.
     * <p>
     * By default it returns an instance that instruct to include the fragment
     * in the case
     *
     * @return a non-null instance.
     * @since 3.0
     */
    public BootstrapInitialPredicate getBootstrapInitialPredicate() {
        if (bootstrapInitialPredicate == null) {
            bootstrapInitialPredicate = request -> getDeploymentConfiguration()
                    .isEagerServerLoad();
        }
        return bootstrapInitialPredicate;
    }

    /**
     * Set the predicate that decides whether to include the initial Uidl
     * fragment in the bootstrap page.
     *
     * @param bootstrapInitialPredicate
     *            the predicate.
     * @since 3.0
     */
    public void setBootstrapInitialPredicate(
            BootstrapInitialPredicate bootstrapInitialPredicate) {
        this.bootstrapInitialPredicate = bootstrapInitialPredicate;
    }

    /**
     * Get the predicate for testing whether the request has a valid URL for
     * rendering the bootstrap page.
     * <p>
     * By default it returns an instance that returns true for all requests.
     *
     * @return a non-null instance.
     * @since 3.0
     */
    public BootstrapUrlPredicate getBootstrapUrlPredicate() {
        if (bootstrapUrlPredicate == null) {
            bootstrapUrlPredicate = request -> true;
        }
        return bootstrapUrlPredicate;
    }

    /**
     * Set the predicate that decides whether the request has a valid URL for
     * rendering the bootstrap page.
     *
     * @param bootstrapUrlPredicate
     *            the predicate.
     * @since 3.0
     */
    public void setBootstrapUrlPredicate(
            BootstrapUrlPredicate bootstrapUrlPredicate) {
        this.bootstrapUrlPredicate = bootstrapUrlPredicate;
    }

    /**
     * Get the name of the CSRF Token attribute in HTTP session.
     *
     * @return the attribute name string
     * @since 3.0
     */
    public static String getCsrfTokenAttributeName() {
        return VaadinSession.class.getName() + "."
                + ApplicationConstants.CSRF_TOKEN;
    }

    private void doSetClassLoader() {
        final String classLoaderName = getDeploymentConfiguration() == null
                ? null
                : getDeploymentConfiguration().getClassLoaderName();
        if (classLoaderName != null) {
            try {
                final Class<?> classLoaderClass = getClass().getClassLoader()
                        .loadClass(classLoaderName);
                final Constructor<?> c = classLoaderClass
                        .getConstructor(ClassLoader.class);
                setClassLoader((ClassLoader) c.newInstance(
                        new Object[] { getClass().getClassLoader() }));
            } catch (final Exception e) {
                throw new RuntimeException(
                        "Could not find specified class loader: "
                                + classLoaderName,
                        e);
            }
        }

        if (getClassLoader() == null) {
            setDefaultClassLoader();
        }
    }

    // Tries to get VaadinSession to make it available during
    // VaadinRequestInterceptor.requestStart call
    static class VaadinSessionOnRequestStartInterceptorWrapper
            implements VaadinRequestInterceptor {

        final VaadinRequestInterceptor delegate;

        public VaadinSessionOnRequestStartInterceptorWrapper(
                VaadinRequestInterceptor delegate) {
            this.delegate = delegate;
        }

        @Override
        public void requestStart(VaadinRequest request,
                VaadinResponse response) {
            VaadinSession session = Optional
                    .ofNullable(request.getWrappedSession(false))
                    .map(request.getService()::loadSession).orElse(null);

            if (session != null) {
                session.getLockInstance().lock();
                VaadinSession.setCurrent(session);
            }
            try {
                delegate.requestStart(request, response);
            } finally {
                if (session != null) {
                    session.getLockInstance().unlock();
                }
                VaadinSession.setCurrent(null);
            }

        }

        @Override
        public void handleException(VaadinRequest request,
                VaadinResponse response, VaadinSession vaadinSession,
                Exception t) {
            delegate.handleException(request, response, vaadinSession, t);
        }

        @Override
        public void requestEnd(VaadinRequest request, VaadinResponse response,
                VaadinSession session) {
            delegate.requestEnd(request, response, session);
        }
    }
}
