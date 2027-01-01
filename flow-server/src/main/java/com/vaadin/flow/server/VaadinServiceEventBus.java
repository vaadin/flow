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

import java.util.Objects;

/**
 * An event bus for {@link VaadinService}.
 * <p>
 * Anything that wants to notify listeners registered on a service can define an
 * event type and fire it through this bus, instead of the service having to
 * grow a listener collection and a {@code fireXyz} method for every new event
 * type:
 *
 * <pre>
 * service.getEventBus().addListener(MyEvent.class, event -&gt; doSomething());
 * service.getEventBus().fireEvent(new MyEvent(service));
 * </pre>
 * <p>
 * The API mirrors {@link com.vaadin.flow.component.ComponentEventBus}, but
 * unlike that one this bus is safe to use from several threads at once, which a
 * service-wide bus has to be: listeners can be added and removed while events
 * are being fired from other request threads.
 * <p>
 * Events are dispatched by their exact runtime type; a listener registered for
 * a supertype is not notified of subtype events.
 *
 * @see VaadinService#getEventBus()
 * @since 25.3
 */
public class VaadinServiceEventBus extends AbstractEventBus {

    private final VaadinService service;

    /**
     * Creates an event bus for the given service.
     *
     * @param service
     *            the service owning this event bus, not {@code null}
     */
    public VaadinServiceEventBus(VaadinService service) {
        this.service = Objects.requireNonNull(service);
    }

    /**
     * Gets the service this event bus belongs to.
     *
     * @return the service, not {@code null}
     */
    public VaadinService getService() {
        return service;
    }
}
