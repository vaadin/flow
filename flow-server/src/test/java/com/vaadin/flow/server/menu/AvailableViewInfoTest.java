/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.menu;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import com.vaadin.flow.router.MenuData;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AvailableViewInfoTest {

    private record Badge(String text, String color) {
    }

    private record Detail(String description, int importance, Badge badge) {
    }

    ObjectMapper mapper;
    MenuData menuData;
    Badge badge;
    Detail detail;
    String detailAsString;

    @BeforeEach
    void setUp() throws Exception {
        mapper = new ObjectMapper();
        menuData = new MenuData("title", 1.0, false, "icon", null);
        badge = new Badge("New!", "green");
        detail = new Detail("A nice page", 123, badge);
        detailAsString = mapper.writeValueAsString(detail);
    }

    @Test
    void testEquality() {
        assertEquals(createInfo(true, true), createInfo(true, true),
                "Two instance created the same way are not equal");
    }

    @Test
    void testSerialization() throws IOException, ClassNotFoundException {
        var info = createInfo(true, true);

        var baos = new ByteArrayOutputStream();
        var oos = new ObjectOutputStream(baos);
        oos.writeObject(info);
        oos.close();

        var ois = new ObjectInputStream(
                new ByteArrayInputStream(baos.toByteArray()));
        var deserializedInfo = (AvailableViewInfo) ois.readObject();

        assertEquals(info, deserializedInfo,
                "Serialized instance is not equal to origin");
    }

    @Test
    void testJsonSerialization() throws JacksonException {
        var info = createInfo(true, true);
        var json = mapper.writeValueAsString(info);
        assertEquals(info, mapper.readValue(json, AvailableViewInfo.class),
                "JSON conversion doesn't give the same object");
    }

    @Test
    void testJsonSerializationNull() throws JacksonException {
        var info = createInfo(true, false);
        var json = mapper.writeValueAsString(info);
        assertEquals(info, mapper.readValue(json, AvailableViewInfo.class),
                "JSON conversion doesn't give the same object");
    }

    private AvailableViewInfo createInfo(boolean withChild,
            boolean withDetail) {
        return new AvailableViewInfo("Title", new String[] { "role1" }, false,
                "route", false, true, menuData,
                withChild ? List.of(createInfo(false, withDetail)) : List.of(),
                Map.of("param", RouteParamType.REQUIRED), false,
                withDetail ? detailAsString : null);
    }
}
