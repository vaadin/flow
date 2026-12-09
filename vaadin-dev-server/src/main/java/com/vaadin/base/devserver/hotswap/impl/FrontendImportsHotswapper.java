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
package com.vaadin.base.devserver.hotswap.impl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.base.devserver.hotswap.HotswapClassEvent;
import com.vaadin.base.devserver.hotswap.VaadinHotswapper;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.server.FrontendDependencyUrlResolver;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.frontend.Options;
import com.vaadin.flow.server.frontend.TaskGenerateJsDefinitions;
import com.vaadin.flow.server.frontend.TaskUpdateImports;

/**
 * Warns about a changed or new class that declares a {@link JsModule}, a
 * bundled {@link JavaScript} or a {@link CssImport} that the application did
 * not load when it started.
 * <p>
 * These annotations are read when the frontend imports of the application are
 * generated, which happens at startup. A module that a class declares only
 * after a hotswap is in no import the browser loads, so the class runs without
 * it until the application is restarted. A module that the imports already load
 * for another class is not warned about.
 * <p>
 * Only the imports that the frontend dev server serves are checked. Without the
 * dev server, the browser runs a bundle whose imports are not compared here.
 * <p>
 * The imports of a {@code JsDefinition} are warned about by
 * {@link JsDefinitionHotswapper}.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
public class FrontendImportsHotswapper implements VaadinHotswapper {

    /**
     * Creates the hotswapper. It is found through the service loader.
     */
    public FrontendImportsHotswapper() {
        // Default constructor
    }

    @Override
    public void onClassesChange(HotswapClassEvent event) {
        VaadinService service = event.getVaadinService();
        if (!JsDefinitionHotswapper.canReplaceInTheBrowser(service)) {
            return;
        }
        List<Class<?>> unregistered = TaskUpdateImports.findUnregisteredImports(
                JsDefinitionHotswapper.buildOptions(service),
                event.getChangedClasses());
        if (!unregistered.isEmpty()) {
            warnAboutUnregisteredImports(unregistered);
        }
    }

    /**
     * Finds the given classes that declare a frontend import that the
     * application may not have loaded when it started: a {@link JsModule}, a
     * bundled {@link JavaScript}, a {@link CssImport} or the
     * {@link JsDefinitionImport} of a {@code JsDefinition}. Only a restart
     * loads such an import.
     * <p>
     * With the frontend dev server, the imports it serves tell which modules
     * are loaded, and only the classes declaring a module they do not load are
     * returned. Without it, the browser runs a bundle that is not compared
     * here, so every class that declares such an import is returned.
     *
     * @param service
     *            the service of the application, not <code>null</code>
     * @param classes
     *            the classes to check, not <code>null</code>
     * @return those of them that declare an import that may not be loaded,
     *         empty when there are none
     */
    public static List<Class<?>> findUnregisteredImports(VaadinService service,
            Collection<Class<?>> classes) {
        if (!JsDefinitionHotswapper.canReplaceInTheBrowser(service)) {
            return classes.stream()
                    .filter(FrontendImportsHotswapper::declaresImports)
                    .toList();
        }
        Options options = JsDefinitionHotswapper.buildOptions(service);
        Set<Class<?>> unregistered = new LinkedHashSet<>(
                TaskUpdateImports.findUnregisteredImports(options, classes));
        unregistered.addAll(TaskGenerateJsDefinitions
                .findUnregisteredImports(options, classes));
        return new ArrayList<>(unregistered);
    }

    private static boolean declaresImports(Class<?> type) {
        return Arrays.stream(type.getDeclaredAnnotationsByType(JsModule.class))
                .anyMatch(module -> !FrontendDependencyUrlResolver
                        .isRuntimeDependencyUrl(module.value()))
                || type.getDeclaredAnnotationsByType(CssImport.class).length > 0
                || type.getDeclaredAnnotationsByType(
                        JsDefinitionImport.class).length > 0
                || Arrays
                        .stream(type
                                .getDeclaredAnnotationsByType(JavaScript.class))
                        .anyMatch(script -> !FrontendDependencyUrlResolver
                                .isRuntimeJavaScript(script));
    }

    /**
     * Warns that the given classes declare modules that the application did not
     * load when it started.
     * <p>
     * Package-private so that what a change is warned about can be asserted.
     *
     * @param classes
     *            the classes whose modules are not loaded, never empty
     */
    void warnAboutUnregisteredImports(List<Class<?>> classes) {
        Logger logger = getLogger();
        if (!logger.isWarnEnabled()) {
            return;
        }
        logger.warn(
                "{} declares a frontend import that the application did not load when it started. "
                        + "@JsModule, @JavaScript and @CssImport are read when the application starts, so the import is not loaded in the browser until the application is restarted.",
                classes.stream().map(Class::getName)
                        .collect(Collectors.joining(", ")));
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(FrontendImportsHotswapper.class);
    }
}
