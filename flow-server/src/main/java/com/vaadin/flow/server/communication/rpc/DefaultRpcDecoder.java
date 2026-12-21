/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.communication.rpc;

import tools.jackson.databind.JsonNode;

import com.vaadin.flow.internal.JacksonCodec;

/**
 * Decodes JSON values to Java objects using Jackson deserialization.
 * <p>
 * Supports a wide range of types including basic types, custom bean classes,
 * and generic collections. Delegates to the enhanced JSON deserializer method
 * {@link JacksonCodec#decodeAs(JsonNode, Class)}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @see JacksonCodec#decodeAs(JsonNode, Class)
 * @since 1.0
 *
 */
public class DefaultRpcDecoder implements RpcDecoder {

    @Override
    public boolean isApplicable(JsonNode value, Class<?> type) {
        // This decoder handles all types that JacksonCodec.decodeAs can
        // process,
        // which includes basic types, custom beans, and collections
        return true;
    }

    @Override
    public <T> T decode(JsonNode value, Class<T> type)
            throws RpcDecodeException {
        return JacksonCodec.decodeAs(value, type);
    }

}
