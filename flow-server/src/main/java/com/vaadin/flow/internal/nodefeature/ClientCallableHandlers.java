/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.internal.nodefeature;

import java.lang.reflect.Method;

import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.internal.StateNode;

/**
 * Methods which are published as <code>element.$server.&lt;name&gt;</code> on
 * the client side.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 1.0
 *
 */
public class ClientCallableHandlers extends AbstractServerHandlers<Component> {

    /**
     * Creates a new meta information list for the given state node.
     *
     * @param node
     *            the state node this list belongs to
     */
    public ClientCallableHandlers(StateNode node) {
        super(node);
    }

    @Override
    protected String getHandlerAnnotationFqn() {
        return ClientCallable.class.getName();
    }

    @Override
    protected void ensureSupportedParameterTypes(Method method) {
        // All parameter types are supported through JSON deserialization
    }

    @Override
    protected DisabledUpdateMode getUpdateMode(Method method) {
        return method.getAnnotation(ClientCallable.class).value();
    }
}
