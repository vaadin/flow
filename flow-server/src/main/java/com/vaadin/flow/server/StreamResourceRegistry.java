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

import java.io.Serializable;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.server.communication.StreamRequestHandler;
import com.vaadin.flow.server.streams.DownloadDisposition;
import com.vaadin.flow.server.streams.ElementRequestHandler;

/**
 * Registry for {@link StreamResource} instances.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class StreamResourceRegistry implements Serializable {

    private final Map<URI, AbstractStreamResource> res = new ConcurrentHashMap<>();

    private final VaadinSession session;

    private static final class Registration implements StreamRegistration {

        private final StreamResourceRegistry registry;

        private final URI uri;

        private Registration(StreamResourceRegistry registry, String id,
                String name) {
            this.registry = registry;
            uri = getURI(name, id);
        }

        @Override
        public URI getResourceUri() {
            return uri;
        }

        @Override
        public void unregister() {
            registry.res.remove(getResourceUri());
        }

        @Override
        public AbstractStreamResource getResource() {
            Optional<AbstractStreamResource> resource = registry
                    .getResource(getResourceUri());
            return resource.isPresent() ? resource.get() : null;
        }
    }

    /**
     * Creates stream resource registry for provided {@code session}.
     *
     * @param session
     *            vaadin session
     */
    public StreamResourceRegistry(VaadinSession session) {
        this.session = session;
    }

    /**
     * Registers a stream resource in the session and returns registration
     * handler.
     * <p>
     * You can get resource URI to use it in the application (e.g. set an
     * attribute value or property value) via the registration handler. The
     * registration handler should be used to unregister resource when it's not
     * needed anymore. Note that it is the developer's responsibility to
     * unregister resources. Otherwise, resources won't be garbage collected
     * until the session expires which causes memory leak.
     *
     * @param resource
     *            stream resource to register
     * @return registration handler
     */
    public StreamRegistration registerResource(
            AbstractStreamResource resource) {
        session.checkHasLock(
                "Session needs to be locked when registering stream resources.");
        StreamRegistration registration = new Registration(this,
                resource.getId(), resource.getName());
        res.put(registration.getResourceUri(), resource);
        return registration;
    }

    /**
     * Registers a stream resource in the session and returns registration
     * handler. Registration is done without a specific owner element and thus
     * bound to UI element.
     * <p>
     * You can get resource URI to use it in the application (e.g. set an
     * attribute value or property value) via the registration handler. The
     * registration handler should be used to unregister the resource when it's
     * not needed anymore. Note that it is the developer's responsibility to
     * unregister resources. Otherwise, resources won't be garbage collected
     * until the session expires which causes memory leak.
     *
     * @param elementRequestHandler
     *            element request handler to register
     *
     * @return registration handler
     * @since 24.8
     */
    public StreamRegistration registerResource(
            ElementRequestHandler elementRequestHandler) {
        return registerResource(elementRequestHandler,
                UI.getCurrentOrThrow().getElement());
    }

    /**
     * Registers a stream resource in the session and returns registration
     * handler.
     * <p>
     * You can get resource URI to use it in the application (e.g. set an
     * attribute value or property value) via the registration handler. The
     * registration handler should be used to unregister the resource when it's
     * not needed anymore. Note that it is the developer's responsibility to
     * unregister resources. Otherwise, resources won't be garbage collected
     * until the session expires which causes memory leak.
     *
     * @param elementRequestHandler
     *            element request handler to register
     * @param owner
     *            owner element this request handler is scoped to
     *
     * @return registration handler
     * @since 24.8
     */
    public StreamRegistration registerResource(
            ElementRequestHandler elementRequestHandler, Element owner) {
        AbstractStreamResource wrappedResource = new ElementStreamResource(
                elementRequestHandler, owner);
        return registerResource(wrappedResource);
    }

    /**
     * Wraps an {@link ElementRequestHandler} as an
     * {@link AbstractStreamResource}, owned by an element.
     * <p>
     * Register it with
     * {@link Element#setAttribute(String, AbstractStreamResource)} or
     * {@link #registerResource(AbstractStreamResource)}. For a
     * {@link com.vaadin.flow.server.streams.DownloadHandler}, the resource can
     * also say whether the browser should show the content or save it, see
     * {@link #setDisposition(DownloadDisposition)}:
     *
     * <pre>
     * getElement().setAttribute("src", new ElementStreamResource(handler,
     *         getElement(), DownloadDisposition.INLINE));
     * </pre>
     * 
     * @since 24.8
     */
    public static class ElementStreamResource extends AbstractStreamResource {
        private final ElementRequestHandler elementRequestHandler;
        private final Element owner;
        private DownloadDisposition disposition;

        public ElementStreamResource(
                ElementRequestHandler elementRequestHandler, Element owner) {
            this(elementRequestHandler, owner, null);
        }

        /**
         * Creates a resource that serves the content of a download handler with
         * the given disposition. The disposition applies when the handler gives
         * only a file name; a handler that asks for inline or attachment itself
         * keeps its choice, see {@link #setDisposition(DownloadDisposition)}.
         *
         * @param elementRequestHandler
         *            the handler to serve, not {@code null}
         * @param owner
         *            the element that owns the resource, not {@code null}
         * @param disposition
         *            how the content is served, or {@code null} to let the
         *            handler decide
         * @see #setDisposition(DownloadDisposition)
         * @since 25.4
         */
        public ElementStreamResource(
                ElementRequestHandler elementRequestHandler, Element owner,
                DownloadDisposition disposition) {
            this.elementRequestHandler = elementRequestHandler;
            this.owner = owner;
            this.disposition = disposition;
        }

        /**
         * Gets how the content of a download handler is served from this
         * resource.
         *
         * @return the disposition, or {@code null} if the handler decides
         * @since 25.4
         */
        public DownloadDisposition getDisposition() {
            return disposition;
        }

        /**
         * Sets how the content of a download handler is served from this
         * resource: shown in the browser or saved as a file. Whether content is
         * shown or saved depends on where it is used, so the code that
         * registers the handler decides, and the handler itself is not changed.
         * The disposition decides the type of the {@code Content-Disposition}
         * header when the handler gives only a file name, with
         * {@link com.vaadin.flow.server.streams.DownloadEvent#fileName(String)},
         * which the built-in handlers do. A handler that asks for a type
         * itself, for example with
         * {@link com.vaadin.flow.server.streams.DownloadEvent#attachment(String)}
         * or
         * {@link com.vaadin.flow.server.streams.DownloadEvent#inline(String)},
         * or sets the header directly on the response, keeps its own choice.
         * <p>
         * The value can be changed while the resource is registered, and
         * applies to the requests that arrive after that. The URL of the
         * resource does not change.
         *
         * @param disposition
         *            how the content is served, or {@code null} to let the
         *            handler decide
         * @since 25.4
         */
        public void setDisposition(DownloadDisposition disposition) {
            this.disposition = disposition;
        }

        public ElementRequestHandler getElementRequestHandler() {
            return elementRequestHandler;
        }

        @Override
        public String getName() {
            return elementRequestHandler.getUrlPostfix() == null ? ""
                    : elementRequestHandler.getUrlPostfix();
        }

        public Element getOwner() {
            return owner;
        }
    }

    /**
     * Unregister a stream receiver resource.
     *
     * @param resource
     *            stream receiver resource to unregister
     */
    public void unregisterResource(StreamReceiver resource) {
        res.remove(getURI(resource));
    }

    /**
     * Gets the URI for the given {@code resource}.
     * <p>
     * The URI won't be handled (and won't work) if {@code resource} is not
     * registered in the session.
     *
     * @see #registerResource(AbstractStreamResource)
     *
     * @param resource
     *            stream resource
     * @return resource URI
     */
    public static URI getURI(AbstractStreamResource resource) {
        return getURI(resource.getName(), resource.getId());
    }

    /**
     * Returns the URI path to the given resource in the context of this
     * registry (relevant in portlet context).
     *
     * @param resource
     *            stream resource
     * @return resource URI
     * @since 2.2
     */
    public URI getTargetURI(AbstractStreamResource resource) {
        return StreamResourceRegistry.getURI(resource);
    }

    private static URI getURI(String name, String id) {
        try {
            return new URI(StreamRequestHandler.generateURI(name, id));
        } catch (URISyntaxException e) {
            // this may not happen if implementation is correct
            throw new RuntimeException(e);
        }
    }

    /**
     * Get a registered resource for given {@code URI}.
     * <p>
     * Resource may be a StreamResource or a StreamReceiver
     *
     * @param uri
     *            resource URI
     * @return an optional resource, or an empty optional if no resource has
     *         been registered with this URI
     */
    public Optional<AbstractStreamResource> getResource(URI uri) {
        session.checkHasLock();
        return Optional.ofNullable(res.get(uri));
    }

    /**
     * Get a registered resource of given type.
     *
     * @param type
     *            resource class type
     * @param uri
     *            resource URI
     * @param <T>
     *            resource extending AbstractStreamResource
     * @return an optional resource, or an empty optional if no resource has
     *         been registered with this URI
     */
    public <T extends AbstractStreamResource> Optional<T> getResource(
            Class<T> type, URI uri) {
        session.checkHasLock();
        AbstractStreamResource abstractStreamResource = res.get(uri);
        if (abstractStreamResource != null
                && type.isAssignableFrom(abstractStreamResource.getClass())) {
            return Optional.of((T) abstractStreamResource);
        }
        return Optional.empty();
    }
}
