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
import java.io.InputStream;
import java.io.Serializable;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Composite;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.DependencyList;
import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.internal.ConstantPool;
import com.vaadin.flow.internal.ConstantPoolKey;
import com.vaadin.flow.internal.CssBundler;
import com.vaadin.flow.internal.JacksonCodec;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.ResourceContentHash;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.internal.StringUtil;
import com.vaadin.flow.internal.UrlUtil;
import com.vaadin.flow.internal.change.NodeAttachChange;
import com.vaadin.flow.internal.change.NodeChange;
import com.vaadin.flow.internal.nodefeature.ComponentMapping;
import com.vaadin.flow.internal.nodefeature.ReturnChannelMap;
import com.vaadin.flow.internal.nodefeature.ReturnChannelRegistration;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.server.DependencyFilter;
import com.vaadin.flow.server.SystemMessages;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.shared.ui.Dependency;
import com.vaadin.flow.shared.ui.LoadMode;

/**
 * Serializes pending server-side changes to UI state to JSON. This includes
 * shared state, client RPC invocations, connector hierarchy changes, connector
 * type information among others.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class UidlWriter implements Serializable {
    private static final String COULD_NOT_READ_URL_CONTENTS_ERROR_MESSAGE = "Could not read url %s contents";

    /**
     * Provides context information for the resolve operations.
     */
    public static class ResolveContext implements Serializable {
        private final VaadinService service;

        /**
         * Creates a new context.
         *
         * @param service
         *            the service which is resolving
         * @since 25.0
         */
        public ResolveContext(VaadinService service) {
            this.service = Objects.requireNonNull(service);
        }

        /**
         * Gets the related Vaadin service.
         *
         * @return the service
         */
        public VaadinService getService() {
            return service;
        }

    }

    /**
     * Creates a JSON object containing all pending changes to the given UI.
     *
     * @param ui
     *            The {@link UI} whose changes to write
     * @param async
     *            True if this message is sent by the server asynchronously,
     *            false if it is a response to a client message
     * @param resync
     *            True iff the client should be asked to resynchronize
     * @return JSON object containing the UIDL response, or a session expired
     *         message if running the pending access tasks of the session
     *         removed the UI from it, as destroying the session does
     * @since 2.1
     */
    public ObjectNode createUidl(UI ui, boolean async, boolean resync) {
        ObjectNode response = JacksonUtils.createObjectNode();

        UIInternals uiInternals = ui.getInternals();

        VaadinSession session = ui.getSessionOrThrow();
        VaadinService service = session.getService();

        // Purge pending access calls as they might produce additional changes
        // to write out
        service.runPendingAccessTasks(session);

        if (ui.getSession() == null) {
            // A pending task destroyed the session and removed the UI from it,
            // e.g. because another thread invalidated the HTTP session while
            // this request held the session lock
            return JacksonUtils
                    .readTree(VaadinService.createSessionExpiredJSON(async));
        }

        // Paints components
        getLogger().debug("* Creating response to client");

        if (resync) {
            response.put(ApplicationConstants.RESYNCHRONIZE_ID, true);
        }
        int nextClientToServerMessageId = uiInternals
                .getLastProcessedClientToServerId() + 1;
        response.put(ApplicationConstants.CLIENT_TO_SERVER_ID,
                nextClientToServerMessageId);

        SystemMessages messages = service.getSystemMessages(ui.getLocale(),
                null);

        ObjectNode meta = new MetadataWriter().createMetadata(ui, false, async,
                messages);

        ArrayNode stateChanges = JacksonUtils.createArrayNode();

        encodeChanges(ui, stateChanges);

        // Read after encodeChanges so that a request made in a
        // beforeClientResponse callback applies to this response
        if (uiInternals.isViewTransitionRequested()) {
            meta.put(JsonConstants.META_VIEW_TRANSITION, true);
            uiInternals.setViewTransitionRequested(false);
        }
        if (!JacksonUtils.getKeys(meta).isEmpty()) {
            response.set("meta", meta);
        }

        populateDependencies(response, uiInternals.getDependencyList(),
                new ResolveContext(service));

        // Add stylesheet removals to response
        Set<String> stylesheetRemovals = uiInternals
                .getPendingStyleSheetRemovals();
        if (!stylesheetRemovals.isEmpty()) {
            ArrayNode removals = JacksonUtils.createArrayNode();
            stylesheetRemovals.forEach(removals::add);
            response.set("stylesheetRemovals", removals);
            uiInternals.clearPendingStyleSheetRemovals();
        }

        if (!stateChanges.isEmpty()) {
            response.set("changes", stateChanges);
        }

        List<PendingJavaScriptInvocation> executeJavaScriptList = uiInternals
                .dumpPendingJavaScriptInvocations();
        if (!executeJavaScriptList.isEmpty()) {
            response.set(JsonConstants.UIDL_KEY_EXECUTE,
                    encodeExecuteJavaScriptList(executeJavaScriptList,
                            uiInternals.getConstantPool(),
                            service.getDeploymentConfiguration()));
        }
        // Dumped after the invocations are encoded, since what each of them
        // runs is a constant of this response
        if (uiInternals.getConstantPool().hasNewConstants()) {
            response.set("constants",
                    uiInternals.getConstantPool().dumpConstants());
        }
        if (service.getDeploymentConfiguration().isRequestTiming()) {
            response.set("timings", createPerformanceData(ui));
        }

        // Get serverSyncId after all changes has been computed, as push may
        // have been invoked, thus incrementing the counter.
        // This way the client will receive messages in the correct order
        int syncId = service.getDeploymentConfiguration().isSyncIdCheckEnabled()
                ? uiInternals.getServerSyncId()
                : -1;
        response.put(ApplicationConstants.SERVER_SYNC_ID, syncId);
        uiInternals.incrementServerId();
        return response;
    }

    /**
     * Creates a JSON object containing all pending changes to the given UI.
     *
     * @param ui
     *            The {@link UI} whose changes to write
     * @param async
     *            True if this message is sent by the server asynchronously,
     *            false if it is a response to a client message.
     * @return JSON object containing the UIDL response, or a session expired
     *         message if running the pending access tasks of the session
     *         removed the UI from it, as destroying the session does
     */
    public ObjectNode createUidl(UI ui, boolean async) {
        return createUidl(ui, async, false);
    }

    private static void populateDependencies(ObjectNode response,
            DependencyList dependencyList, ResolveContext context) {
        Collection<Dependency> pendingSendToClient = dependencyList
                .getPendingSendToClient();

        for (DependencyFilter filter : context.getService()
                .getDependencyFilters()) {
            pendingSendToClient = filter.filter(
                    new ArrayList<>(pendingSendToClient), context.getService());
        }

        if (!pendingSendToClient.isEmpty()) {
            groupDependenciesByLoadMode(pendingSendToClient, context)
                    .forEach((loadMode, dependencies) -> response
                            .set(loadMode.name(), dependencies));
        }
        dependencyList.clearPendingSendToClient();
    }

    private static Map<LoadMode, ArrayNode> groupDependenciesByLoadMode(
            Collection<Dependency> dependencies, ResolveContext context) {
        Map<LoadMode, ArrayNode> result = new EnumMap<>(LoadMode.class);
        dependencies
                .forEach(dependency -> result.merge(dependency.getLoadMode(),
                        JacksonUtils.createArray(
                                dependencyToJson(dependency, context)),
                        JacksonUtils.asArray().combiner()));
        return result;
    }

    private static ObjectNode dependencyToJson(Dependency dependency,
            ResolveContext context) {
        ObjectNode dependencyJson = JacksonUtils.getMapper()
                .valueToTree(dependency);
        JsonNode encodedDynamicImport = dependency.getEncodedDynamicImport();
        if (encodedDynamicImport != null) {
            // Sent as the function value rather than the string that keys it,
            // so the client decodes it instead of compiling an expression
            dependencyJson.set(Dependency.KEY_URL, encodedDynamicImport);
        } else if (dependency.getLoadMode() == LoadMode.INLINE) {
            String contents = getDependencyContents(dependency.getUrl(),
                    context);
            if (dependency.getLayer() != null) {
                try {
                    contents = CssBundler.wrapInLayer(contents,
                            dependency.getLayer());
                } catch (IllegalArgumentException e) {
                    throw new IllegalStateException("Cannot inline '"
                            + dependency.getUrl() + "': " + e.getMessage(), e);
                }
            }
            dependencyJson.put(Dependency.KEY_CONTENTS, contents);
            dependencyJson.remove(Dependency.KEY_URL);
        } else if (dependency.getType() == Dependency.Type.STYLESHEET && context
                .getService().getDeploymentConfiguration().isProductionMode()) {
            String hash = ResourceContentHash
                    .getContentHash(context.getService(), dependency.getUrl());
            dependencyJson.put(Dependency.KEY_URL,
                    UrlUtil.appendQueryParameter(dependency.getUrl(),
                            ApplicationConstants.CONTENT_HASH_PARAMETER, hash));
        }
        return dependencyJson;
    }

    private static String getDependencyContents(String url,
            ResolveContext context) {
        try (InputStream inlineResourceStream = getInlineResourceStream(url,
                context)) {
            return StringUtil.toUTF8String(inlineResourceStream);
        } catch (IOException e) {
            throw new IllegalStateException(String
                    .format(COULD_NOT_READ_URL_CONTENTS_ERROR_MESSAGE, url), e);
        }
    }

    private static InputStream getInlineResourceStream(String url,
            ResolveContext context) {
        VaadinService service = context.getService();
        InputStream stream = service.getResourceAsStream(url);

        if (stream == null) {
            String resolvedPath = service.resolveResource(url);
            getLogger().warn("The path '{}' for inline resource "
                    + "has been resolved to '{}'. "
                    + "But resource is not available via the servlet context. "
                    + "Trying to load '{}' as a URL", url, resolvedPath, url);
            try {
                stream = new URL(url).openConnection().getInputStream();
            } catch (MalformedURLException exception) {
                throw new IllegalStateException(String.format(
                        "The path '%s' is not a valid URL. "
                                + "Unable to fetch a resource addressed by it.",
                        url), exception);
            } catch (IOException e) {
                throw new IllegalStateException(String.format(
                        COULD_NOT_READ_URL_CONTENTS_ERROR_MESSAGE, url), e);
            }
        } else if (getLogger().isDebugEnabled()) {
            String resolvedPath = service.resolveResource(url);
            getLogger().debug(
                    "The path '{}' for inline resource has been successfully "
                            + "resolved to resource URL '{}'",
                    url, resolvedPath);
        }

        return stream;
    }

    // non-private for testing purposes
    static ArrayNode encodeExecuteJavaScriptList(
            List<PendingJavaScriptInvocation> executeJavaScriptList,
            ConstantPool constantPool, DeploymentConfiguration configuration) {
        return executeJavaScriptList.stream()
                .map(invocation -> encodeExecuteJavaScript(invocation,
                        constantPool, configuration))
                .collect(JacksonUtils.asArray());
    }

    private static ReturnChannelRegistration createReturnValueChannel(
            StateNode owner, List<ReturnChannelRegistration> registrations,
            SerializableConsumer<JsonNode> action) {
        ReturnChannelRegistration channel = owner
                .getFeature(ReturnChannelMap.class)
                .registerChannel(arguments -> {
                    registrations.forEach(ReturnChannelRegistration::remove);

                    action.accept(arguments.get(0));
                });

        registrations.add(channel);

        return channel;
    }

    private static ArrayNode encodeExecuteJavaScript(
            PendingJavaScriptInvocation invocation, ConstantPool constantPool,
            DeploymentConfiguration configuration) {
        JsCall jsCall = invocation.getInvocation().getJsCall();
        List<Object> parametersList = invocation.getInvocation()
                .getParameters();
        String expression;
        if (jsCall == null) {
            expression = invocation.getInvocation().getExpression();
        } else if (JsDefinitionProxy.isSentAsExpression(jsCall,
                configuration)) {
            JsFunction context = invocation.getInvocation().getContext();
            if (context != null) {
                parametersList = withContext(parametersList, context);
            }
            expression = wrapDeclaredExpression(jsCall, context != null);
        } else {
            return encodeJsCall(invocation, jsCall, constantPool);
        }

        Stream<Object> parameters = parametersList.stream();

        if (invocation.isSubscribed()) {
            StateNode owner = invocation.getOwner();

            List<ReturnChannelRegistration> channels = new ArrayList<>();

            ReturnChannelRegistration successChannel = createReturnValueChannel(
                    owner, channels, invocation::complete);
            ReturnChannelRegistration errorChannel = createReturnValueChannel(
                    owner, channels, invocation::completeExceptionally);

            // Inject both channels as new parameters
            parameters = Stream.concat(parameters,
                    Stream.of(successChannel, errorChannel));
            int successIndex = parametersList.size();
            int errorIndex = successIndex + 1;

            /*
             * Run the original expression wrapped in a function to capture any
             * return statement. Pass the return value through Promise.resolve
             * which resolves regular values immediately and waits for thenable
             * values. Call either of the handlers once the promise completes.
             * If the expression throws synchronously, run the error handler.
             */
            //@formatter:off
            expression =
                  "try{"
                +   "Promise.resolve((async function(){"
                +     expression
                +   "})()).then($"+successIndex+",function(error){$"+errorIndex+"(''+error)})"
                + "}catch(error){"
                +   "$"+errorIndex+"(''+error)"
                + "}";
            //@formatter:on
        }

        // [argument1, argument2, ..., what to run]
        return Stream
                .concat(parameters.map(JacksonCodec::encodeWithTypeInfo),
                        Stream.of(
                                constantOf(JacksonUtils.createNode(expression),
                                        constantPool)))
                .collect(JacksonUtils.asArray());
    }

    /**
     * Wraps the JavaScript that a call of a JavaScript definition declares in
     * the function that the build would generate for it, applied to the
     * parameters the call is sent with: the arguments of the call, the last
     * ones collected into an array for a variadic method, and then the element
     * that is <code>this</code>. The script runs as strict code, like the
     * module the build generates the function in. The JavaScript of a
     * {@link JsStringFallback} interface also sees the element as the parameter
     * after the arguments of its method, as the string it stands in for does.
     * <p>
     * A call with a context function carries that function right before the
     * element, as {@link #encodeJsCall} sends it. The script then runs the
     * JavaScript on what the function resolves from the element instead, and
     * fails if that is <code>null</code> or <code>undefined</code>, as the
     * client does for a call of a bundled function.
     */
    private static String wrapDeclaredExpression(JsCall call,
            boolean resolvesContext) {
        int lastParameter = call.arguments().size() - 1;
        String parameters = IntStream.rangeClosed(0, lastParameter)
                .mapToObj(index -> (call.isVariadic() && index == lastParameter
                        ? "...$"
                        : "$") + index)
                .collect(Collectors.joining(", "));
        int argumentCount = call.flattenArguments().size();
        String arguments = IntStream.range(0, argumentCount)
                .mapToObj(index -> "$" + index)
                .collect(Collectors.joining(", "));
        // On lines of its own, so that a trailing line comment in the
        // JavaScript does not swallow the closing brace
        // A call is never a snippet, so every call of a fallback interface
        // stands in for a string
        String body = call.definitionType()
                .isAnnotationPresent(JsStringFallback.class)
                        ? String.join("\n",
                                JsStringFallbacks.stringFallbackBody(
                                        call.getExpression(),
                                        call.arguments().size()))
                        : call.getExpression();
        // Strict like the module the build generates the function in, so that
        // this is null rather than the window for a call without an element.
        // The directive opens the script, since a function with a rest
        // parameter can not have one of its own.
        String thisArg = "$" + argumentCount;
        String resolveContext = "";
        if (resolvesContext) {
            thisArg = "$context";
            resolveContext = "const $context = $" + argumentCount + "($"
                    + (argumentCount + 1) + ");\n"
                    + "if ($context === null || $context === undefined) {\n"
                    + "throw new Error(\"The context function returned \" + $context + \", so there is nothing to run it on\");\n"
                    + "}\n";
        }
        return "\"use strict\";\n" + resolveContext + "return (async function ("
                + parameters + ") {\n" + body + "\n}).apply(" + thisArg + ", ["
                + arguments + "])";
    }

    /**
     * Adds a context function to the parameters of a call right before the
     * element, which is the last parameter.
     */
    private static List<Object> withContext(List<Object> parameters,
            JsFunction context) {
        List<Object> withContext = new ArrayList<>(parameters);
        // Ahead of the element rather than after it, so the last parameter
        // of a call that is not subscribed to is still never a function,
        // which the client relies on to find the error channel
        withContext.add(withContext.size() - 1, context);
        return withContext;
    }

    /**
     * Registers what an invocation runs with the constant pool and answers with
     * what names it in the invocation.
     * <p>
     * An expression is then sent once per session rather than with every
     * invocation that runs it, and the target of an invocation of declared
     * JavaScript is a constant like any other. The two kinds of invocation look
     * the same on the wire, and the client reads what to run out of the pool
     * either way.
     */
    private static JsonNode constantOf(JsonNode whatToRun,
            ConstantPool constantPool) {
        return JacksonUtils.createNode(
                constantPool.getConstantId(new ConstantPoolKey(whatToRun)));
    }

    /**
     * Encodes a call made through a JavaScript definition as
     * <code>[argument1, ..., context, element, successChannel, errorChannel, function]</code>,
     * where the trailing constant names the function to run rather than
     * carrying JavaScript. The constant is an object naming the function, which
     * is what tells it apart from the constant of an invocation that runs an
     * expression, a string. The function is named by a hash of the JavaScript
     * it runs, so no expression is sent, nothing is compiled in the browser,
     * and what declared the JavaScript in Java stays on the server.
     * <p>
     * The parameters are the arguments of the call, then the element to apply
     * the function to. A call with a context function, which resolves what to
     * apply it to from the element, carries that function right before the
     * element and says so in the constant. The two return value channels follow
     * when the call is subscribed to. The client reads them the other way
     * around: the function it looks up takes the arguments, so what follows
     * them is the context function if the constant says so, the element, and
     * the channels, if any. A function that collects a variable number of
     * arguments into a rest parameter does not report them in its length, so
     * such a call carries how many arguments it has for the client to split the
     * parameters by.
     */
    private static ArrayNode encodeJsCall(
            PendingJavaScriptInvocation invocation, JsCall call,
            ConstantPool constantPool) {
        List<Object> invocationParameters = invocation.getInvocation()
                .getParameters();
        JsFunction context = invocation.getInvocation().getContext();
        if (context != null) {
            invocationParameters = withContext(invocationParameters, context);
        }
        Stream<Object> parameters = invocationParameters.stream();

        if (invocation.isSubscribed()) {
            StateNode owner = invocation.getOwner();
            List<ReturnChannelRegistration> channels = new ArrayList<>();

            ReturnChannelRegistration successChannel = createReturnValueChannel(
                    owner, channels, invocation::complete);
            ReturnChannelRegistration errorChannel = createReturnValueChannel(
                    owner, channels, invocation::completeExceptionally);

            parameters = Stream.concat(parameters,
                    Stream.of(successChannel, errorChannel));
        }

        return Stream.concat(parameters.map(JacksonCodec::encodeWithTypeInfo),
                Stream.of(constantOf(
                        encodeFunctionReference(call, context != null),
                        constantPool)))
                .collect(JacksonUtils.asArray());
    }

    /**
     * Encodes the reference to the function of the bundle that the given call
     * runs: an object naming the function, and for a variadic call how many
     * arguments it carries. An invocation of declared JavaScript sends this in
     * place of an expression, through the constant pool like any other value an
     * invocation runs, and the client tells the two apart by this being an
     * object rather than a string.
     * <p>
     * Package private for {@link UidlRequestHandler}, which recognizes the
     * router's push state by the constant this is sent as.
     *
     * @param call
     *            the call to reference the function of, not <code>null</code>
     * @return the reference, not <code>null</code>
     */
    static ObjectNode encodeFunctionReference(JsCall call) {
        return encodeFunctionReference(call, false);
    }

    private static ObjectNode encodeFunctionReference(JsCall call,
            boolean resolvesContext) {
        ObjectNode reference = JacksonUtils.createObjectNode();
        reference.put(JsonConstants.UIDL_KEY_JS_FUNCTION, call.getFunctionId());
        if (call.isVariadic()) {
            reference.put(JsonConstants.UIDL_KEY_JS_ARGUMENT_COUNT,
                    call.flattenArguments().size());
        }
        if (resolvesContext) {
            reference.put(JsonConstants.UIDL_KEY_JS_CONTEXT, true);
        }
        return reference;
    }

    /**
     * Encodes the state tree changes of the given UI. The executions registered
     * at
     * {@link StateTree#beforeClientResponse(com.vaadin.flow.internal.StateNode, com.vaadin.flow.function.SerializableConsumer)}
     * at evaluated before the changes are encoded.
     *
     * @param ui
     *            the UI
     * @param stateChanges
     *            a JSON array to put state changes into
     * @see StateTree#runExecutionsBeforeClientResponse()
     */
    private void encodeChanges(UI ui, ArrayNode stateChanges) {
        UIInternals uiInternals = ui.getInternals();
        StateTree stateTree = uiInternals.getStateTree();

        stateTree.runExecutionsBeforeClientResponse();

        Set<Class<? extends Component>> componentsWithDependencies = new LinkedHashSet<>();
        Consumer<NodeChange> changesCollector = change -> {
            if (attachesComponent(change)) {
                ComponentMapping.getComponent(change.getNode())
                        .ifPresent(component -> addComponentHierarchy(ui,
                                componentsWithDependencies, component));
            }

            // Encode the actual change
            stateChanges.add(change.toJson(uiInternals.getConstantPool()));
        };
        // A collectChanges round may add additional changes that needs to be
        // collected.
        // For example NodeList.generateChangesFromEmpty adds a ListClearChange
        // in case of remove has been invoked previously
        // Usually, at most 2 rounds should be necessary, so stop checking after
        // five attempts to avoid infinite loops in case of bugs.
        int attempts = 5;
        while (stateTree.hasDirtyNodes() && attempts-- > 0) {
            stateTree.collectChanges(changesCollector);
        }
        if (stateTree.hasDirtyNodes()) {
            getLogger().warn("UI still dirty after collecting changes, "
                    + "this should not happen and may cause unexpected PUSH invocation.");
        }

        componentsWithDependencies
                .forEach(uiInternals::addComponentDependencies);
    }

    private static boolean attachesComponent(NodeChange change) {
        return change instanceof NodeAttachChange
                && change.getNode().hasFeature(ComponentMapping.class);
    }

    private void addComponentHierarchy(UI ui,
            Set<Class<? extends Component>> hierarchyStorage,
            Component component) {
        hierarchyStorage.add(component.getClass());
        if (component instanceof Composite) {
            addComponentHierarchy(ui, hierarchyStorage,
                    ((Composite<?>) component).getContent());
        }
    }

    /**
     * Adds the performance timing data (used by TestBench 3) to the UIDL
     * response.
     */
    private ArrayNode createPerformanceData(UI ui) {
        ArrayNode timings = JacksonUtils.createArrayNode();
        timings.add(ui.getSessionOrThrow().getCumulativeRequestDuration());
        timings.add(ui.getSessionOrThrow().getLastRequestDuration());
        return timings;
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(UidlWriter.class.getName());
    }
}
