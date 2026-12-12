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
package com.vaadin.flow.server.frontend;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.FrontendDependencyUrlResolver;
import com.vaadin.flow.theme.Theme;

/**
 * An updater that it's run when the servlet context is initialised in dev-mode
 * or when flow-maven-plugin goals are run in order to update Flow imports file
 * and {@value FrontendUtils#JAR_RESOURCES_FOLDER} contents by visiting all
 * classes with {@link JsModule} and {@link Theme} annotations.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 2.0
 */
public class TaskUpdateImports extends NodeUpdater {

    private class UpdateMainImportsFile extends AbstractUpdateImports {
        UpdateMainImportsFile(Options options,
                GeneratedFilesSupport generatedFilesSupport) {
            super(options, generatedFilesSupport);
        }

        @Override
        protected Logger getLogger() {
            return log();
        }

        @Override
        protected String getImportsNotFoundMessage() {
            return getAbsentPackagesMessage();
        }

    }

    private GeneratedFilesSupport generatedFilesSupport = new GeneratedFilesSupport();

    /**
     * Create an instance of the updater given all configurable parameters.
     *
     * @param options
     *            options for the task
     */
    TaskUpdateImports(Options options) {
        super(options);
    }

    @Override
    public void setGeneratedFileSupport(GeneratedFilesSupport support) {
        this.generatedFilesSupport = support;
    }

    @Override
    public void execute() {
        UpdateMainImportsFile mainUpdate = new UpdateMainImportsFile(options,
                generatedFilesSupport);
        mainUpdate.run();
    }

    /**
     * Finds the given classes that declare or inherit a {@link JsModule}, a
     * bundled {@link JavaScript} or a {@link CssImport} that the generated
     * imports of the application do not import. The imports are written when
     * the application starts, so a module that a class declares only after a
     * hotswap is not loaded in the browser until a restart.
     * <p>
     * Imports inherited from superclasses and interfaces are checked too. A new
     * class can be the first to use a supertype whose imports were never
     * loaded. A module that the imports load for some other class counts as
     * imported. A module that only the chunk of a lazy route loads counts only
     * when {@code withChunks} is set. A value that is loaded at runtime, such
     * as an external URL, or a {@link JsModule} path starting with {@code /} on
     * a component, is not checked.
     *
     * @param options
     *            where the generated imports are, not <code>null</code>
     * @param classes
     *            the classes to check, not <code>null</code>
     * @param withChunks
     *            whether a module that only the chunk of a lazy route imports
     *            counts as imported. A chunk is loaded only with its route, so
     *            a new class used on another route does not get it.
     * @return those of them that declare or inherit a module that is not
     *         imported, empty when there are none
     */
    public static List<Class<?>> findUnregisteredImports(Options options,
            Collection<Class<?>> classes, boolean withChunks) {
        FrontendModuleResolver resolver = new FrontendModuleResolver(options,
                LoggerFactory.getLogger(TaskUpdateImports.class), () -> null);
        Map<Class<?>, List<String>> paths = new LinkedHashMap<>();
        for (Class<?> type : classes) {
            List<String> resolved = withSupertypes(type).stream()
                    .flatMap(declaring -> bundledImports(declaring).stream())
                    .map(resolver::resolveImport).distinct().toList();
            if (!resolved.isEmpty()) {
                paths.put(type, resolved);
            }
        }
        if (paths.isEmpty()) {
            return List.of();
        }
        Set<String> imported = AbstractUpdateImports.findImportedModules(
                options.getFrontendDirectory(),
                paths.values().stream().flatMap(List::stream).toList(),
                withChunks);
        return paths.entrySet().stream()
                .filter(entry -> !imported.containsAll(entry.getValue()))
                .<Class<?>> map(Map.Entry::getKey).toList();
    }

    /**
     * Checks whether the given class declares a {@link JsModule}, a
     * {@link JavaScript} or a {@link CssImport} that the generated imports
     * bundle, rather than one the page loads at runtime. Only what the class
     * declares itself is checked. Inherited imports are not, unlike in
     * {@link #findUnregisteredImports(Options, Collection, boolean)}, because
     * without the generated imports every subclass of a component with a module
     * would be reported.
     *
     * @param type
     *            the class to check, not <code>null</code>
     * @return whether the class declares a bundled import
     */
    public static boolean declaresBundledImports(Class<?> type) {
        return !bundledImports(type).isEmpty();
    }

    // The class with every superclass and interface it has, each once
    private static Set<Class<?>> withSupertypes(Class<?> type) {
        Set<Class<?>> types = new LinkedHashSet<>();
        Deque<Class<?>> pending = new ArrayDeque<>(List.of(type));
        while (!pending.isEmpty()) {
            Class<?> next = pending.poll();
            if (next == Object.class || !types.add(next)) {
                continue;
            }
            if (next.getSuperclass() != null) {
                pending.add(next.getSuperclass());
            }
            pending.addAll(List.of(next.getInterfaces()));
        }
        return types;
    }

    // What the class declares that the generated imports bundle, as declared
    private static List<String> bundledImports(Class<?> type) {
        // The scanner leaves a runtime URL of a @JsModule, such as one
        // starting with /, to the page only for these classes
        boolean loadsRuntimeModules = type.isInterface()
                || Component.class.isAssignableFrom(type)
                || AppShellConfigurator.class.isAssignableFrom(type);
        List<String> imports = new ArrayList<>();
        for (JsModule module : type
                .getDeclaredAnnotationsByType(JsModule.class)) {
            if (!loadsRuntimeModules || !FrontendDependencyUrlResolver
                    .isRuntimeDependencyUrl(module.value())) {
                imports.add(module.value());
            }
        }
        for (JavaScript script : type
                .getDeclaredAnnotationsByType(JavaScript.class)) {
            if (!FrontendDependencyUrlResolver.isRuntimeJavaScript(script)) {
                imports.add(script.value());
            }
        }
        for (CssImport css : type
                .getDeclaredAnnotationsByType(CssImport.class)) {
            // The query the generated imports load a CSS file with
            imports.add(css.value() + "?inline");
        }
        return imports.stream().filter(
                value -> !AbstractUpdateImports.isLoadedAtRuntime(value))
                .toList();
    }

    private String getAbsentPackagesMessage() {
        String lockFile;
        String toolName = TaskRunNpmInstall.getToolName(options);
        if (options.isEnableBun()) {
            lockFile = Constants.PACKAGE_LOCK_BUN + "/"
                    + Constants.PACKAGE_LOCK_BUN_1_2;
        } else if (options.isEnablePnpm()) {
            lockFile = Constants.PACKAGE_LOCK_YAML;
        } else {
            lockFile = Constants.PACKAGE_LOCK_JSON;
        }

        String note = "";
        if (options.isEnablePnpm()) {
            note = "\nMake sure first that `pnpm` command is installed, otherwise you should install it using npm: `npm add -g pnpm@"
                    + FrontendTools.DEFAULT_PNPM_VERSION + "`";
        }
        return String.format(
                "If the build fails, check that npm packages are installed.\n\n"
                        + "  To fix the build remove `%s` and `node_modules` directory to reset modules.\n"
                        + "  In addition you may run `%s install` to fix `node_modules` tree structure.%s",
                lockFile, toolName, note);
    }

}
