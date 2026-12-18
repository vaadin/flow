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
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.NullMarked;

/**
 * Names of the configuration parameters that integrations read from their own
 * configuration, such as the {@code vaadin.*} properties of a Spring
 * application.
 * <p>
 * The names are the values of the {@link InitParameters} constants, without the
 * deprecated constants that the runtime never reads. Properties whose value the
 * build decides, such as {@code productionMode}, are not in the list either:
 * the configuration factories read and check their runtime values themselves,
 * see {@link BuildTimeProperties}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 */
@NullMarked
public final class RuntimeParameterNames implements Serializable {

    // The deprecated URL_SAFE_SCHEMES_LEGACY is still read, so the names are
    // listed instead of skipping every deprecated constant.
    @SuppressWarnings("removal")
    private static final Set<String> NOT_READ_AT_RUNTIME = Set.of(
            InitParameters.CI_BUILD, InitParameters.SKIP_DEV_BUNDLE_REBUILD,
            InitParameters.FORCE_PRODUCTION_BUILD,
            InitParameters.COMMERCIAL_WITH_BANNER,
            InitParameters.CLEAN_BUILD_FRONTEND_FILES,
            InitParameters.COMPRESS_BUNDLE,
            InitParameters.SERVLET_PARAMETER_JSBUNDLE,
            InitParameters.SERVLET_PARAMETER_STATISTICS_JSON);

    // List.copyOf lets static analysis see that the returned list cannot be
    // modified, which it does not infer from Stream.toList()
    private static final List<String> NAMES = List
            .copyOf(Arrays.stream(InitParameters.class.getDeclaredFields())
                    // Code coverage tools add synthetic fields
                    .filter(field -> !field.isSynthetic())
                    .map(RuntimeParameterNames::getValue)
                    .filter(name -> !NOT_READ_AT_RUNTIME.contains(name)
                            && !BuildTimeProperties.isDecidedByBuild(name))
                    .toList());

    private RuntimeParameterNames() {
        // Only static members
    }

    /**
     * Gets the names of the configuration parameters that integrations read
     * from their own configuration.
     *
     * @return an unmodifiable list of parameter names, not {@code null}
     */
    public static List<String> getAll() {
        return NAMES;
    }

    private static String getValue(Field field) {
        try {
            return (String) field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(
                    "Unable to read the value of " + field, e);
        }
    }
}
