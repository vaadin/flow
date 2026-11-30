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
package com.vaadin.flow.internal;

import java.net.URL;
import java.util.List;
import java.util.function.Function;

import com.vaadin.flow.server.Constants;

/**
 * Finds the base image of the PWA icons on the classpath.
 * <p>
 * The production build scales the icons from this image ahead of time and the
 * running application scales them from it on demand, so both look in the same
 * places. The servlet context is not one of them: the build has no reliable way
 * to see it.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
public final class PwaIconLocator {

    private PwaIconLocator() {
    }

    /**
     * Gets the classpath locations searched for the icon, in search order.
     *
     * @param iconPath
     *            the icon path of the PWA configuration, e.g.
     *            {@code icons/icon.png}, with or without a leading slash
     * @return the classpath resource names to look for
     */
    public static List<String> getLocations(String iconPath) {
        // Class loaders do not resolve names that start with a slash
        String path = iconPath.startsWith("/") ? iconPath.substring(1)
                : iconPath;
        return List.of(path, Constants.RESOURCES_JAR_DEFAULT + path);
    }

    /**
     * Finds the icon on the classpath.
     *
     * @param iconPath
     *            the icon path of the PWA configuration, e.g.
     *            {@code icons/icon.png}
     * @param resourceLookup
     *            looks up a classpath resource by name, returning {@code null}
     *            when it does not exist
     * @return the URL of the first location from {@link #getLocations(String)}
     *         that exists, or {@code null} when there is none
     */
    public static URL find(String iconPath,
            Function<String, URL> resourceLookup) {
        for (String location : getLocations(iconPath)) {
            URL url = resourceLookup.apply(location);
            if (url != null) {
                return url;
            }
        }
        return null;
    }
}
