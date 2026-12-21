/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.client;

import com.vaadin.flow.shared.ui.Dependency;
import com.vaadin.flow.shared.ui.LoadMode;

import elemental.json.Json;
import elemental.json.JsonObject;

/**
 * Test helper for creating Dependency JSON objects. Since Dependency no longer
 * has toJson() method, this helper provides convenient methods for tests to
 * create JSON representations.
 */
public class DependencyTestHelper {

    /**
     * Converts a Dependency object to its JSON representation.
     *
     * @param dependency
     *            the dependency to convert
     * @return JSON representation of the dependency
     */
    public static JsonObject dependencyToJson(Dependency dependency) {
        JsonObject json = Json.createObject();
        json.put(Dependency.KEY_URL, dependency.getUrl());
        json.put(Dependency.KEY_TYPE, dependency.getType().name());
        json.put(Dependency.KEY_LOAD_MODE, dependency.getLoadMode().name());
        if (dependency.getId() != null) {
            json.put(Dependency.KEY_ID, dependency.getId());
        }
        return json;
    }

    /**
     * Creates a JSON representation of a dependency with the given parameters.
     * Convenience method that creates a Dependency object and converts it to
     * JSON.
     *
     * @param type
     *            the dependency type
     * @param url
     *            the dependency URL
     * @param loadMode
     *            the load mode
     * @return JSON representation of the dependency
     */
    public static JsonObject createDependencyJson(Dependency.Type type,
            String url, LoadMode loadMode) {
        return dependencyToJson(new Dependency(type, url, loadMode));
    }

    /**
     * Creates a JSON representation of a dependency with the given parameters
     * and ID. Convenience method that creates a Dependency object and converts
     * it to JSON.
     *
     * @param type
     *            the dependency type
     * @param url
     *            the dependency URL
     * @param loadMode
     *            the load mode
     * @param id
     *            the dependency ID
     * @return JSON representation of the dependency
     */
    public static JsonObject createDependencyJson(Dependency.Type type,
            String url, LoadMode loadMode, String id) {
        return dependencyToJson(new Dependency(type, url, loadMode, id));
    }
}
