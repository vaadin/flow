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

import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.base.devserver.hotswap.HotswapClassEvent;
import com.vaadin.base.devserver.hotswap.VaadinHotswapper;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.ReflectTools;
import com.vaadin.flow.internal.ReflectionCache;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.server.AbstractConfiguration;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.frontend.Options;
import com.vaadin.flow.server.frontend.TaskGenerateJsDefinitions;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.startup.ApplicationConfiguration;

/**
 * Reports a {@link JsDefinition} interface whose JavaScript the frontend bundle
 * does not carry, when that JavaScript only works from the bundle, or when the
 * Content Security Policy mode keeps the server from sending it as a string.
 * <p>
 * The JavaScript a definition method declares with {@link JsExpression} is
 * collected into the bundle when the frontend is built. Some definitions only
 * work from the bundle, such as one with a {@link JsDefinitionImport}.
 * Redefining such a definition does not change what the browser can run. A call
 * made after the change runs the JavaScript the bundle was built with. If the
 * redefinition renamed or added a method, the call finds no function.
 * <p>
 * A method whose JavaScript only works from the bundle, such as one with a
 * dynamic <code>import()</code> of a path only the build resolves or with
 * <code>import.meta</code>, is also reported. Only a new bundle makes such
 * JavaScript work. With the Content Security Policy mode {@code off}, the
 * server still sends the changed JavaScript as a string, and the call fails in
 * the browser until the application is restarted. With another mode, the call
 * finds no function.
 * <p>
 * The server sends the JavaScript of other definitions as a string when the
 * bundle lacks it and the Content Security Policy mode is {@code off}. Then a
 * call made after the change runs the new JavaScript, and the change is not
 * reported. With another mode, the string is not sent, so the call finds no
 * function until a restart, whose startup check rebuilds the bundle for it with
 * that mode. So the change is reported.
 * <p>
 * With the frontend dev server running, the file the functions are generated
 * into is written again from what the interfaces now declare. The dev server
 * replaces the module in every browser that has it, the file registers the new
 * functions, and a call made afterwards runs them - no restart, and nothing is
 * compiled from a string in the browser, since the dev server serves the file
 * it just read. Without the dev server, the browser runs a bundle, and only a
 * build produces a new one. So a change to a definition that only works from
 * the bundle is reported instead.
 * <p>
 * A module that a definition now imports with {@link JsDefinitionImport} is
 * different. The imports of the application load such modules, as they load a
 * {@code @JsModule}, and only a restart writes them again. So a definition that
 * imports a module the application did not load when it started is reported as
 * needing a restart, also with the dev server.
 * <p>
 * The comparison is against the generated file, and it uses the same rendering
 * the build wrote, so the declared JavaScript of every method and the number of
 * arguments it takes have to match for an interface to pass silently. The check
 * is per function. For a function that only works from the bundle, the file is
 * what the bundle was built from, since the bundle is rebuilt when it lacks
 * such a function. Such a function is also checked against the bundle, since a
 * hotswap that only adds {@link JsExpression#requiresBundle()} leaves its text
 * in the file unchanged. The bundle may lack the other functions even when the
 * file carries them. With a Content Security Policy mode other than
 * {@code off}, these functions are checked against the bundle instead. When the
 * stats of the bundle do not list its functions, such a function is not warned
 * about.
 * <p>
 * A snippet type of the application, an interface that extends
 * {@link JsSnippet}, can declare with {@link JsFunctionParameterNames} what the
 * functions of the definition methods returning it are called with. Redefining
 * such a type changes the JavaScript of those definitions, so they are written
 * again or reported as if they had been redefined themselves. They are found
 * among the definitions the generated file names, which is every one a browser
 * can run.
 * <p>
 * The methods of an interface that a definition extends, annotated or not, are
 * generated as part of every definition that extends it. Redefining such an
 * interface is handled the same way: the definitions the generated file names
 * that extend it are written again or reported.
 * <p>
 * A method whose imports name a module that can not be found is not written to
 * the file, as the frontend dev server would stop on the import. The module is
 * logged with the error a build stops with, rather than reported as a change a
 * restart applies: the restart stops on it too, until the module is there.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.4
 */
public class JsDefinitionHotswapper implements VaadinHotswapper {

    @Override
    public void onClassesChange(HotswapClassEvent event) {
        Set<Class<?>> changed = event.getChangedClasses();
        // Before anything returns early: a class that is no longer a
        // definition at all may still be listed as a fallback
        updateStringFallbacks(event.getVaadinService(), changed);

        List<Class<?>> definitions = new ArrayList<>(changed.stream()
                .filter(JsDefinitionProxy::isDefinition).toList());
        List<Class<?>> snippetTypes = changed.stream()
                .filter(JsDefinitionProxy::isApplicationSnippetType).toList();
        List<Class<?>> inheritedTypes = changed.stream()
                .filter(JsDefinitionHotswapper::declaresJavaScript).toList();
        if (definitions.isEmpty() && snippetTypes.isEmpty()
                && inheritedTypes.isEmpty()) {
            return;
        }

        VaadinService service = event.getVaadinService();
        Options options = buildOptions(service);

        for (Class<?> definition : findAffectedDefinitions(options,
                snippetTypes, inheritedTypes)) {
            // Not redefined itself, so what was cached of it, such as the
            // identifiers of its functions, is not cleared after the
            // hotswappers run and would still be what the type declared before
            ReflectionCache.clearAll(definition);
            if (!definitions.contains(definition)) {
                definitions.add(definition);
            }
        }
        if (definitions.isEmpty()) {
            return;
        }

        List<Class<?>> missing;
        if (canReplaceInTheBrowser(service)) {
            // Writing the file again is what the browser runs afterwards, and
            // the write leaves the file alone when nothing it holds changed,
            // so what comes back is what could not be applied
            missing = TaskGenerateJsDefinitions.updateJsDefinitions(options,
                    definitions);
            List<Class<?>> unregistered = TaskGenerateJsDefinitions
                    .findUnregisteredImports(options, definitions);
            if (!unregistered.isEmpty()) {
                warnAboutUnregisteredImports(unregistered);
            }
        } else {
            // What a browser has without the dev server is a bundle, which
            // only a build produces, so a change can only be reported
            missing = TaskGenerateJsDefinitions
                    .findMissingFromGeneratedFile(options, definitions);
            List<Class<?>> requiringBundle = new ArrayList<>(
                    findRequiringBundle(options, missing));
            // One whose imports name a module that can not be found is told by
            // the error about the module, which a restart stops on too
            List<Class<?>> resolved = new ArrayList<>(definitions);
            resolved.removeAll(TaskGenerateJsDefinitions
                    .findImportingMissingModule(options, definitions));
            // A function the hotswap marks with requiresBundle keeps its text,
            // so the file still carries it, while the bundle may lack it, as
            // it ran as a string before
            requiringBundle.addAll(resolved.stream()
                    .filter(type -> !requiringBundle.contains(type)
                            && lacksFunctionRequiringBundle(type, service))
                    .toList());
            if (service.getDeploymentConfiguration()
                    .getContentSecurityPolicyMode() != ContentSecurityPolicyMode.OFF) {
                // No string is sent, so what counts is what the bundle has. The
                // generated file is written at every start, while the bundle
                // is kept when it lacks only such JavaScript, so the file is no
                // guide to it
                List<Class<?>> notSent = resolved.stream()
                        .filter(type -> TaskGenerateJsDefinitions
                                .findFunctionsRunningWithoutBundle(type)
                                .stream()
                                .anyMatch(id -> lacksJsFunction(id, service)))
                        .toList();
                if (!notSent.isEmpty()) {
                    warnAboutDefinitionsNotSentAsStrings(notSent);
                }
            }
            missing = requiringBundle;
        }

        if (!missing.isEmpty()) {
            warnAboutMissingDefinitions(missing);
        }
    }

    /**
     * Keeps the @JsStringFallback interfaces the server matches string
     * JavaScript against in step with the changed classes: the list the build
     * wrote, which a service started later reads, and what the running service
     * already read from it.
     */
    private static void updateStringFallbacks(VaadinService service,
            Set<Class<?>> changed) {
        try {
            if (TaskGenerateJsDefinitions
                    .updateStringFallbacks(
                            FrontendUtils.getServletResourceOutputDirectory(
                                    service.getDeploymentConfiguration()),
                            changed)) {
                JsStringFallbacks.reloadFallbacks(service);
            }
        } catch (UncheckedIOException e) {
            getLogger().warn(
                    "Could not update the @JsStringFallback list for the changed classes",
                    e);
        }
    }

    /**
     * Checks whether the given type is an interface with JavaScript of its own
     * or inherited, which is generated as part of the definitions that extend
     * it, whether or not it is a definition itself.
     */
    private static boolean declaresJavaScript(Class<?> type) {
        return type.isInterface()
                && ReflectTools.getCurrentPublicMethods(type).stream().anyMatch(
                        method -> JsCall.declaredExpression(method) != null);
    }

    /**
     * The definitions named by the generated file that have a method returning
     * one of the given snippet types or that extend one of the given
     * interfaces. A name that can not be loaded is skipped: it is a definition
     * that is no longer on the class path.
     */
    private static List<Class<?>> findAffectedDefinitions(Options options,
            List<Class<?>> snippetTypes, List<Class<?>> inheritedTypes) {
        if (snippetTypes.isEmpty() && inheritedTypes.isEmpty()) {
            return List.of();
        }
        List<Class<?>> relatedTypes = new ArrayList<>(snippetTypes);
        relatedTypes.addAll(inheritedTypes);
        List<Class<?>> definitions = new ArrayList<>();
        for (String name : TaskGenerateJsDefinitions
                .findDefinitionNamesInGeneratedFile(options)) {
            Class<?> definition = load(name, relatedTypes);
            if (definition != null && (Arrays.stream(definition.getMethods())
                    .map(Method::getReturnType).anyMatch(snippetTypes::contains)
                    || inheritedTypes.stream()
                            .anyMatch(type -> type != definition
                                    && type.isAssignableFrom(definition)))) {
                definitions.add(definition);
            }
        }
        return definitions;
    }

    /**
     * Loads a definition with the loader of one of the types it may be related
     * to, or with the context class loader, which is what loads the application
     * when the definition comes from it and the related type from a library.
     */
    private static Class<?> load(String name, List<Class<?>> relatedTypes) {
        List<ClassLoader> loaders = new ArrayList<>();
        loaders.add(Thread.currentThread().getContextClassLoader());
        relatedTypes.forEach(type -> loaders.add(type.getClassLoader()));
        for (ClassLoader loader : loaders) {
            if (loader == null) {
                continue;
            }
            try {
                return Class.forName(name, false, loader);
            } catch (ClassNotFoundException | LinkageError e) {
                getLogger().debug("Could not load {} with {}", name, loader, e);
            }
        }
        return null;
    }

    private static boolean canReplaceInTheBrowser(VaadinService service) {
        ApplicationConfiguration configuration = ApplicationConfiguration
                .get(service.getContext());
        return configuration != null && configuration
                .getMode() == Mode.DEVELOPMENT_FRONTEND_LIVERELOAD;
    }

    /**
     * The least the generated file needs to be read and written: where the
     * project is and where its frontend folder is, and a class finder that only
     * finds resources, which tell whether the module of an import is a frontend
     * file of a jar. It finds no classes, since what the file has to hold is
     * passed in rather than scanned for.
     */
    private static Options buildOptions(VaadinService service) {
        AbstractConfiguration configuration = service
                .getDeploymentConfiguration();
        return new Options(service.getContext().getAttribute(Lookup.class),
                new ClassFinder.DefaultClassFinder(service.getClassLoader()),
                configuration.getProjectFolder()).withFrontendDirectory(
                        FrontendUtils.getProjectFrontendDir(configuration));
    }

    /**
     * Picks the definitions with a function that only works from the bundle and
     * that the generated file does not carry, of those the file lacks. The
     * server sends the JavaScript of the other functions as a string when the
     * Content Security Policy mode is {@code off}, so a change to them needs no
     * new bundle, as the check of the development bundle at startup expects.
     * With another mode, they are warned about separately.
     * <p>
     * Package-private so that a case can report every missing definition.
     *
     * @param options
     *            where the generated file is
     * @param missing
     *            the JavaScript definitions the generated file does not carry
     * @return those that need the bundle
     */
    List<Class<?>> findRequiringBundle(Options options,
            List<Class<?>> missing) {
        return TaskGenerateJsDefinitions.findRequiringBundle(options, missing);
    }

    /**
     * Checks whether the development bundle lacks a function of the given
     * definition that only works from the bundle.
     */
    private boolean lacksFunctionRequiringBundle(Class<?> definition,
            VaadinService service) {
        // The identifiers the build gives the functions, which differ from
        // those of the calls for a method that stands in for a string
        return TaskGenerateJsDefinitions
                .findFunctionsRequiringBundle(definition).stream()
                .anyMatch(id -> lacksJsFunction(id, service));
    }

    /**
     * Checks whether the development bundle lacks the function with the given
     * identifier.
     * <p>
     * Package-private so that a case can stand in for the bundle.
     *
     * @param functionId
     *            the identifier of the function, not <code>null</code>
     * @param service
     *            the service of the application, not <code>null</code>
     * @return <code>true</code> if the bundle is known to lack the function
     */
    boolean lacksJsFunction(String functionId, VaadinService service) {
        return BundleUtils.lacksJsFunction(functionId,
                service.getDeploymentConfiguration());
    }

    /**
     * Warns that the bundle does not carry what the given interfaces declare,
     * and that the Content Security Policy mode keeps the server from sending
     * it as a string.
     * <p>
     * Package-private so that what a change is warned about can be asserted.
     *
     * @param definitions
     *            the JavaScript definitions that could otherwise be sent as a
     *            string, never empty
     */
    void warnAboutDefinitionsNotSentAsStrings(List<Class<?>> definitions) {
        warn("The JavaScript declared by {} is not in the development bundle. The Content Security Policy mode does not allow sending it as a string, so a call made through the definition finds no function. "
                + "Restart the application, which rebuilds the bundle with it, or run the application with the frontend dev server to use the changed JavaScript without a restart.",
                definitions);
    }

    /**
     * Warns that the bundle does not carry what the given interfaces declare.
     * <p>
     * Package-private so that what a change is warned about can be asserted.
     *
     * @param definitions
     *            the JavaScript definitions the bundle does not carry, never
     *            empty
     */
    void warnAboutMissingDefinitions(List<Class<?>> definitions) {
        warn("The JavaScript declared by {} is not the JavaScript the frontend bundle carries. "
                + "It is collected into the bundle when the frontend is built, so a call made through the definition keeps running the previous version, finds no function at all, or fails on a module that only the build resolves, until the application is restarted.",
                definitions);
    }

    /**
     * Warns that the given interfaces import modules that the application did
     * not load when it started.
     * <p>
     * Package-private so that what a change is warned about can be asserted.
     *
     * @param definitions
     *            the JavaScript definitions whose modules are not loaded, never
     *            empty
     */
    void warnAboutUnregisteredImports(List<Class<?>> definitions) {
        warn("{} imports a module that the application did not load when it started. "
                + "Modules imported with @JsDefinitionImport are loaded with the views, as a @JsModule is, so a call made through the definition fails until the application is restarted.",
                definitions);
    }

    private static void warn(String message, List<Class<?>> definitions) {
        Logger logger = getLogger();
        if (logger.isWarnEnabled()) {
            logger.warn(message, definitions.stream().map(Class::getName)
                    .collect(Collectors.joining(", ")));
        }
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(JsDefinitionHotswapper.class);
    }
}
