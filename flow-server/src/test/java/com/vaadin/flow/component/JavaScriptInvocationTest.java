/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

import org.apache.commons.lang3.SerializationUtils;
import org.junit.Assert;
import org.junit.Test;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.component.internal.UIInternals.JavaScriptInvocation;
import com.vaadin.flow.internal.JacksonUtils;

public class JavaScriptInvocationTest {
    @Test
    public void testSerializable() {
        JavaScriptInvocation invocation = new UIInternals.JavaScriptInvocation(
                "expression", "string", JacksonUtils.writeValue("jsonString"));

        JavaScriptInvocation deserialized = SerializationUtils
                .deserialize(SerializationUtils.serialize(invocation));

        Assert.assertNotSame(invocation, deserialized);

        Assert.assertEquals("expression", deserialized.getExpression());
        Assert.assertEquals(2, deserialized.getParameters().size());
        Assert.assertEquals("string", deserialized.getParameters().get(0));
        Assert.assertEquals("jsonString",
                ((JsonNode) deserialized.getParameters().get(1)).asString());
    }
}
