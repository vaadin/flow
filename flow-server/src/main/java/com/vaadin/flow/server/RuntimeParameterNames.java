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
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;

/**
 * Names of the configuration parameters that integrations read from their own
 * configuration, such as the {@code vaadin.*} properties of a Spring
 * application.
 * <p>
 * The names are the values of the public {@code String} constants of
 * {@link InitParameters}. Names of the {@link BuildTimeProperties} constants,
 * and deprecated constants that nothing reads, are left out. Properties whose
 * value the build decides, such as {@code productionMode}, are not in the list
 * either: the configuration factories read and check their runtime values
 * themselves, see {@link BuildTimeProperties}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 * @since 25.5
 */
@NullMarked
public final class RuntimeParameterNames implements Serializable {

    // Deprecated InitParameters constants that nothing reads. The deprecated
    // URL_SAFE_SCHEMES_LEGACY is still read, so the names are listed instead
    // of skipping every deprecated constant.
    @SuppressWarnings("removal")
    private static final Set<String> UNUSED = Set.of(
            InitParameters.COMPRESS_BUNDLE,
            InitParameters.SERVLET_PARAMETER_JSBUNDLE,
            InitParameters.SERVLET_PARAMETER_STATISTICS_JSON);

    private static final Set<String> NOT_READ_AT_RUNTIME = Stream
            .concat(getConstantValues(BuildTimeProperties.class),
                    UNUSED.stream())
            .collect(Collectors.toUnmodifiableSet());

    // List.copyOf lets static analysis see that the returned list cannot be
    // modified, which it does not infer from Stream.toList()
    private static final List<String> NAMES = List
            .copyOf(getConstantValues(InitParameters.class)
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

    static Stream<String> getConstantValues(Class<?> type) {
        return Arrays.stream(type.getFields())
                // Bytecode tools may add synthetic fields
                .filter(field -> !field.isSynthetic())
                .filter(field -> Modifier.isStatic(field.getModifiers())
                        && field.getType() == String.class)
                .map(RuntimeParameterNames::getValue);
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
