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

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.DomEvent;
import com.vaadin.flow.component.EventData;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.ReflectTools;
import com.vaadin.flow.internal.StringUtil;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsConnectorModule;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.js.internal.JsConnectors;
import com.vaadin.flow.js.internal.JsDefinitionImports;
import com.vaadin.flow.js.internal.JsDefinitionImports.ModuleImport;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.js.internal.JsDefinitionProxy.Kind;
import com.vaadin.flow.js.internal.JsWithExecutionContext;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;

import static com.vaadin.flow.internal.FrontendUtils.GENERATED;
import static com.vaadin.flow.internal.FrontendUtils.JS_DEFINITIONS_FILE_NAME;

/**
 * Generates {@link FrontendUtils#JS_DEFINITIONS_FILE_NAME}, which registers the
 * JavaScript of every {@link JsDefinition} interface on the class path, one
 * that extends {@link JsInvokers}, {@link JsModuleInvokers} or
 * {@link JsSnippets}, as an ordinary function of the bundle: in one registry
 * for the methods that run their JavaScript when called, in another for those
 * of them that are annotated with {@link JsWithExecutionContext} and take the
 * execution context as their first parameter, and in a third for the methods
 * that declare a {@link JsSnippet}, which the client turns into a function when
 * it decodes the snippet. A method declared by an interface with
 * {@link JsDefinitionImport imports} gets what its modules export as
 * parameters, or, for the module an interface that extends
 * {@link JsModuleInvokers} calls, as <code>this</code>. The modules are
 * registered by the chunks of the views that reach the definition, the same way
 * as a {@code @JsModule} of a class that those views reach, see
 * {@link AbstractUpdateImports}. The functions take them from that registry
 * without waiting, and fail when a module is not there. A snippet takes them
 * when the client decodes it. In an invocation, a missing module is logged
 * outside production mode, and the snippet becomes a function that throws the
 * same error. In an event listener, its value is <code>null</code> and the
 * error is reported once, also in production mode. A definition that does not
 * pass {@link JsDefinitionProxy#checkDefinition(Class)} is left out, with an
 * error in the log. A method whose imports name a file of the project or of a
 * jar that can not be found stops the build, as a missing {@code @JsModule}
 * file does, see {@link FrontendModuleResolver#findUnresolvableReason(String)}:
 * it is looked for before the frontend build runs, which would stop on it too
 * but without saying which interface declared the import. A dynamic import of a
 * literal {@code ./} path in the JavaScript of a method is resolved and checked
 * the same way. Otherwise it would resolve against the folder of the generated
 * file.
 * <p>
 * A production build that uses the bytecode scanner renders only the
 * definitions and event types that the scanner reaches from the entry points of
 * the application, together with those of Flow's own jar (the one that holds
 * {@link JsDefinition}), the same way it collects {@code @JsModule}. A class
 * that is only used through reflection is reached by naming it in {@code @Uses}
 * on a class that is reached.
 * <p>
 * The snippet registry also holds the {@link EventData} values and the
 * {@link DomEvent#filter()} of the {@link DomEvent} classes on the class path
 * that the client would otherwise compile from a string, see
 * {@link BundledEventData}, so that the server can send the identifier of a
 * function instead of the value.
 * <p>
 * This is what lets the client run a server-initiated call without compiling
 * anything from a string: the server sends the identifier of the function to
 * run, which is a hash of the JavaScript, and the function is already in the
 * bundle. The call survives a content security policy that does not allow
 * <code>unsafe-eval</code>, the JavaScript an application can be made to run is
 * known when it is built, and what declared it in Java stays there.
 * <p>
 * Outside production mode the file also registers what a developer wrote for
 * each function, so that a message about a call in the browser names it rather
 * than a hash. A production bundle carries the functions alone.
 * <p>
 * Next to the file it writes the identifiers of the functions it registers,
 * which the stats of a bundle list, so that a build can tell whether a bundle
 * carries every function an application needs.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 * 
 * @since 25.4
 */
public class TaskGenerateJsDefinitions extends AbstractTaskClientGenerator {

    // Snippets are evaluated by what they are passed to, which may need their
    // value during an event dispatch, so they are kept apart from the async
    // functions a call runs
    private static final String SNIPPETS = "window.Vaadin.Flow.jsSnippets = window.Vaadin.Flow.jsSnippets || {};";

    // What the declared JavaScript of a function that gets the execution
    // context calls it by
    private static final String EXECUTION_CONTEXT = JsDefinitionImports.EXECUTION_CONTEXT;

    // A function that gets the execution context is kept apart from the
    // others, so that being found here is what tells the client to pass it:
    // nothing in a message can ask for the context to be given to a function
    private static final String WITH_EXECUTION_CONTEXT = "window.Vaadin.Flow.jsDefinitionsWithExecutionContext = window.Vaadin.Flow.jsDefinitionsWithExecutionContext || {};";

    /**
     * The registry that the chunk of a view, or the imports of the application
     * when it loads, fills with the modules that the definitions import, by the
     * path the generated files import each by, so that a call finds its modules
     * without waiting for them.
     */
    static final String MODULE_REGISTRY = "window.Vaadin.Flow.jsDefinitionModules";

    // Takes the modules of a call from the registry. A module that no loaded
    // chunk registered fails the call, as a @JsModule that no loaded chunk
    // imports leaves its component without its JavaScript. The message names
    // the module rather than what declared the call, which a production
    // browser is not told.
    private static final String GET_REGISTERED_MODULES = "window.Vaadin.Flow.getJsDefinitionModules = window.Vaadin.Flow.getJsDefinitionModules || function (keys) { return keys.map((key) => { if (!Object.hasOwn("
            + MODULE_REGISTRY
            + ", key)) { throw new Error(`${key} is not loaded, %s.`); } return "
            + MODULE_REGISTRY + "[key]; }); };";

    // Why a module is not registered. In production, no view that reaches
    // its definition was shown. Development registers every module it finds
    // when the application starts, so one is missing after a class changed
    // while it runs, which a restart picks up.
    private static final String UNREGISTERED_IN_PRODUCTION = "since no view shown so far loaded it. A module is loaded with the views that reach the @JsDefinition that imports it, as a @JsModule is";

    private static final String UNREGISTERED_IN_DEVELOPMENT = "since it was not registered when the application started. A restart registers it after a hotswap";

    private static final List<String> HEADER = List.of("// @ts-nocheck",
            "window.Vaadin = window.Vaadin || {};",
            "window.Vaadin.Flow = window.Vaadin.Flow || {};",
            "window.Vaadin.Flow.jsDefinitions = window.Vaadin.Flow.jsDefinitions || {};",
            SNIPPETS, WITH_EXECUTION_CONTEXT,
            MODULE_REGISTRY + " = " + MODULE_REGISTRY + " || {};");

    // What a message about a call names it by, which is of no use to a browser
    // running the application and is left out of a production bundle
    private static final String NAMES = "window.Vaadin.Flow.jsDefinitionNames = window.Vaadin.Flow.jsDefinitionNames || {};";

    private static final String MISPLACED_IMPORT_ADVICE = ", as the"
            + " annotation works only on interfaces. Put it on the interface"
            + " whose methods use the imported names: a definition that"
            + " extends JsInvokers, JsModuleInvokers or JsSnippets, or an"
            + " interface it extends.";

    // What to do once a missing module is added, as nothing writes the
    // JavaScript of the definition when it appears
    private static final String MISSING_MODULE_WRITE_ADVICE = "After you"
            + " add the module, restart the application or change the"
            + " definition again, so that its JavaScript is written.";

    // Without the dev server, only a build puts the JavaScript into what the
    // browser runs
    private static final String MISSING_MODULE_BUILD_ADVICE = "After you"
            + " add the module, restart the application, so that the bundle"
            + " is built with its JavaScript.";

    // A dynamic import of a string or template literal, matched against code
    // whose comments and literal contents are blanked, so the literal is the
    // quotes with blanks between them. Not a method named import.
    private static final Pattern DYNAMIC_IMPORT = Pattern.compile(
            "(?<![\\w$.])import\\s*\\(\\s*(['\"`])[^'\"`]*\\1(?=\\s*[),])");

    // Only the schemes the browser loads by itself: the build resolves others,
    // such as virtual: of a Vite plugin
    private static final Pattern URL_SCHEME = Pattern
            .compile("(?i)(?:https?|data|blob):");

    // Every import( and import.meta in the raw JavaScript, also one in a
    // comment, a string or after a regular expression literal, which the
    // blanking of comments and strings can not tell apart
    private static final Pattern ANY_IMPORT_CALL = Pattern
            .compile("(?<![\\w$.])import\\s*\\(");
    private static final Pattern IMPORT_META = Pattern
            .compile("(?<![\\w$.])import\\s*\\.\\s*meta(?![\\w$])");

    // A name as nameOf renders it, with the interface it names in the group
    private static final Pattern DEFINITION_NAME = Pattern.compile(
            "^window\\.Vaadin\\.Flow\\.jsDefinitionNames\\[\"[^\"]*\"\\] = \"([^\"/]+)\\.[^.\"/]+/\\d+\";$",
            Pattern.MULTILINE);

    /**
     * The file next to the generated one that lists the identifiers of the
     * functions it registers, under {@value #FUNCTION_IDS_KEY}, which
     * vite.generated.ts copies into the stats of a bundle. A file written for a
     * development bundle also has the names the generated file registers, by
     * identifier, under {@value #NAMES_KEY}. Like the bundle, a file written
     * for production lists what a browser can run and nothing of what declared
     * it.
     */
    static final String FUNCTION_IDS_FILE_NAME = "vaadin-js-definition-ids.json";

    static final String FUNCTION_IDS_KEY = "functionIds";

    static final String NAMES_KEY = "names";

    /**
     * The key of the paths of the modules that the functions import in the file
     * next to the generated one, which vite.generated.ts hashes the frontend
     * files of, as it does for the imports of the application, so that a build
     * can tell whether the bundle carries what they are now.
     */
    static final String IMPORTS_KEY = "imports";

    // What a message about the module of a connector names as the method that
    // uses it, as no method of the definition declares the import
    private static final String CONNECTOR_METHOD = "initializeConnector";

    /**
     * What turns the module of a {@link JsDefinitionImport} into the path the
     * generated file imports it by, and tells why a module can not be found.
     *
     * @param toImport
     *            gives the path to import a module by
     * @param findUnresolvableReason
     *            gives why a module can not be found, or <code>null</code> when
     *            it can
     * @param findUndeclaredPackage
     *            gives the npm package of a module that the project does not
     *            declare, or <code>null</code>
     */
    private record ImportResolver(UnaryOperator<String> toImport,
            Function<String, @Nullable String> findUnresolvableReason,
            Function<String, @Nullable String> findUndeclaredPackage) {
    }

    // The modules of imports are rendered as declared and taken to be there,
    // which is enough for what has no files to resolve them against
    private static final ImportResolver AS_DECLARED = new ImportResolver(
            UnaryOperator.identity(), module -> null, module -> null);

    // Writing this file again while the application runs replaces it in the
    // browser that has it: everything above only writes into the registry, so
    // the module can accept its own update and nothing else has to be reloaded
    // for a changed declaration to take effect. The dev server drops the block
    // from a production build, where import.meta.hot is not defined.
    // The export is for https://github.com/vaadin/flow/issues/14184
    private static final List<String> FOOTER = List.of("if (import.meta.hot) {",
            "  import.meta.hot.accept();", "}", "export {};");

    private final Options options;

    TaskGenerateJsDefinitions(Options options) {
        this.options = options;
    }

    /**
     * The generated file and the identifiers of the functions it registers,
     * each with what declares its JavaScript.
     *
     * @param content
     *            the content of the generated file
     * @param functionIds
     *            the binary name of the class that declares the JavaScript of
     *            each function the file registers, by the identifier of the
     *            function, in the order of the file
     * @param names
     *            what a message about a call may name each function by, by its
     *            identifier: one name per declaration, in the order of the
     *            file, so the last is the one the file registers; empty when
     *            the file registers no names
     * @param imports
     *            the paths of the modules that the functions import, as the
     *            file imports them but without a query, sorted; empty when they
     *            import nothing
     * @param issues
     *            what to log about the definitions and the modules that the
     *            functions import, which a caller that writes the file logs, so
     *            that a build rendering the file more than once logs it once
     * @param requiringBundle
     *            the identifiers of the functions whose JavaScript only works
     *            from the bundle, so the bundle must include them; the others
     *            can be sent as a string when the bundle lacks them and the
     *            Content Security Policy mode allows it. At runtime the server
     *            checks only whether a definition can run without the bundle at
     *            all. It does not check the JavaScript itself. So when the
     *            bundle lacks a function that only works from the bundle, such
     *            as one with a dynamic import that only the build resolves, the
     *            server still sends that function as a string
     */
    record Rendered(String content, Map<String, String> functionIds,
            Map<String, List<String>> names, List<String> imports,
            Issues issues, Set<String> requiringBundle) {
    }

    /**
     * One function the file registers: its identifier, the binary name of the
     * class that declares its JavaScript, the name it registers for it or
     * <code>null</code> when it registers none, what it is written as, the
     * paths of the modules it imports, and which module it imports can not be
     * found and why, which stops a build and keeps it out of a file written
     * while the application runs, and whether its JavaScript only works from
     * the bundle.
     */
    private record RenderedFunction(String id, String declaredBy, String name,
            String text, List<String> imports, @Nullable ImportIssue unresolved,
            List<ImportIssue> undeclaredPackages, boolean requiresBundle) {
    }

    /**
     * Something to tell about a module that a method of a definition imports:
     * the definition, the method, the interface that declares the import, the
     * module as it is declared, why the module can not be found or the npm
     * package it names that the project does not declare, and what declares the
     * import, such as {@code @JsDefinitionImport}.
     */
    record ImportIssue(String definition, String method, String importedBy,
            String module, String detail, ImportKind declaredWith) {
    }

    /**
     * What declares that a function imports a module, with how a message names
     * it.
     */
    enum ImportKind {
        ANNOTATION("@JsDefinitionImport"),
        EXPRESSION("import() in @JsExpression"),
        CONNECTOR("@JsConnectorModule");

        private final String description;

        ImportKind(String description) {
            this.description = description;
        }

        @Override
        public String toString() {
            return description;
        }
    }

    /**
     * A dynamic import in JavaScript whose module is a literal path: the path
     * as written, and the index of the opening and after the closing quote of
     * the literal.
     */
    record DynamicImport(String path, int start, int end) {
    }

    /**
     * A definition left out because what it declares is wrong: its binary name
     * and why.
     */
    record InvalidDefinition(String definition, String reason) {
    }

    /**
     * What is wrong in what the classes declare, which is an error: the
     * definitions left out because what they declare is wrong, and, stopping
     * the build, the functions whose imports name a module that can not be
     * found and the classes with a {@link JsDefinitionImport} that no
     * definition can extend. Then the functions kept although they import an
     * npm package that the project does not declare, which is told only at
     * debug level: the package may be installed as a dependency of another one,
     * or the module may be a Vite alias, and if it is neither, the frontend
     * build stops on it.
     * <p>
     * What is left out is logged as one error listing each definition, sorted
     * by name, and the build stops with one message listing the modules that
     * can not be found by definition and the misplaced imports by class, so
     * that a build with many mistakes stays readable. A module is listed once
     * for every definition importing it, naming the methods.
     */
    record Issues(List<InvalidDefinition> invalid, List<ImportIssue> unresolved,
            List<String> misplacedImports,
            List<ImportIssue> undeclaredPackages) {

        private static Issues of(List<InvalidDefinition> invalid,
                Collection<RenderedFunction> functions,
                List<String> misplacedImports) {
            List<ImportIssue> unresolved = new ArrayList<>();
            List<ImportIssue> undeclaredPackages = new ArrayList<>();
            for (RenderedFunction function : functions) {
                if (function.unresolved() != null) {
                    unresolved.add(function.unresolved());
                }
                undeclaredPackages.addAll(function.undeclaredPackages());
            }
            return new Issues(List.copyOf(invalid), List.copyOf(unresolved),
                    List.copyOf(misplacedImports),
                    List.copyOf(undeclaredPackages));
        }

        /**
         * Logs what is wrong, except what stops the build, which
         * {@link #failOnBuildErrors()} and {@link #logMissingModules(String)}
         * tell.
         */
        void log() {
            Logger logger = getLogger();
            logList(logger, invalid.size() == 1
                    ? "Leaving the JavaScript of this definition out of the"
                            + " bundle, so calling it fails:"
                    : "Leaving the JavaScript of these definitions out of the"
                            + " bundle, so calling them fails:",
                    invalid.stream()
                            .sorted(Comparator
                                    .comparing(InvalidDefinition::definition))
                            .map(definition -> definition.definition() + ": "
                                    + withoutName(definition))
                            .toList());
            if (logger.isDebugEnabled()) {
                groupByMethods(undeclaredPackages).forEach((issue,
                        methods) -> logger.debug(String.format(
                                "The module '%s' that %s imports with"
                                        + " %s for %s (%s)"
                                        + " names the npm package '%s', which"
                                        + " is not a dependency of the project."
                                        + " Keeping the JavaScript, as the"
                                        + " package may be installed with"
                                        + " another one or the module may be a"
                                        + " Vite alias. If it is needed, add it"
                                        + " with @NpmPackage or to package.json",
                                issue.module(), issue.importedBy(),
                                issue.declaredWith(), issue.definition(),
                                describeMethods(methods), issue.detail())));
            }
        }

        /**
         * Stops the build when a module that a function imports can not be
         * found, as for a missing {@code @JsModule} file, with a message that
         * names the definitions, their methods and the modules, or when a class
         * has a {@link JsDefinitionImport}, with a message that names the
         * classes and says where the annotation goes.
         *
         * @throws ExecutionFailedException
         *             when a module can not be found or a class has the
         *             annotation
         */
        void failOnBuildErrors() throws ExecutionFailedException {
            String message = Stream
                    .of(describeMissingModules(), describeMisplacedImports())
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining(System.lineSeparator()));
            if (!message.isEmpty()) {
                throw new ExecutionFailedException(message);
            }
        }

        /**
         * Logs the modules that the functions import and that can not be found,
         * for a caller that handles a change while the application runs and can
         * not stop a build, with the message {@link #failOnBuildErrors()} stops
         * it with and the given advice on what to do once the module is there,
         * as nothing applies the functions when it appears.
         *
         * @param advice
         *            what to do once the module is there, not <code>null</code>
         */
        void logMissingModules(String advice) {
            String message = describeMissingModules();
            if (message != null) {
                getLogger().error(message + System.lineSeparator() + advice);
            }
        }

        // One item per definition and module, sorted by definition
        private @Nullable String describeMissingModules() {
            List<String> items = groupByMethods(unresolved).entrySet().stream()
                    .sorted(Comparator
                            .comparing(entry -> entry.getKey().definition()))
                    .map(entry -> {
                        ImportIssue issue = entry.getKey();
                        return String.format(
                                "%s (%s): the module '%s' that %s imports with"
                                        + " %s can not be found, as %s",
                                issue.definition(),
                                describeMethods(entry.getValue()),
                                issue.module(),
                                issue.importedBy().equals(issue.definition())
                                        ? "it"
                                        : issue.importedBy(),
                                issue.declaredWith(), issue.detail());
                    }).toList();
            return describeList(items.size() == 1
                    ? "Can not find the module that this JavaScript definition"
                            + " imports:"
                    : "Can not find the modules that these JavaScript"
                            + " definitions import:",
                    items);
        }

        private @Nullable String describeMisplacedImports() {
            return describeList(
                    misplacedImports.size() == 1
                            ? "Can not use @JsDefinitionImport on this class"
                                    + MISPLACED_IMPORT_ADVICE
                            : "Can not use @JsDefinitionImport on these classes"
                                    + MISPLACED_IMPORT_ADVICE,
                    misplacedImports.stream().sorted().toList());
        }

        // One entry rather than one per item, and none when there is none
        private static void logList(Logger logger, String heading,
                List<String> items) {
            String message = describeList(heading, items);
            if (message != null) {
                logger.error(message);
            }
        }

        private static @Nullable String describeList(String heading,
                List<String> items) {
            if (items.isEmpty()) {
                return null;
            }
            StringBuilder message = new StringBuilder(heading);
            items.forEach(item -> message.append(System.lineSeparator())
                    .append(" - ").append(item));
            return message.toString();
        }

        // The issues with no method, by the methods they are about
        private static Map<ImportIssue, Set<String>> groupByMethods(
                List<ImportIssue> issues) {
            Map<ImportIssue, Set<String>> grouped = new LinkedHashMap<>();
            issues.forEach(
                    issue -> grouped.computeIfAbsent(
                            new ImportIssue(issue.definition(), "",
                                    issue.importedBy(), issue.module(),
                                    issue.detail(), issue.declaredWith()),
                            key -> new TreeSet<>()).add(issue.method()));
            return grouped;
        }

        private static String describeMethods(Set<String> methods) {
            return (methods.size() == 1 ? "method " : "methods ")
                    + String.join(", ", methods);
        }

        // The item names the definition, which the reason mostly starts with
        private static String withoutName(InvalidDefinition definition) {
            String name = definition.definition() + " ";
            return definition.reason().startsWith(name)
                    ? definition.reason().substring(name.length())
                    : definition.reason();
        }
    }

    @Override
    public void execute() throws ExecutionFailedException {
        Rendered rendered = render();
        rendered.issues().log();
        rendered.issues().failOnBuildErrors();
        File functionIdsFile = new File(getGeneratedFile().getParentFile(),
                FUNCTION_IDS_FILE_NAME);
        try {
            writeIfChanged(getGeneratedFile(), rendered.content());
            ObjectNode ids = JacksonUtils.createObjectNode();
            ArrayNode functionIds = ids.putArray(FUNCTION_IDS_KEY);
            rendered.functionIds().keySet().forEach(functionIds::add);
            if (!rendered.names().isEmpty()) {
                ObjectNode names = ids.putObject(NAMES_KEY);
                rendered.names().forEach((id, declared) -> names.put(id,
                        declared.get(declared.size() - 1)));
            }
            if (!rendered.imports().isEmpty()) {
                ArrayNode imports = ids.putArray(IMPORTS_KEY);
                rendered.imports().forEach(imports::add);
            }
            writeIfChanged(functionIdsFile, JacksonUtils.toFileJson(ids));
        } catch (IOException exception) {
            throw new ExecutionFailedException("Error writing '"
                    + getGeneratedFile() + "' or '" + functionIdsFile + "'",
                    exception);
        }
        writeStringFallbacks();
    }

    /**
     * Lists the {@link JsStringFallback} interfaces for the server, which reads
     * the list instead of scanning for them, after checking that each of them
     * can stand in for a string call. The interfaces are also definitions, so
     * the file generated above already carries their functions.
     */
    private void writeStringFallbacks() throws ExecutionFailedException {
        // Only a build that writes the stats file and the token file has a
        // folder for what the server reads
        File resourceOutputDirectory = options.getResourceOutputDirectory();
        if (resourceOutputDirectory == null) {
            return;
        }
        List<Class<?>> fallbacks = options.getClassFinder()
                .getAnnotatedClasses(JsStringFallback.class).stream()
                .sorted(Comparator.comparing(Class::getName)).toList();
        try {
            JsStringFallbacks.collectFallbacks(fallbacks);
        } catch (IllegalArgumentException e) {
            throw new ExecutionFailedException(e.getMessage(), e);
        }
        try {
            writeStringFallbackNames(resourceOutputDirectory,
                    fallbacks.stream().map(Class::getName).toList());
        } catch (UncheckedIOException e) {
            throw new ExecutionFailedException(e.getMessage(), e);
        }
    }

    /**
     * Brings the list of {@link JsStringFallback} interfaces up to date after
     * classes changed while the application runs, without scanning: a changed
     * class is listed when it carries the annotation and left out when it does
     * not any longer.
     * <p>
     * The list is not checked here, since no build is running that could fail;
     * the server checks it when it reads it.
     *
     * @param resourceOutputDirectory
     *            the folder the list is in, as the build writes it, not
     *            <code>null</code>
     * @param changedClasses
     *            the classes that changed, not <code>null</code>
     * @return whether one of the classes is or was listed, or is an interface
     *         that a listed interface extends, so that the server has to read
     *         the list again, even when only the methods of a listed interface
     *         changed
     * @throws UncheckedIOException
     *             if the list can not be read or written
     */
    public static boolean updateStringFallbacks(File resourceOutputDirectory,
            Collection<Class<?>> changedClasses) {
        Set<String> names = new TreeSet<>(
                readStringFallbackNames(resourceOutputDirectory));
        boolean affected = false;
        for (Class<?> changed : changedClasses) {
            boolean listed = names.remove(changed.getName());
            if (changed.isAnnotationPresent(JsStringFallback.class)) {
                names.add(changed.getName());
                listed = true;
            }
            affected |= listed;
        }
        if (affected) {
            writeStringFallbackNames(resourceOutputDirectory,
                    List.copyOf(names));
            return true;
        }
        // A listed interface also stands in with what it inherits, so a
        // change to an interface it extends changes what it declares
        return changedClasses.stream().filter(Class::isInterface)
                .anyMatch(changed -> names.stream()
                        .anyMatch(name -> isSubtype(name, changed)));
    }

    private static boolean isSubtype(String name, Class<?> type) {
        try {
            return type.isAssignableFrom(
                    Class.forName(name, false, type.getClassLoader()));
        } catch (ClassNotFoundException | LinkageError e) {
            // Not visible to the loader of the type, so it can not extend it
            return false;
        }
    }

    private static List<String> readStringFallbackNames(
            File resourceOutputDirectory) {
        File file = new File(resourceOutputDirectory,
                Constants.JS_STRING_FALLBACKS_FILE);
        if (!file.exists()) {
            return List.of();
        }
        try {
            return JacksonUtils.getMapper().readTree(file).valueStream()
                    .map(JsonNode::asString).toList();
        } catch (JacksonException e) {
            throw new UncheckedIOException(
                    new IOException("Could not read " + file, e));
        }
    }

    private static void writeStringFallbackNames(File resourceOutputDirectory,
            List<String> names) {
        File file = new File(resourceOutputDirectory,
                Constants.JS_STRING_FALLBACKS_FILE);
        try {
            if (names.isEmpty()) {
                Files.deleteIfExists(file.toPath());
                return;
            }
            ArrayNode list = JacksonUtils.createArrayNode();
            names.forEach(list::add);
            FileIOUtils.writeIfChanged(file, list.toPrettyString());
        } catch (IOException e) {
            throw new UncheckedIOException("Error writing " + file, e);
        }
    }

    @Override
    protected String getFileContent() {
        return render().content();
    }

    /**
     * Renders the file for the definitions and event types on the class path,
     * or, for an optimized production bundle, for those of them the application
     * can reach, those of Flow's own jar and the {@link JsStringFallback}
     * interfaces.
     *
     * @return the content of the file and the functions it registers
     */
    Rendered render() {
        // Generating the file is scanning for what goes into it, which a
        // caller that writes it again while the application runs does not do:
        // it passes the definitions in, through updateJsDefinitions
        ClassFinder classFinder = Objects.requireNonNull(
                options.getClassFinder(),
                "Generating the file needs a class finder to scan for the JavaScript definitions with");
        Collection<Class<?>> definitions = classFinder
                .getAnnotatedClasses(JsDefinition.class);
        Collection<Class<?>> eventTypes = findDomEventTypes(classFinder);
        Collection<Class<?>> misplacedImports = findMisplacedImports(
                classFinder);
        if (options.isProductionMode() && options.isUseByteCodeScanner()) {
            // An optimized production bundle carries what the application can
            // reach, as it does for @JsModule, so that a library declaring
            // JavaScript the application does not use leaves the bundle as it
            // is. Development keeps everything: the dev server calls
            // definitions of its own that no entry point leads to, and a
            // hotswapped class may start using any definition.
            Predicate<Class<?>> needed = createNeededFilter(classFinder);
            definitions = definitions.stream().filter(needed).toList();
            eventTypes = eventTypes.stream().filter(needed).toList();
            // Like a definition, a class the application does not reach stops
            // no build, so an unused part of an add-on can not break it
            misplacedImports = misplacedImports.stream().filter(needed)
                    .toList();
        }
        return render(definitions, eventTypes, !options.isProductionMode(),
                createImportResolver(options, true), misplacedImports.stream()
                        .map(Class::getName).sorted().toList());
    }

    /**
     * The classes annotated with {@link JsDefinitionImport}, which no
     * definition can extend, so their imports are never used. They stop the
     * build, as a missing {@code @JsModule} file does, also when the class
     * comes from a jar, but in an optimized production build only when the
     * application reaches the class, as for a definition. A mistake on an
     * interface is reported by the definitions that extend it, as for any other
     * mistake in what a definition declares.
     */
    private static List<Class<?>> findMisplacedImports(
            ClassFinder classFinder) {
        Set<Class<?>> annotated = new LinkedHashSet<>(
                classFinder.getAnnotatedClasses(JsDefinitionImport.class));
        annotated.addAll(classFinder
                .getAnnotatedClasses(JsDefinitionImport.Container.class));
        return annotated.stream().filter(type -> !type.isInterface()).toList();
    }

    /**
     * Collects the modules that the given JavaScript definitions import, as
     * declared, from every interface that declares a method of the definition
     * and from the {@link JsConnectorModule} of the definition, so that the
     * chunks reaching a definition can register them. A definition that imports
     * nothing, or that does not pass
     * {@link JsDefinitionProxy#checkDefinition(Class)}, is left out:
     * {@link #render()} reports the latter.
     *
     * @param definitions
     *            the JavaScript definitions, not <code>null</code>
     * @return the modules of each definition that imports any, in the order of
     *         its imports, by the binary name of the definition
     */
    static Map<String, List<String>> collectModuleImports(
            Collection<Class<?>> definitions) {
        Map<String, List<String>> modules = new TreeMap<>();
        for (Class<?> definition : definitions) {
            try {
                JsDefinitionProxy.checkDefinition(definition);
            } catch (IllegalArgumentException e) {
                continue;
            }
            Set<String> from = new LinkedHashSet<>();
            ReflectTools.getCurrentPublicMethods(definition).stream()
                    .filter(method -> JsCall.declaredExpression(method) != null)
                    .map(Method::getDeclaringClass).distinct()
                    .flatMap(declaring -> JsDefinitionImports.collect(declaring)
                            .stream())
                    .map(ModuleImport::from).forEach(from::add);
            JsConnectorModule connectorModule = JsConnectors
                    .findConnectorModule(definition);
            if (connectorModule != null) {
                from.add(connectorModule.value());
            }
            if (!from.isEmpty()) {
                modules.put(definition.getName(), List.copyOf(from));
            }
        }
        return modules;
    }

    /**
     * Resolves the module of a {@link JsDefinitionImport} to the path the
     * generated file imports it by, and tells why it can not be found.
     *
     * @param scanPackages
     *            whether the npm packages the project depends on include those
     *            that a build writes into package.json later, rather than only
     *            those in package.json, as when the application runs
     */
    private static ImportResolver createImportResolver(Options options,
            boolean scanPackages) {
        FrontendModuleResolver resolver = new FrontendModuleResolver(options,
                getLogger(), () -> findDeclaredPackages(options, scanPackages));
        return new ImportResolver(resolver::resolveImport,
                resolver::findUnresolvableReason,
                resolver::findUndeclaredPackage);
    }

    /**
     * The names of the npm packages the project depends on: those in its
     * package.json and, when scanning, those that the build adds to it later,
     * which are the defaults of Flow and those the classes declare with
     * {@code @NpmPackage}. What is installed is not looked at, as npm installs
     * after this runs. A production build removes a package.json it created, so
     * the next build starts without one.
     *
     * @return the names, or <code>null</code> when they can not be told
     */
    private static @Nullable Set<String> findDeclaredPackages(Options options,
            boolean scan) {
        File npmFolder = options.getNpmFolder();
        File packageJson = npmFolder == null ? null
                : new File(npmFolder, Constants.PACKAGE_JSON);
        boolean hasPackageJson = packageJson != null && packageJson.isFile();
        if (!hasPackageJson && !scan) {
            return null;
        }
        try {
            Set<String> packages = new HashSet<>();
            if (hasPackageJson) {
                JsonNode json = JacksonUtils.readTree(Files.readString(
                        packageJson.toPath(), StandardCharsets.UTF_8));
                for (String key : List.of(NodeUpdater.DEPENDENCIES,
                        NodeUpdater.DEV_DEPENDENCIES)) {
                    JsonNode dependencies = json.get(key);
                    if (dependencies != null && dependencies.isObject()) {
                        packages.addAll(JacksonUtils.getKeys(dependencies));
                    }
                }
            }
            if (scan) {
                NodeUpdater packageUpdater = new TaskUpdatePackages(options);
                packages.addAll(
                        packageUpdater.getDefaultDependencies().keySet());
                packages.addAll(
                        packageUpdater.getDefaultDevDependencies().keySet());
                FrontendDependenciesScanner scanner = options
                        .getFrontendDependenciesScanner();
                packages.addAll(scanner.getPackages().keySet());
                packages.addAll(scanner.getDevPackages().keySet());
            }
            return packages;
        } catch (IOException | RuntimeException e) {
            getLogger().debug("Could not tell the npm packages of the project",
                    e);
            return null;
        }
    }

    /**
     * What an optimized bundle carries the JavaScript of: the classes the
     * bytecode scanner reaches from the entry points of the application, every
     * class of Flow's own jar, and every {@link JsStringFallback} interface.
     * Flow calls some of its definitions from request handlers that no entry
     * point leads to, and its own JavaScript is what the framework needs to
     * work. A fallback interface is found by the string an add-on sends rather
     * than through a class reference, and the server is told about all of them,
     * so the bundle has to carry their functions too.
     */
    private Predicate<Class<?>> createNeededFilter(ClassFinder classFinder) {
        Set<String> reached = options.getFrontendDependenciesScanner()
                .getClasses();
        URL flowLocation;
        try {
            flowLocation = findLocation(
                    classFinder.loadClass(JsDefinition.class.getName()));
        } catch (ClassNotFoundException e) {
            // Nothing can declare a definition without the annotation
            flowLocation = null;
        }
        URL flow = flowLocation;
        return type -> reached.contains(type.getName())
                || type.isAnnotationPresent(JsStringFallback.class)
                || Objects.equals(flow, findLocation(type));
    }

    private static URL findLocation(Class<?> type) {
        CodeSource codeSource = type.getProtectionDomain().getCodeSource();
        return codeSource == null ? null : codeSource.getLocation();
    }

    /**
     * Renders the file that registers the JavaScript of the given definition
     * interfaces.
     * <p>
     * Package private: what regenerating the file outside a build looks like is
     * {@link #updateJsDefinitions(Options, Collection)}, which goes through
     * this.
     *
     * @param definitions
     *            the JavaScript definitions to render, not <code>null</code>
     * @param withNames
     *            whether to register what a message about a call names it by,
     *            which is for a development bundle
     * @return the content of the generated file
     */
    static String renderFileContent(Collection<Class<?>> definitions,
            boolean withNames) {
        return renderFileContent(definitions, List.of(), withNames);
    }

    /**
     * Renders the file that registers the JavaScript of the given definition
     * interfaces and the {@link EventData} values of the given event types that
     * {@link BundledEventData} puts into the bundle.
     *
     * @param definitions
     *            the JavaScript definitions to render, not <code>null</code>
     * @param eventTypes
     *            the classes annotated with {@link DomEvent} to render the
     *            event data of, not <code>null</code>
     * @param withNames
     *            whether to register what a message about a call names it by,
     *            which is for a development bundle
     * @return the content of the generated file
     */
    static String renderFileContent(Collection<Class<?>> definitions,
            Collection<Class<?>> eventTypes, boolean withNames) {
        return render(definitions, eventTypes, withNames).content();
    }

    /**
     * Renders the file that registers the JavaScript of the given definition
     * interfaces and the {@link EventData} values of the given event types that
     * {@link BundledEventData} puts into the bundle, together with the
     * identifiers of the functions it registers.
     *
     * @param definitions
     *            the JavaScript definitions to render, not <code>null</code>
     * @param eventTypes
     *            the classes annotated with {@link DomEvent} to render the
     *            event data of, not <code>null</code>
     * @param withNames
     *            whether to register what a message about a call names it by,
     *            which is for a development bundle
     * @return the content of the file and the functions it registers
     */
    static Rendered render(Collection<Class<?>> definitions,
            Collection<Class<?>> eventTypes, boolean withNames) {
        return render(definitions, eventTypes, withNames, AS_DECLARED);
    }

    /**
     * Renders the file that registers the JavaScript of the given definition
     * interfaces and the {@link EventData} values of the given event types that
     * {@link BundledEventData} puts into the bundle, together with the
     * identifiers of the functions it registers.
     *
     * @param definitions
     *            the JavaScript definitions to render, not <code>null</code>
     * @param eventTypes
     *            the classes annotated with {@link DomEvent} to render the
     *            event data of, not <code>null</code>
     * @param withNames
     *            whether to register what a message about a call names it by,
     *            which is for a development bundle
     * @param importResolver
     *            turns the module of a {@link JsDefinitionImport} into the path
     *            the file imports it by and tells why it can not be found, not
     *            <code>null</code>
     * @return the content of the file and the functions it registers
     */
    static Rendered render(Collection<Class<?>> definitions,
            Collection<Class<?>> eventTypes, boolean withNames,
            ImportResolver importResolver) {
        return render(definitions, eventTypes, withNames, importResolver,
                List.of());
    }

    // With the given misplaced imports among what is wrong
    private static Rendered render(Collection<Class<?>> definitions,
            Collection<Class<?>> eventTypes, boolean withNames,
            ImportResolver importResolver, List<String> misplacedImports) {
        List<RenderedFunction> functions = new ArrayList<>();
        List<InvalidDefinition> invalid = new ArrayList<>();
        definitions.stream().sorted(Comparator.comparing(Class::getName))
                .forEach(definition -> functions.addAll(renderFunctions(
                        definition, withNames, importResolver, invalid::add)));
        functions.addAll(
                renderEventDataFunctions(eventTypes, definitions, withNames));

        List<String> lines = new ArrayList<>(renderHeader(withNames));
        Set<String> requiringBundle = new TreeSet<>();
        Map<String, String> functionIds = new LinkedHashMap<>();
        Map<String, List<String>> names = new LinkedHashMap<>();
        Set<String> imports = new TreeSet<>();
        Set<String> written = new HashSet<>();
        for (RenderedFunction function : functions) {
            // Without a query, such as ?inline, as the file names it
            function.imports().stream().map(FrontendModuleResolver::stripQuery)
                    .forEach(imports::add);
            // A function an interface inherits, or that another interface
            // declares too, is the same text again, which only adds to the
            // bundle. With names, the text of each also names what declares
            // it, so it differs.
            if (written.add(function.text())) {
                lines.addAll(Arrays
                        .asList(function.text().split(System.lineSeparator())));
            }
            // The identifier is a hash of the JavaScript, so a function
            // declared twice is one function, which the first one names
            functionIds.putIfAbsent(function.id(), function.declaredBy());
            if (function.requiresBundle()) {
                requiringBundle.add(function.id());
            }
            if (function.name() != null) {
                // The file assigns the name of each, so the last one is what
                // a browser has, and any of them is right for the function
                names.computeIfAbsent(function.id(), id -> new ArrayList<>())
                        .add(function.name());
            }
        }
        lines.addAll(FOOTER);
        return new Rendered(String.join(System.lineSeparator(), lines),
                functionIds, names, List.copyOf(imports),
                Issues.of(invalid, functions, misplacedImports),
                Set.copyOf(requiringBundle));
    }

    /**
     * Renders one snippet per distinct {@link EventData} value and
     * {@link DomEvent#filter()} of the given event types that
     * {@link BundledEventData} puts into the bundle, under the identifier the
     * server sends for it. The snippet captures nothing, and the function it
     * evaluates to is called with the event and the element, the same names the
     * client compiles such a value with.
     */
    private static List<RenderedFunction> renderEventDataFunctions(
            Collection<Class<?>> eventTypes, Collection<Class<?>> definitions,
            boolean withNames) {
        // By identifier, for an output that does not depend on the order of
        // the scan, each with the first event type that declares it
        Map<String, String> expressions = new TreeMap<>();
        Map<String, String> declaredBy = new HashMap<>();
        Map<String, String> declaringClassOf = new HashMap<>();
        eventTypes.stream().sorted(Comparator.comparing(Class::getName))
                .forEach(eventType -> {
                    findBundledEventData(eventType).forEach(eventData -> {
                        // A value mapped to an element shares the function
                        // of its expression, and the client maps what the
                        // function returns
                        String functionId = BundledEventData
                                .getFunctionId(eventData);
                        expressions.putIfAbsent(functionId,
                                BundledEventData.getExpression(eventData));
                        declaringClassOf.putIfAbsent(functionId,
                                eventType.getName());
                        declaredBy.putIfAbsent(functionId,
                                eventType.getName()
                                        + " @EventData(\"" + BundledEventData
                                                .getExpression(eventData)
                                        + "\")");
                    });
                    String filter = BundledEventData
                            .getBundledFilter(eventType);
                    if (filter != null) {
                        String functionId = BundledEventData
                                .getFunctionId(filter);
                        expressions.putIfAbsent(functionId, filter);
                        declaringClassOf.putIfAbsent(functionId,
                                eventType.getName());
                        declaredBy.putIfAbsent(functionId, eventType.getName()
                                + " @DomEvent(filter = \"" + filter + "\")");
                    }
                });
        // The filters and event data an application declares for an add-on
        // that sets them as strings are the same functions
        definitions.stream()
                .filter(definition -> definition
                        .isAnnotationPresent(JsStringFallback.class))
                .sorted(Comparator.comparing(Class::getName))
                .flatMap(definition -> findFallbackEventData(definition)
                        .stream())
                .forEach(data -> {
                    expressions.putIfAbsent(data.functionId(),
                            data.expression());
                    declaringClassOf.putIfAbsent(data.functionId(),
                            data.declaringClass());
                    declaredBy.putIfAbsent(data.functionId(),
                            data.declaredBy());
                });

        List<RenderedFunction> functions = new ArrayList<>();
        expressions.forEach((functionId, expression) -> {
            List<String> lines = new ArrayList<>();
            lines.add(renderEventDataFunction(functionId, expression));
            if (withNames) {
                lines.add(renderEventDataName(functionId,
                        declaredBy.get(functionId)));
            }
            functions.add(new RenderedFunction(functionId,
                    declaringClassOf.get(functionId),
                    withNames ? declaredBy.get(functionId) : null,
                    String.join(System.lineSeparator(), lines), List.of(), null,
                    List.of(), needsBundle(expression)));
        });
        return functions;
    }

    /**
     * A filter or event data value that an interface marked with
     * {@link JsStringFallback} lists, which the bundle has a function for.
     */
    private record FallbackEventData(String functionId, String expression,
            String declaringClass, String declaredBy) {
    }

    /**
     * The filters and event data that the given definition lists in
     * {@link JsStringFallback}, empty when it is not marked with it.
     */
    private static List<FallbackEventData> findFallbackEventData(
            Class<?> definition) {
        JsStringFallback fallback = definition
                .getAnnotation(JsStringFallback.class);
        if (fallback == null) {
            return List.of();
        }
        List<FallbackEventData> found = new ArrayList<>();
        for (String filter : fallback.filters()) {
            found.add(new FallbackEventData(
                    BundledEventData.getFunctionId(filter), filter,
                    definition.getName(),
                    definition.getName() + " @JsStringFallback(filters = \""
                            + filter + "\")"));
        }
        for (String eventData : fallback.eventData()) {
            found.add(new FallbackEventData(
                    BundledEventData.getFunctionId(eventData), eventData,
                    definition.getName(),
                    definition.getName() + " @JsStringFallback(eventData = \""
                            + eventData + "\")"));
        }
        return found;
    }

    /**
     * Renders the function of an event data value or a filter, which captures
     * nothing and evaluates to a function called with the event and the
     * element.
     */
    private static String renderEventDataFunction(String functionId,
            String expression) {
        return String.join(System.lineSeparator(),
                String.format(
                        "window.Vaadin.Flow.jsSnippets[%s] = function () {",
                        quote(functionId)),
                "  return function (event, element) {",
                // On lines of their own, so that a value ending with a comment
                // does not comment out what closes it
                "    return (", expression, "    );", "  };", "};");
    }

    private static String renderEventDataName(String functionId,
            String declaredBy) {
        return String.format("window.Vaadin.Flow.jsDefinitionNames[%s] = %s;",
                quote(functionId), quote(declaredBy));
    }

    /**
     * The component event types that are listened to as DOM events. Found as
     * subtypes rather than by the annotation: {@link DomEvent} is inherited, so
     * a subclass that declares its own constructor is listened to through the
     * annotation of its superclass, and a class finder that reports only the
     * classes an annotation is written on would leave its event data out of the
     * bundle.
     */
    private static List<Class<?>> findDomEventTypes(ClassFinder classFinder) {
        return classFinder.getSubTypesOf(ComponentEvent.class).stream()
                .filter(type -> type.isAnnotationPresent(DomEvent.class))
                .<Class<?>> map(type -> type).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<String> findBundledEventData(Class<?> eventType) {
        if (!ComponentEvent.class.isAssignableFrom(eventType)) {
            return List.of();
        }
        try {
            return BundledEventData.getBundledEventData(
                    (Class<? extends ComponentEvent<?>>) eventType);
        } catch (IllegalArgumentException e) {
            // Left out rather than failing the build, as for a definition.
            // Listening to the event fails at runtime with the same message.
            if (eventType.getDeclaredAnnotation(DomEvent.class) != null) {
                getLogger().warn(
                        "Leaving the event data of {} out of the bundle: {}",
                        eventType.getName(), e.getMessage());
            } else {
                // A subclass that inherits the annotation and is only fired
                // from the server, without a DOM event constructor, is common
                // and no mistake
                getLogger().debug(
                        "Leaving the event data of {} out of the bundle: {}",
                        eventType.getName(), e.getMessage());
            }
            return List.of();
        }
    }

    /**
     * The JavaScript definitions of the given ones with a function whose
     * JavaScript only works from the bundle and that the generated file does
     * not carry, see {@link Rendered#requiringBundle()}. That is every function
     * of a definition that can not run without the bundle at all, and one whose
     * JavaScript only works from the bundle, see {@link #needsBundle(String)}.
     * A definition that also has functions that run as a string is returned
     * only when a function that needs the bundle is missing from the file.
     *
     * @param options
     *            where the generated file is, not <code>null</code>
     * @param definitions
     *            the JavaScript definitions to check, not <code>null</code>
     * @return those with such a function, and those that declare no JavaScript
     *         that can be rendered, empty when there are none
     * @since 25.5
     */
    public static List<Class<?>> findRequiringBundle(Options options,
            Collection<Class<?>> definitions) {
        String generated = readGeneratedFile(options);
        ImportResolver importResolver = createImportResolver(options, false);
        return definitions.stream().filter(definition -> {
            List<RenderedFunction> functions = renderFunctions(definition, true,
                    importResolver, invalid -> {
                    });
            // One that is left out as invalid is kept, so it is not taken
            // for one that runs without the bundle
            return functions.isEmpty() || functions.stream().anyMatch(
                    function -> function.requiresBundle() && (generated == null
                            || !generated.contains(function.text())));
        }).toList();
    }

    /**
     * The given JavaScript definitions that have a method whose imports name a
     * module that can not be found. A build stops on such a module, and
     * {@link #findMissingFromGeneratedFile(Options, Collection)} logs it.
     *
     * @param options
     *            where the modules are looked for, not <code>null</code>
     * @param definitions
     *            the JavaScript definitions to check, not <code>null</code>
     * @return those of them that import a module that can not be found, empty
     *         when there are none
     * @since 25.5
     */
    public static List<Class<?>> findImportingMissingModule(Options options,
            Collection<Class<?>> definitions) {
        ImportResolver importResolver = createImportResolver(options, false);
        return definitions.stream().filter(definition -> importsMissingModule(
                renderFunctions(definition, false, importResolver, invalid -> {
                }))).toList();
    }

    /**
     * The identifiers of the functions of the given JavaScript definition that
     * only work from the bundle, see {@link Rendered#requiringBundle()}. They
     * are the identifiers the build gives them, also for a method that stands
     * in for a string.
     *
     * @param definition
     *            the JavaScript definition, not <code>null</code>
     * @return the identifiers, empty when there are none
     * @since 25.5
     */
    public static Set<String> findFunctionsRequiringBundle(
            Class<?> definition) {
        return render(List.of(definition), List.of(), false).requiringBundle();
    }

    /**
     * The identifiers of the functions that can be sent as a string when the
     * bundle lacks them, see {@link Rendered#requiringBundle()}. For a
     * JavaScript definition, these are its functions. For a DOM event type,
     * they are its {@link com.vaadin.flow.component.EventData} values and its
     * {@link com.vaadin.flow.component.DomEvent#filter()}.
     *
     * @param type
     *            the JavaScript definition or the DOM event type, not
     *            <code>null</code>
     * @return the identifiers, empty when there are none
     * @since 25.5
     */
    public static Set<String> findFunctionsRunningWithoutBundle(Class<?> type) {
        Rendered rendered = ComponentEvent.class.isAssignableFrom(type)
                ? render(List.of(), List.of(type), false)
                : render(List.of(type), List.of(), false);
        Set<String> ids = new LinkedHashSet<>(rendered.functionIds().keySet());
        ids.removeAll(rendered.requiringBundle());
        return ids;
    }

    /**
     * The JavaScript definitions of the given ones whose JavaScript the
     * generated file does not carry. For a definition that only works from the
     * bundle, that is what a browser can run of it. A development bundle may
     * lack the JavaScript of other definitions that the file carries. Logs why
     * a definition is left out and which modules can not be found. A definition
     * with a method whose imports name a module that can not be found is told
     * by that error, which a build stops with, rather than returned, as a
     * restart does not apply it until the module is there. The error says to
     * restart once the module is added, as only a build puts its JavaScript
     * into the bundle.
     *
     * @param options
     *            where the file is, not <code>null</code>
     * @param definitions
     *            the JavaScript definitions to look for, not <code>null</code>
     * @return those the file does not carry, empty when it carries all of them
     */
    public static List<Class<?>> findMissingFromGeneratedFile(Options options,
            Collection<Class<?>> definitions) {
        String generated = readGeneratedFile(options);
        ImportResolver importResolver = createImportResolver(options, false);
        List<InvalidDefinition> invalid = new ArrayList<>();
        List<RenderedFunction> rendered = new ArrayList<>();
        List<Class<?>> missing = new ArrayList<>();
        for (Class<?> definition : definitions) {
            List<RenderedFunction> functions = renderFunctions(definition, true,
                    importResolver, invalid::add);
            rendered.addAll(functions);
            if (!importsMissingModule(functions)
                    && !isInGeneratedFile(definition, generated, functions)) {
                missing.add(definition);
            }
        }
        Issues issues = Issues.of(invalid, rendered, List.of());
        issues.log();
        issues.logMissingModules(MISSING_MODULE_BUILD_ADVICE);
        return missing;
    }

    /**
     * The names of the JavaScript definitions that the generated file names a
     * function of, for a caller that has to find which of them a change of
     * another class affects without scanning for them. Only a file written for
     * a development build names what declared its functions.
     *
     * @param options
     *            where the file is, not <code>null</code>
     * @return the binary names of the definitions, empty when there is no file
     *         or it names nothing
     */
    public static Set<String> findDefinitionNamesInGeneratedFile(
            Options options) {
        String generated = readGeneratedFile(options);
        Set<String> names = new LinkedHashSet<>();
        if (generated != null) {
            Matcher matcher = DEFINITION_NAME.matcher(generated);
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }

    /**
     * Writes the generated file again so that it carries what the given
     * definitions declare, for a caller that has to update it while the
     * application runs rather than as part of a build.
     * <p>
     * What the file already holds is kept: a function it registers is what a
     * browser that has the file can run, and the caller only knows about the
     * definitions it passes in. A function nothing declares any longer stays in
     * the file with nothing calling it, until a build renders the file again.
     * <p>
     * A method whose imports name a module that can not be found is not
     * written, as the frontend dev server would stop on the import. Logs why a
     * definition is left out and which modules can not be found. A definition
     * with such a method is told by that error, which a build stops with,
     * rather than returned. The error says to restart or change the definition
     * again once the module is added, as nothing writes it when the module
     * appears.
     * <p>
     * Goes through the same write as {@link #execute()}, which leaves the file
     * alone when its content would not change and writes it atomically
     * otherwise, so a dev server is not told about an update that is not one
     * and never reads a file that is half written.
     *
     * @param options
     *            where the file is, not <code>null</code>
     * @param definitions
     *            the JavaScript definitions to write it for, not
     *            <code>null</code> and not empty
     * @return those of them the file does not carry afterwards, empty when it
     *         carries all of them
     */
    public static List<Class<?>> updateJsDefinitions(Options options,
            Collection<Class<?>> definitions) {
        String generated = readGeneratedFile(options);
        ImportResolver importResolver = createImportResolver(options, false);
        List<InvalidDefinition> invalid = new ArrayList<>();
        Map<Class<?>, List<RenderedFunction>> functions = new LinkedHashMap<>();
        definitions.forEach(
                definition -> functions.put(definition, renderFunctions(
                        definition, true, importResolver, invalid::add)));
        Issues issues = Issues.of(invalid,
                functions.values().stream().flatMap(List::stream).toList(),
                List.of());
        issues.log();
        issues.logMissingModules(MISSING_MODULE_WRITE_ADVICE);
        String content = withMissingEntries(generated, functions,
                importResolver);

        TaskGenerateJsDefinitions task = new TaskGenerateJsDefinitions(options);
        try {
            task.writeIfChanged(task.getGeneratedFile(), content);
        } catch (IOException e) {
            getLogger().debug("Could not write {}", task.getGeneratedFile(), e);
            // The file is as it was, so only what it was already missing is
            // missing now
            return functions.entrySet().stream()
                    .filter(entry -> !importsMissingModule(entry.getValue())
                            && !isInGeneratedFile(entry.getKey(), generated,
                                    entry.getValue()))
                    .map(Map.Entry::getKey).toList();
        }
        // Everything asked for went into the content that was written
        return List.of();
    }

    /**
     * Finds the given definitions that import a module which the generated
     * imports of the application do not register. The imports register the
     * modules of every definition when the application starts, the same way as
     * a {@code @JsModule}, so a module that a definition imports only after a
     * hotswap is not there until a restart, and the calls of the definition
     * fail. A module that can not be found is left to
     * {@link #updateJsDefinitions(Options, Collection)}, which logs it.
     *
     * @param options
     *            where the generated imports are, not <code>null</code>
     * @param definitions
     *            the JavaScript definitions to check, not <code>null</code>
     * @return those of them that import a module that is not registered, empty
     *         when there are none
     */
    public static List<Class<?>> findUnregisteredImports(Options options,
            Collection<Class<?>> definitions) {
        Map<String, List<String>> imports = collectModuleImports(definitions);
        if (imports.isEmpty()) {
            return List.of();
        }
        ImportResolver importResolver = createImportResolver(options, false);
        Map<String, List<String>> paths = new LinkedHashMap<>();
        imports.forEach((definition, modules) -> paths.put(definition,
                modules.stream()
                        .filter(from -> importResolver.findUnresolvableReason()
                                .apply(from) == null)
                        .map(importResolver.toImport()).toList()));
        Set<String> registered = AbstractUpdateImports
                .findRegisteredJsDefinitionModules(
                        options.getFrontendDirectory(),
                        paths.values().stream().flatMap(List::stream).toList());
        return definitions.stream()
                .filter(definition -> !registered.containsAll(
                        paths.getOrDefault(definition.getName(), List.of())))
                .toList();
    }

    // Whether a build stops on what the given functions import
    private static boolean importsMissingModule(
            List<RenderedFunction> functions) {
        return functions.stream()
                .anyMatch(function -> function.unresolved() != null);
    }

    /**
     * Whether the given content carries what the definition declares, compared
     * as this class renders it for a development build - the one the caller of
     * this runs in - so the JavaScript of every method, the number of arguments
     * it takes and its name have to match. A method that was removed does not
     * show up as a difference: its function stays in the file with nothing
     * calling it.
     * <p>
     * A function whose imports name a module that can not be found is never
     * carried: a build stops on it.
     *
     * @param functions
     *            what the definition contributes, as
     *            {@link #renderFunctions(Class, boolean, ImportResolver, Consumer)}
     *            renders it for a development build
     */
    private static boolean isInGeneratedFile(Class<?> definition,
            String generated, List<RenderedFunction> functions) {
        if (generated == null) {
            return false;
        }
        // The functions of the filters and event data are found on their
        // own: the file has them after every definition, and names each by
        // the first class that declares it
        boolean eventDataInFile = findFallbackEventData(definition).stream()
                .allMatch(data -> generated.contains(renderEventDataFunction(
                        data.functionId(), data.expression())));
        // The initializer of a connector is found on its own too: every
        // definition with the same module renders the same text, which the
        // file has once, next to the methods of the first of them
        JsConnectorModule connectorModule = JsConnectors
                .findConnectorModule(definition);
        String initializerId = connectorModule == null ? null
                : JsConnectors.getInitializerFunctionId(connectorModule);
        boolean initializerInFile = functions.stream()
                .filter(function -> function.id().equals(initializerId))
                .allMatch(function -> generated.contains(function.text()));
        List<String> declared = functions.stream()
                .filter(function -> !function.id().equals(initializerId))
                .flatMap(function -> Arrays
                        .stream(function.text().split(System.lineSeparator())))
                .toList();
        if (declared.isEmpty()) {
            // Declares no JavaScript of its own to carry
            return eventDataInFile && initializerInFile;
        }
        return eventDataInFile && initializerInFile && generated
                .contains(String.join(System.lineSeparator(), declared));
    }

    /**
     * The given content with the given functions, by the definition that
     * declares them, that it does not hold yet put in front of what closes the
     * file, or into an empty file when there is nothing to add to.
     * <p>
     * Only the functions that are not in the content are added, so editing one
     * method of an interface does not write the others a second time. Nothing
     * the content holds is taken out of it: it is what a browser that has the
     * file can run, and this is asked for the definitions that changed rather
     * than for everything an application declares.
     * <p>
     * A function whose imports name a module that can not be found is not
     * added, as the frontend dev server would stop on the import, while the
     * other functions of its definition are.
     */
    private static String withMissingEntries(@Nullable String existing,
            Map<Class<?>, List<RenderedFunction>> functions,
            ImportResolver importResolver) {
        Collection<Class<?>> definitions = functions.keySet();
        String generated = existing == null || existing.isBlank()
                ? render(List.of(), List.of(), true, importResolver).content()
                : existing;
        List<String> missing = new ArrayList<>(definitions.stream()
                .sorted(Comparator.comparing(Class::getName))
                .flatMap(definition -> functions.get(definition).stream()
                        .filter(function -> function.unresolved() == null)
                        .map(RenderedFunction::text))
                .filter(function -> !generated.contains(function))
                .flatMap(function -> Arrays
                        .stream(function.split(System.lineSeparator())))
                .toList());
        // A filter or event data value listed in @JsStringFallback, as a
        // class change can list another one without changing any method
        Set<String> addedEventData = new HashSet<>();
        definitions.stream().sorted(Comparator.comparing(Class::getName))
                .flatMap(definition -> findFallbackEventData(definition)
                        .stream())
                .forEach(data -> {
                    String function = renderEventDataFunction(data.functionId(),
                            data.expression());
                    if (!generated.contains(function)
                            && addedEventData.add(data.functionId())) {
                        missing.addAll(Arrays.asList(
                                function.split(System.lineSeparator())));
                        missing.add(renderEventDataName(data.functionId(),
                                data.declaredBy()));
                    }
                });
        if (missing.isEmpty()) {
            return generated;
        }
        String separator = System.lineSeparator();
        String footer = String.join(separator, FOOTER);
        // A file written before a registry was generated, such as the one of
        // snippets or of names, does not create it, and what is added may be
        // assigned into it
        List<String> added = new ArrayList<>(renderHeader(true).stream()
                .filter(line -> !generated.contains(line)).toList());
        added.addAll(missing);
        if (generated.contains(footer)) {
            return generated.replace(footer,
                    String.join(separator, added) + separator + footer);
        }
        // Written by another version of this class: what it holds is what a
        // browser has, so the functions go after it rather than instead of it.
        // The header only assigns what is not there, so repeating it is what
        // makes the content that follows land in the registry.
        return generated + separator
                + String.join(separator, renderHeader(true)) + separator
                + String.join(separator, missing) + separator + footer;
    }

    /**
     * What a generated file opens with: the registry a function is assigned
     * into, what takes the modules of a call from their registry, with an error
     * that says why one is missing for the mode the file is for, and the
     * registry a name is assigned into when names are rendered. All of them
     * assign only what is not there, so a file can carry them more than once.
     */
    private static List<String> renderHeader(boolean withNames) {
        List<String> header = new ArrayList<>(HEADER);
        header.add(String.format(GET_REGISTERED_MODULES,
                withNames ? UNREGISTERED_IN_DEVELOPMENT
                        : UNREGISTERED_IN_PRODUCTION));
        if (withNames) {
            header.add(NAMES);
        }
        return header;
    }

    private static String readGeneratedFile(Options options) {
        File generatedFile = new TaskGenerateJsDefinitions(options)
                .getGeneratedFile();
        if (!generatedFile.exists()) {
            return null;
        }
        try {
            return Files.readString(generatedFile.toPath(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            getLogger().debug("Could not read {}", generatedFile, e);
            return null;
        }
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(TaskGenerateJsDefinitions.class);
    }

    /**
     * What one JavaScript definition contributes, one registered function per
     * method that declares JavaScript, each as the lines it is written as and
     * with why a module it imports can not be found, if one can not.
     * <p>
     * Each function is registered under its identifier, which is what the
     * server sends. The name of the interface and of the method are not in it,
     * so a browser is not told what declared the JavaScript it runs. The
     * exception is a method without {@code @JsExpression}, whose JavaScript is
     * a call of the method of the same name on the element, so its name is in
     * the function.
     *
     * @param definition
     *            the JavaScript definition to render, not <code>null</code>
     * @param withNames
     *            whether to register what a message about a call names it by,
     *            which is for a development bundle
     * @param importResolver
     *            turns the module of a {@link JsDefinitionImport} into the path
     *            the file imports it by and tells why it can not be found, not
     *            <code>null</code>
     * @param errors
     *            takes why the definition is left out when what it declares is
     *            wrong, not <code>null</code>
     * @return one function per method that declares JavaScript, those that
     *         import a module that can not be found with why, empty when the
     *         definition declares no JavaScript or is left out
     */
    private static List<RenderedFunction> renderFunctions(Class<?> definition,
            boolean withNames, ImportResolver importResolver,
            Consumer<InvalidDefinition> errors) {
        Kind kind;
        try {
            kind = JsDefinitionProxy.checkDefinition(definition);
        } catch (IllegalArgumentException e) {
            // Left out rather than failing the build, which would break every
            // application that has the definition on its class path, an
            // add-on its developer can not fix among them. Using it fails at
            // runtime with the same message.
            errors.accept(new InvalidDefinition(definition.getName(),
                    e.getMessage()));
            return List.of();
        }
        boolean snippets = kind == Kind.SNIPPETS;
        boolean runsWithoutBundle = JsDefinitionProxy
                .collectRunsWithoutBundle(definition, kind);
        List<Method> methods = new ArrayList<>();
        // Not getMethods(), whose inherited methods keep the annotations they
        // had before the interface declaring them was hotswapped
        for (Method method : ReflectTools.getCurrentPublicMethods(definition)) {
            if (JsCall.declaredExpression(method) != null) {
                methods.add(method);
            }
        }
        methods.sort(Comparator.comparing(
                method -> JsStringFallbacks.functionId(definition, method)));

        List<RenderedFunction> functions = new ArrayList<>();
        for (Method method : methods) {
            String rawId = JsStringFallbacks.functionId(definition, method);
            String functionId = quote(rawId);
            String parameters = JsDefinitionProxy.renderParameters(
                    method.getParameterCount(), method.isVarArgs());
            String declared = JsCall.declaredExpression(method);
            List<DynamicImport> fileImports = findDynamicImports(declared);
            String expression = resolveDynamicImports(declared, fileImports,
                    importResolver.toImport());
            List<String> dynamicImports = fileImports.stream()
                    .map(DynamicImport::path).toList();
            List<String> function = new ArrayList<>();
            List<String> importPaths = List.of();
            List<ImportIssue> undeclaredPackages = List.of();
            ImportIssue unresolved = null;
            List<ModuleImport> imports = JsDefinitionImports
                    .collect(method.getDeclaringClass());
            boolean stringFallback = !snippets && JsStringFallbacks
                    .isStringFallbackCall(definition, method);
            if (!imports.isEmpty() && !stringFallback) {
                unresolved = findUnresolvedImport(definition, method,
                        imports.stream().map(ModuleImport::from).toList(),
                        ImportKind.ANNOTATION, importResolver);
                undeclaredPackages = findUndeclaredPackages(definition, method,
                        imports, importResolver);
                importPaths = imports.stream().map(ModuleImport::from)
                        .map(importResolver.toImport()).toList();
            }
            if (snippets) {
                // A snippet is evaluated by what it is passed to, which may
                // need the value right away, so its function is not async.
                // Its arguments are captured, and the parameters it is called
                // with are those of a function around the expression, whose
                // `this` is whatever the invoker calls it with.
                if (imports.isEmpty()) {
                    List<String> snippet = JsDefinitionProxy
                            .renderSnippetFunction(method.getParameterCount(),
                                    method.isVarArgs(),
                                    JsCall.getFunctionParameterNames(method),
                                    expression);
                    function.add("window.Vaadin.Flow.jsSnippets[" + functionId
                            + "] = " + snippet.get(0));
                    function.addAll(snippet.subList(1, snippet.size() - 1));
                    function.add(snippet.get(snippet.size() - 1) + ";");
                } else {
                    function.add(String.format(
                            "window.Vaadin.Flow.jsSnippets[%s] = function (%s) {",
                            functionId, parameters));
                    function.addAll(renderImportingSnippetBody(expression,
                            String.join(", ",
                                    JsCall.getFunctionParameterNames(method)),
                            importPaths, imports));
                    function.add("};");
                }
            } else {
                // The element the definition was obtained from is the `this`
                // of a call - the same contract as an executeJs expression
                // has. The execution context, for a function that gets it,
                // leads the parameters, so `this` stays the element and $0,
                // $1, ... stay the arguments of the call
                boolean withContext = method
                        .isAnnotationPresent(JsWithExecutionContext.class);
                function.add(String.format(
                        "window.Vaadin.Flow.%s[%s] = async function (%s) {",
                        withContext ? "jsDefinitionsWithExecutionContext"
                                : "jsDefinitions",
                        functionId,
                        withContext
                                ? (parameters.isEmpty() ? EXECUTION_CONTEXT
                                        : EXECUTION_CONTEXT + ", " + parameters)
                                : parameters));
                if (stringFallback) {
                    // Sees the element as the parameter after the arguments,
                    // as the string it stands in for does
                    function.addAll(JsStringFallbacks.stringFallbackBody(
                            expression, method.getParameterCount()));
                } else if (!imports.isEmpty()) {
                    function.addAll(renderImportingBody(expression, importPaths,
                            imports));
                } else {
                    function.add(expression);
                }
                function.add("};");
            }
            if (unresolved == null) {
                unresolved = findUnresolvedImport(definition, method,
                        dynamicImports, ImportKind.EXPRESSION, importResolver);
            }
            if (!dynamicImports.isEmpty()) {
                importPaths = Stream
                        .concat(importPaths.stream(),
                                dynamicImports.stream()
                                        .map(importResolver.toImport()))
                        .toList();
            }
            if (withNames) {
                function.add(String.format(
                        "window.Vaadin.Flow.jsDefinitionNames[%s] = %s;",
                        functionId, quote(nameOf(definition, method))));
            }
            boolean requiresBundle = !runsWithoutBundle
                    || needsBundle(declared);
            functions.add(new RenderedFunction(rawId, definition.getName(),
                    withNames ? nameOf(definition, method) : null,
                    String.join(System.lineSeparator(), function), importPaths,
                    unresolved, undeclaredPackages, requiresBundle));
        }
        JsConnectorModule connectorModule = JsConnectors
                .findConnectorModule(definition);
        if (connectorModule != null) {
            functions.add(renderConnectorInitializer(definition,
                    connectorModule, withNames, importResolver));
        }
        return functions;
    }

    /**
     * Renders the snippet function that creates the connector of a definition
     * annotated with {@link JsConnectorModule}, the way a snippet method that
     * declares {@link JsConnectors#INITIALIZER_EXPRESSION} with the module as
     * its import is rendered, under the identifier the server sends for it.
     * Definitions with the same module share the function.
     */
    private static RenderedFunction renderConnectorInitializer(
            Class<?> definition, JsConnectorModule connectorModule,
            boolean withNames, ImportResolver importResolver) {
        String rawId = JsConnectors.getInitializerFunctionId(connectorModule);
        String functionId = quote(rawId);
        String from = connectorModule.value();
        List<ModuleImport> imports = JsConnectors
                .collectImports(connectorModule);
        String importPath = importResolver.toImport().apply(from);
        List<String> function = new ArrayList<>();
        function.add(String.format(
                "window.Vaadin.Flow.jsSnippets[%s] = function ($0) {",
                functionId));
        function.addAll(
                renderImportingSnippetBody(JsConnectors.INITIALIZER_EXPRESSION,
                        "", List.of(importPath), imports));
        function.add("};");
        // Named after the connector module rather than after a definition,
        // since every definition with the module runs the same function
        String name = "@JsConnectorModule(" + from + ")";
        if (withNames) {
            function.add(String.format(
                    "window.Vaadin.Flow.jsDefinitionNames[%s] = %s;",
                    functionId, quote(name)));
        }
        String reason = importResolver.findUnresolvableReason().apply(from);
        String undeclaredPackage = importResolver.findUndeclaredPackage()
                .apply(from);
        return new RenderedFunction(rawId, definition.getName(),
                withNames ? name : null,
                String.join(System.lineSeparator(), function),
                List.of(importPath),
                reason == null ? null
                        : new ImportIssue(definition.getName(),
                                CONNECTOR_METHOD, definition.getName(), from,
                                reason, ImportKind.CONNECTOR),
                undeclaredPackage == null ? List.of()
                        : List.of(new ImportIssue(definition.getName(),
                                CONNECTOR_METHOD, definition.getName(), from,
                                undeclaredPackage, ImportKind.CONNECTOR)),
                true);
    }

    /**
     * Tells which of the given modules the given method imports is the first
     * that can not be found, and why, or <code>null</code> when all of them
     * can.
     */
    private static @Nullable ImportIssue findUnresolvedImport(
            Class<?> definition, Method method, List<String> modules,
            ImportKind declaredWith, ImportResolver importResolver) {
        for (String module : modules) {
            String reason = importResolver.findUnresolvableReason()
                    .apply(module);
            if (reason != null) {
                return new ImportIssue(definition.getName(), method.getName(),
                        method.getDeclaringClass().getName(), module, reason,
                        declaredWith);
            }
        }
        return null;
    }

    /**
     * Finds the dynamic imports in the given JavaScript whose module is a
     * literal path starting with {@code ./}, which names a file of the frontend
     * folder or of a jar. One in a comment or a string is not an import, and a
     * path with an escape or a substitution is not a literal one.
     *
     * @param expression
     *            the JavaScript, not <code>null</code>
     * @return the imports, in the order of the JavaScript
     */
    static List<DynamicImport> findDynamicImports(String expression) {
        return findLiteralDynamicImports(expression).stream()
                .filter(dynamicImport -> dynamicImport.path().startsWith("./"))
                .toList();
    }

    /**
     * Tells whether the given JavaScript only works from the bundle, so that it
     * fails in the browser when it is sent as a string. That is the case when
     * it uses <code>import.meta</code>, which a string compiled as a function
     * can not, or has a dynamic import whose module is not a literal absolute
     * path or <code>http:</code>, <code>https:</code>, <code>data:</code> or
     * <code>blob:</code> URL. Examples are a <code>./</code> path, the name of
     * an npm package, a <code>virtual:</code> module of a Vite plugin and a
     * computed path, which the build resolves and the browser would resolve
     * against the page. The check errs on the side of the bundle: an
     * <code>import(</code> or <code>import.meta</code> in a comment or a string
     * counts too.
     *
     * @param expression
     *            the JavaScript, not <code>null</code>
     * @return <code>true</code> if the JavaScript only works from the bundle
     */
    static boolean needsBundle(String expression) {
        if (IMPORT_META.matcher(expression).find()) {
            return true;
        }
        long importCalls = ANY_IMPORT_CALL.matcher(expression).results()
                .count();
        if (importCalls == 0) {
            return false;
        }
        List<String> paths = findLiteralDynamicImports(expression).stream()
                .map(DynamicImport::path).toList();
        // An import the literal ones do not account for is computed, or
        // hidden by what the blanking took for a string
        return paths.size() != importCalls
                || paths.stream().anyMatch(path -> !path.startsWith("/")
                        && !URL_SCHEME.matcher(path).lookingAt());
    }

    // The dynamic imports whose module is a literal path, in the order of the
    // JavaScript, leaving out those in a comment or a string
    private static List<DynamicImport> findLiteralDynamicImports(
            String expression) {
        String code = StringUtil.blankCommentsAndStrings(expression);
        List<DynamicImport> imports = new ArrayList<>();
        Matcher matcher = DYNAMIC_IMPORT.matcher(code);
        while (matcher.find()) {
            int start = matcher.start(1);
            int end = matcher.end();
            String path = expression.substring(start + 1, end - 1);
            if (path.indexOf('\\') < 0 && path.indexOf('\n') < 0
                    && !path.contains("${")) {
                imports.add(new DynamicImport(path, start, end));
            }
        }
        return imports;
    }

    /**
     * Replaces the path of each of the given imports with the path the
     * generated file imports the module by, as for a
     * {@link JsDefinitionImport}. Otherwise the path would resolve against the
     * folder of the generated file. The quotes and everything else are kept as
     * written.
     *
     * @param expression
     *            the JavaScript, not <code>null</code>
     * @param imports
     *            the imports {@link #findDynamicImports(String)} finds in it,
     *            not <code>null</code>
     * @param toImport
     *            gives the path to import a module by, not <code>null</code>
     * @return the JavaScript with the paths replaced
     */
    static String resolveDynamicImports(String expression,
            List<DynamicImport> imports, UnaryOperator<String> toImport) {
        StringBuilder resolved = new StringBuilder();
        int written = 0;
        for (DynamicImport dynamicImport : imports) {
            resolved.append(expression, written, dynamicImport.start() + 1)
                    .append(toImport.apply(dynamicImport.path()));
            written = dynamicImport.end() - 1;
        }
        return resolved.append(expression, written, expression.length())
                .toString();
    }

    /**
     * Tells which of the given modules name an npm package that the project
     * does not declare, which the method is kept with.
     */
    private static List<ImportIssue> findUndeclaredPackages(Class<?> definition,
            Method method, List<ModuleImport> imports,
            ImportResolver importResolver) {
        List<ImportIssue> undeclared = new ArrayList<>();
        for (ModuleImport module : imports) {
            String packageName = importResolver.findUndeclaredPackage()
                    .apply(module.from());
            if (packageName != null) {
                undeclared.add(new ImportIssue(definition.getName(),
                        method.getName(), method.getDeclaringClass().getName(),
                        module.from(), packageName, ImportKind.ANNOTATION));
            }
        }
        return undeclared;
    }

    /**
     * Renders the body of a function whose JavaScript gets names from modules:
     * it takes the modules from the {@link #MODULE_REGISTRY registry} that the
     * chunks of the views reaching the definition fill, and runs the JavaScript
     * in a function that gets the names as parameters, with the same
     * <code>this</code>, or with the module that a definition calling a module
     * imports as <code>this</code>. The arguments of the call and the execution
     * context are seen from the outer function, since no name can be one of
     * theirs.
     * <p>
     * Nothing is awaited before the JavaScript runs, so it runs in the order of
     * the calls, as connector code expects. A module that is not registered
     * fails the call.
     */
    private static List<String> renderImportingBody(String expression,
            List<String> importPaths, List<ModuleImport> imports) {
        List<String> paths = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<String> values = new ArrayList<>();
        String self = "this";
        for (int index = 0; index < imports.size(); index++) {
            ModuleImport module = imports.get(index);
            paths.add(quote(importPaths.get(index)));
            for (JsDefinitionImports.Binding binding : module.bindings()) {
                if (JsDefinitionImports.THIS.equals(binding.name())) {
                    self = "$modules[" + index + "]";
                    continue;
                }
                names.add(binding.name());
                values.add("$modules[" + index + "]"
                        + (binding.export() == null ? ""
                                : "[" + quote(binding.export()) + "]"));
            }
        }
        String call = "  }).call(" + self
                + (values.isEmpty() ? "" : (", " + String.join(", ", values)))
                + ");";
        return List.of(
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules(["
                        + String.join(", ", paths) + "]);",
                "  return (async function (" + String.join(", ", names) + ") {",
                // In a block of its own, so that a let, const or class of the
                // expression may hide an imported name rather than clash with
                // the parameter and stop the whole file from parsing
                "{", expression, "}", call);
    }

    /**
     * Renders the body of a snippet function whose JavaScript gets names from
     * modules: it takes the modules from the {@link #MODULE_REGISTRY registry}
     * when the client decodes the snippet. For a module that is not registered,
     * the generated function throws while the client decodes the snippet. In an
     * invocation, the client logs that error outside production mode and
     * decodes the snippet to a function that throws the error when called, so
     * the rest of the invocation still decodes. In an event listener, the
     * client reports the error once, also in production mode. The value of the
     * snippet is then <code>null</code>: event data is sent as
     * <code>null</code>, and a filter does not pass. The names are given to a
     * function around the one that is returned, which keeps the
     * <code>this</code> and the <code>arguments</code> it is called with.
     */
    private static List<String> renderImportingSnippetBody(String expression,
            String functionParameters, List<String> importPaths,
            List<ModuleImport> imports) {
        List<String> paths = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<String> values = new ArrayList<>();
        for (int index = 0; index < imports.size(); index++) {
            paths.add(quote(importPaths.get(index)));
            for (JsDefinitionImports.Binding binding : imports.get(index)
                    .bindings()) {
                names.add(binding.name());
                values.add("$modules[" + index + "]"
                        + (binding.export() == null ? ""
                                : "[" + quote(binding.export()) + "]"));
            }
        }
        return List.of(
                "  const $modules = window.Vaadin.Flow.getJsDefinitionModules(["
                        + String.join(", ", paths) + "]);",
                "  return (function (" + String.join(", ", names) + ") {",
                "    return function (" + functionParameters + ") {",
                expression, "    };",
                "  })(" + String.join(", ", values) + ");");
    }

    /**
     * What a message about a call of the given method names it by: what a
     * developer wrote, rather than the hash the call itself carries.
     */
    private static String nameOf(Class<?> definition, Method method) {
        return definition.getName() + "." + method.getName() + "/"
                + method.getParameterCount();
    }

    /**
     * Writes the given value as a JavaScript string literal.
     */
    static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    /**
     * Reads a string literal that {@link #quote(String)} wrote, from the given
     * position of its opening quote to its closing one.
     *
     * @param text
     *            the text that holds the literal, not <code>null</code>
     * @param start
     *            the index of the opening double quote
     * @return the value of the literal, not <code>null</code>
     */
    static String unquote(String text, int start) {
        StringBuilder value = new StringBuilder();
        for (int i = start + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                break;
            }
            if (c == '\\' && i + 1 < text.length()) {
                char escaped = text.charAt(++i);
                value.append(escaped == 'n' ? '\n'
                        : escaped == 'r' ? '\r' : escaped);
            } else {
                value.append(c);
            }
        }
        return value.toString();
    }

    @Override
    protected File getGeneratedFile() {
        File frontendGeneratedDirectory = new File(
                options.getFrontendDirectory(), GENERATED);
        return new File(frontendGeneratedDirectory, JS_DEFINITIONS_FILE_NAME);
    }

    @Override
    protected boolean shouldGenerate() {
        // Whether an application declares any JavaScript is answered by
        // scanning for it, which a build that scans for anything can do
        return true;
    }
}
