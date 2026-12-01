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
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.internal.StateNode;
import com.vaadin.flow.internal.StateTree;
import com.vaadin.flow.internal.UrlUtil;
import com.vaadin.flow.internal.streams.ActiveTransfer;
import com.vaadin.flow.server.AbstractStreamResource;
import com.vaadin.flow.server.ErrorEvent;
import com.vaadin.flow.server.HttpStatusCode;
import com.vaadin.flow.server.RequestHandler;
import com.vaadin.flow.server.StreamReceiver;
import com.vaadin.flow.server.StreamResource;
import com.vaadin.flow.server.StreamResourceRegistry;
import com.vaadin.flow.server.UploadException;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.streams.DownloadDisposition;
import com.vaadin.flow.server.streams.UploadHandler;
import com.vaadin.flow.shared.Registration;

import static com.vaadin.flow.server.Constants.DEFAULT_FILE_COUNT_MAX;
import static com.vaadin.flow.server.Constants.DEFAULT_FILE_SIZE_MAX;
import static com.vaadin.flow.server.Constants.DEFAULT_REQUEST_SIZE_MAX;

/**
 * Handles {@link StreamResource} and {@link StreamReceiver} instances
 * registered in {@link VaadinSession}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class StreamRequestHandler implements RequestHandler {

    private static final char PATH_SEPARATOR = '/';

    /**
     * Dynamic resource URI prefix.
     * 
     * @since 4.0
     */
    public static final String DYN_RES_PREFIX = "VAADIN/dynamic/resource/";

    /**
     * The request attribute that carries the
     * {@link com.vaadin.flow.server.streams.DownloadDisposition} of the
     * resource that is served, for the download event to read.
     * 
     * @since 25.4
     */
    public static final String DISPOSITION_REQUEST_ATTRIBUTE = DownloadDisposition.class
            .getName();

    private final StreamResourceHandler resourceHandler = new StreamResourceHandler();
    private final StreamReceiverHandler receiverHandler;

    /**
     * Create a new stream request handler with the default
     * StreamReceiverHandler.
     */
    public StreamRequestHandler() {
        this(new StreamReceiverHandler());
    }

    protected StreamRequestHandler(StreamReceiverHandler receiverHandler) {
        receiverHandler.setRequestSizeMax(getRequestSizeMax());
        receiverHandler.setFileSizeMax(getFileSizeMax());
        receiverHandler.setFileCountMax(getFileCountMax());
        this.receiverHandler = receiverHandler;
    }

    @Override
    public boolean handleRequest(VaadinSession session, VaadinRequest request,
            VaadinResponse response) throws IOException {

        String pathInfo = request.getPathInfo();
        if (pathInfo == null) {
            return false;
        }
        // remove leading '/'
        assert pathInfo.startsWith(Character.toString(PATH_SEPARATOR));
        pathInfo = pathInfo.substring(1);

        if (!pathInfo.startsWith(DYN_RES_PREFIX)) {
            return false;
        }

        Optional<AbstractStreamResource> abstractStreamResource;
        session.lock();
        try {
            abstractStreamResource = StreamRequestHandler.getPathUri(pathInfo)
                    .flatMap(session.getResourceRegistry()::getResource);
            if (abstractStreamResource.isEmpty()) {
                response.sendError(HttpStatusCode.NOT_FOUND.getCode(),
                        "Resource is not found for path=" + pathInfo);
                return true;
            }
        } finally {
            session.unlock();
        }

        AbstractStreamResource resource = abstractStreamResource.get();
        if (resource instanceof StreamResourceRegistry.ElementStreamResource elementRequest) {
            callElementResourceHandler(session, request, response,
                    elementRequest, pathInfo);
        } else if (resource instanceof StreamResource) {
            resourceHandler.handleRequest(session, request, response,
                    (StreamResource) resource);
        } else if (resource instanceof StreamReceiver streamReceiver) {
            PathData parts = parsePath(pathInfo);

            receiverHandler.handleRequest(session, request, response,
                    streamReceiver, parts.UIid, parts.securityKey);
        } else {
            getLogger().warn("Received unknown stream resource.");
        }
        return true;
    }

    private void callElementResourceHandler(VaadinSession session,
            VaadinRequest request, VaadinResponse response,
            StreamResourceRegistry.ElementStreamResource elementRequest,
            String pathInfo) throws IOException {
        Element owner = elementRequest.getOwner();
        StateNode node = owner.getNode();

        PathData parts = parsePath(pathInfo);
        ActiveTransfer transfer = new ActiveTransfer(pathInfo, owner);
        Registration transferRegistration = null;

        DownloadDisposition disposition;
        // With UI locking, the owner's UI is locked instead of the session
        Runnable releaseLock = VaadinSession.lockForUI(session,
                getOwnerUI(node));
        try {
            if (blockInert(elementRequest, node)
                    || blockDisabled(elementRequest, node) || !node.isAttached()
                    || !node.isVisible()) {
                response.sendError(HttpStatusCode.FORBIDDEN.getCode(),
                        "Resource not available");
                return;
            }

            if (elementRequest
                    .getElementRequestHandler() instanceof UploadHandler) {
                // Validate upload security key. Else respond with
                // FORBIDDEN.
                String secKey = elementRequest.getId();
                if (secKey == null || !MessageDigest.isEqual(
                        secKey.getBytes(StandardCharsets.UTF_8),
                        parts.securityKey.getBytes(StandardCharsets.UTF_8))) {
                    LoggerFactory.getLogger(StreamRequestHandler.class).warn(
                            "Received incoming stream with faulty security key.");
                    response.sendError(HttpStatusCode.FORBIDDEN.getCode(),
                            "Resource not available");
                    return;
                }

                elementRequest.getOwner().getComponent()
                        .ifPresent(value -> ComponentUtil.setData(value, "uiid",
                                parts.UIid));

                if (node == null) {
                    session.getErrorHandler()
                            .error(new ErrorEvent(new UploadException(
                                    "File upload ignored because the node for the upload owner component was not found")));
                    response.sendError(HttpStatusCode.FORBIDDEN.getCode(),
                            "Resource not available");
                    return;
                }
                if (!node.isAttached()) {
                    session.getErrorHandler()
                            .error(new ErrorEvent(new UploadException(
                                    "Warning: file upload ignored for "
                                            + node.getId()
                                            + " because the component was disabled")));
                    response.sendError(HttpStatusCode.FORBIDDEN.getCode(),
                            "Resource not available");
                    return;
                }
            }

            /*
             * The path has been matched against a registered resource, whose
             * URI is generated from the id of the UI that registered it, so the
             * UI id is a number here.
             *
             * Registered while the session is locked, so that an invalidation
             * either runs after this and terminates the transfer, or has
             * already detached the UI, in which case the owner element is no
             * longer attached and the request has been rejected above.
             */
            UI ui = session.getUIById(Integer.parseInt(parts.UIid));
            if (ui != null) {
                transferRegistration = ui.getInternals()
                        .registerActiveTransfer(transfer);
            }
            // read while locked, as the owner can change it at any time
            disposition = elementRequest.getDisposition();
        } finally {
            releaseLock.run();
        }
        VaadinRequest transferRequest = transfer.wrapRequest(request);
        if (disposition != null) {
            transferRequest.setAttribute(DISPOSITION_REQUEST_ATTRIBUTE,
                    disposition);
        }
        try {
            elementRequest.getElementRequestHandler().handleRequest(
                    transferRequest, transfer.wrapResponse(response), session,
                    elementRequest.getOwner());
        } finally {
            if (transferRegistration != null) {
                transferRegistration.remove();
            }
        }
    }

    private static UI getOwnerUI(StateNode node) {
        return node != null && node.getOwner() instanceof StateTree tree
                ? tree.getUI()
                : null;
    }

    private static boolean blockDisabled(
            StreamResourceRegistry.ElementStreamResource elementRequest,
            StateNode node) {
        return !node.isEnabled() && elementRequest.getElementRequestHandler()
                .getDisabledUpdateMode() == DisabledUpdateMode.ONLY_WHEN_ENABLED;
    }

    private static boolean blockInert(
            StreamResourceRegistry.ElementStreamResource elementRequest,
            StateNode node) {
        return node.isInert()
                && !elementRequest.getElementRequestHandler().isAllowInert();
    }

    private record PathData(String UIid, String securityKey, String fileName) {
    }

    /**
     * Parse the pathInfo for id data.
     * <p>
     * URI pattern: VAADIN/dynamic/resource/[UIID]/[SECKEY]/[NAME]
     *
     * @see #generateURI
     */
    private PathData parsePath(String pathInfo) {
        // strip away part until the data we are interested starts
        int startOfData = pathInfo.indexOf(DYN_RES_PREFIX)
                + DYN_RES_PREFIX.length();

        String uppUri = pathInfo.substring(startOfData);
        // [0] UIid, [1] security key, [2] name
        String[] split = uppUri.split("/", 3);
        if (split.length == 3) {
            return new PathData(split[0], split[1], split[2]);
        }
        return new PathData(split[0], split[1], "");
    }

    /**
     * Generates URI string for a dynamic resource using its {@code id} and
     * {@code name}. [0] UIid, [1] sec key, [2] name
     *
     * @param name
     *            file or attribute name to use in path
     * @param id
     *            unique resource id
     * @return generated URI string
     */
    public static String generateURI(String name, String id) {
        // Replace '%' with '_' to avoid ambiguous percent-encoding (%25)
        // rejected by Jetty 12. The actual download filename is preserved
        // in the Content-Disposition header, so this only affects the URL
        // path used for resource lookup.
        String safeName = sanitizeNameForUrl(name);
        return DYN_RES_PREFIX + UI.getCurrentOrThrow().getUIId()
                + PATH_SEPARATOR + id + PATH_SEPARATOR
                + UrlUtil.encodeURIComponent(safeName);
    }

    /**
     * Replaces characters that would produce ambiguous percent-encodings in URL
     * path segments.
     *
     * @param name
     *            the resource name to sanitize
     * @return the sanitized name, or the original value if {@code null} or
     *         empty
     */
    static String sanitizeNameForUrl(String name) {
        if (name == null || name.isEmpty()) {
            return name;
        }
        return name.replace("%", "_");
    }

    private static Optional<URI> getPathUri(String path) {
        int index = path.lastIndexOf('/');
        boolean hasPrefix = index >= 0;
        if (!hasPrefix) {
            getLogger().info("Unsupported path structure, path={}", path);
            return Optional.empty();
        }
        String prefix = path.substring(0, index + 1);
        String name = path.substring(prefix.length());
        try {
            URI uri = new URI(prefix + UrlUtil.encodeURIComponent(name));
            return Optional.of(uri);
        } catch (URISyntaxException e) {
            getLogger().info(
                    "Path '{}' is not correct URI (it violates RFC 2396)", path,
                    e);
            return Optional.empty();
        }
    }

    /**
     * Returns maximum request size for upload. Override this to increase the
     * default. Defaults to -1 (no limit).
     *
     * @return maximum request size for upload
     * @since 23.3.5
     */
    protected long getRequestSizeMax() {
        return DEFAULT_REQUEST_SIZE_MAX;
    }

    /**
     * Returns maximum file size for upload. Override this to increase the
     * default. Defaults to -1 (no limit).
     *
     * @return maximum file size for upload
     * @since 23.3.5
     */
    protected long getFileSizeMax() {
        return DEFAULT_FILE_SIZE_MAX;
    }

    /**
     * Returns maximum file part count for upload. Override this to increase the
     * default. Defaults to 10000.
     *
     * @return maximum file part count for upload
     * @since 23.3.5
     */
    protected long getFileCountMax() {
        return DEFAULT_FILE_COUNT_MAX;
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(StreamResourceHandler.class.getName());
    }
}
