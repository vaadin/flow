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
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.StringUtil;
import com.vaadin.flow.internal.UrlUtil;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.frontend.scanner.ChunkInfo;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.CssData;
import com.vaadin.flow.server.frontend.scanner.EntryPointType;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;
import com.vaadin.flow.shared.ApplicationConstants;
import com.vaadin.flow.theme.AbstractTheme;

import static com.vaadin.flow.server.Constants.COMPATIBILITY_RESOURCES_FRONTEND_DEFAULT;
import static com.vaadin.flow.server.Constants.PACKAGE_JSON;

/**
 * Common logic for generate import file JS content.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @author Vaadin Ltd
 *
 */
abstract class AbstractUpdateImports implements Runnable {

    private static final String CSS_PREPARE = "function addCssBlock(block) {\n"
            + " const tpl = document.createElement('template');\n"
            + " tpl.innerHTML = block;\n"
            + " document.head.appendChild(tpl.content);\n" + "}";
    private static final String IMPORT_INJECT = "import { injectGlobalCss } from 'Frontend/generated/jar-resources/theme-util.js';\n";
    private static final String IMPORT_WC_INJECT = "import { injectGlobalWebcomponentCss } from 'Frontend/generated/jar-resources/theme-util.js';\n";

    private static final String CSS_IMPORT = "import $cssFromFile_%d from '%s';%n";
    private static final String CSS_IMPORT_AND_MAKE_LIT_CSS = CSS_IMPORT
            + "const $css_%1$d = typeof $cssFromFile_%1$d  === 'string' ? unsafeCSS($cssFromFile_%1$d) : $cssFromFile_%1$d;";
    private static final String CSS_PRE = CSS_IMPORT_AND_MAKE_LIT_CSS + "%n"
            + "addCssBlock(`";
    private static final String CSS_POST = "`);";
    private static final String CSS_BASIC_TPL = CSS_PRE
            + "<style%s>${$css_%1$d}</style>" + CSS_POST;
    private static final String INJECT_CSS = CSS_IMPORT
            + "%ninjectGlobalCss($cssFromFile_%1$d.toString(), 'CSSImport end', document);%n";
    private static final Pattern CSS_IMPORT_PATTERN = Pattern
            .compile("import \\$cssFromFile_(\\d+) from '(.+?)'");
    private static final Pattern INJECT_CSS_PATTERN = Pattern
            .compile("^\\s*injectGlobalCss\\(([^,]+),.*$");
    private static final String INLINE_QUERY = "?inline";

    private static final String INJECT_WC_CSS = "injectGlobalWebcomponentCss(%s);";

    private static final String THEMABLE_MIXIN_IMPORT = "import { css, unsafeCSS, registerStyles } from '@vaadin/vaadin-themable-mixin';";
    private static final String REGISTER_STYLES_FOR_TEMPLATE = CSS_IMPORT_AND_MAKE_LIT_CSS
            + "%n" + "registerStyles('%s', $css_%1$d%s);";
    static final String RESET_FOCUS_JS = "() => {\n"
            + " let ae=document.activeElement;\n"
            + " while(ae&&ae.shadowRoot) ae = ae.shadowRoot.activeElement;\n"
            + " return !ae || ae.blur() || ae.focus() || true;\n" + "}";
    private static final String IMPORT_TEMPLATE = "import '%s';";
    private static final String CHUNKS_FOLDER = "chunks";
    private static final Pattern VAADIN_LUMO_GLOBAL_IMPORT = Pattern
            .compile(".*@vaadin/vaadin-lumo-styles/.*-global.js.*");
    final Options options;

    private final UnaryOperator<String> themeToLocalPathConverter;

    private final Map<Path, List<String>> resolvedImportPathsCache = new HashMap<>();

    private FrontendModuleResolver moduleResolver;

    final File generatedFlowImports;
    final File generatedFlowWebComponentImports;
    private final File generatedFlowDefinitions;
    final File appShellImports;
    final File appShellDefinitions;
    private File chunkFolder;

    private final GeneratedFilesSupport generatedFilesSupport;

    AbstractUpdateImports(Options options) {
        this(options, new GeneratedFilesSupport());
    }

    AbstractUpdateImports(Options options,
            GeneratedFilesSupport generatedFilesSupport) {
        this.generatedFilesSupport = generatedFilesSupport;
        this.options = options;
        this.themeToLocalPathConverter = createThemeToLocalPathConverter(
                options.getFrontendDependenciesScanner().getTheme());

        generatedFlowImports = FrontendUtils
                .getFlowGeneratedImports(options.getFrontendDirectory());
        generatedFlowDefinitions = new File(
                generatedFlowImports.getParentFile(),
                FrontendUtils.IMPORTS_D_TS_NAME);
        File generatedFolder = FrontendUtils
                .getFrontendGeneratedFolder(options.getFrontendDirectory());
        appShellImports = new File(generatedFolder,
                FrontendUtils.APP_SHELL_IMPORTS_NAME);
        appShellDefinitions = new File(generatedFolder,
                FrontendUtils.APP_SHELL_IMPORTS_D_TS_NAME);

        generatedFlowWebComponentImports = FrontendUtils
                .getFlowGeneratedWebComponentsImports(
                        options.getFrontendDirectory());
        this.chunkFolder = new File(generatedFlowImports.getParentFile(),
                CHUNKS_FOLDER);

    }

    @Override
    public void run() {
        getLogger().debug("Start updating imports file and chunk files.");
        long start = System.nanoTime();

        Map<ChunkInfo, List<CssData>> css = options
                .getFrontendDependenciesScanner().getCss();
        Map<ChunkInfo, List<String>> javascript = getMergedJavascript();
        Map<ChunkInfo, List<String>> definitionModules = collectJsDefinitionModules();

        Map<File, List<String>> output = process(css, javascript,
                definitionModules);
        writeOutput(output);
        writeWebComponentImports(filterWebComponentImports(
                mergeWebComponentOutputLines(output)));

        getLogger().debug("Imports and chunks update took {} ms.",
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }

    private Map<ChunkInfo, List<String>> getMergedJavascript() {
        getLogger().debug("Start collecting scanned JS modules and scripts.");
        long start = System.nanoTime();

        Map<ChunkInfo, List<String>> javascript;
        final FrontendDependenciesScanner scanner = options
                .getFrontendDependenciesScanner();
        Map<ChunkInfo, List<String>> modules = scanner.getModules();
        Map<ChunkInfo, List<String>> scripts = scanner.getScripts();

        if (options.isProductionMode()) {
            if (getLogger().isDebugEnabled()) {
                getLogger().debug("Found {} modules, and {} scripts.",
                        modules.size(), scripts.size());
            }
            javascript = mergeJavascript(modules, scripts);
        } else {
            Map<ChunkInfo, List<String>> modulesDevelopment = scanner
                    .getModulesDevelopment();
            Map<ChunkInfo, List<String>> scriptsDevelopment = scanner
                    .getScriptsDevelopment();

            if (getLogger().isDebugEnabled()) {
                getLogger().debug(
                        "Found {} modules, {} scripts, {} dev-mode modules and {} dev-mode scripts.",
                        modules.size(), scripts.size(),
                        modulesDevelopment.size(), scriptsDevelopment.size());
            }

            javascript = mergeJavascript(modules, modulesDevelopment, scripts,
                    scriptsDevelopment);
        }

        getLogger().debug("JS modules and scripts collected in {} ms.",
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));

        return javascript;
    }

    /**
     * Collects, for each chunk, the modules that are reached from it. These are
     * the modules that the {@link JsDefinition} interfaces the chunk reaches
     * import with {@link JsDefinitionImport}. Each module is given by the path
     * the generated files import it by. The chunk registers them when it loads,
     * so that a call finds them. A chunk gets them the same way as the
     * {@code @JsModule} of a class it reaches. A file of the project or of a
     * jar that can not be found stops the build in
     * {@link TaskGenerateJsDefinitions}, which names the interface that imports
     * it.
     */
    private Map<ChunkInfo, List<String>> collectJsDefinitionModules() {
        ClassFinder classFinder = options.getClassFinder();
        if (classFinder == null) {
            return Map.of();
        }
        Map<String, List<String>> importsByDefinition = TaskGenerateJsDefinitions
                .collectModuleImports(
                        classFinder.getAnnotatedClasses(JsDefinition.class));
        Map<ChunkInfo, List<String>> modules = new LinkedHashMap<>();
        options.getFrontendDependenciesScanner()
                .groupByChunk(importsByDefinition.keySet())
                .forEach((chunk, definitions) -> {
                    Set<String> paths = new LinkedHashSet<>();
                    for (String definition : definitions) {
                        for (String from : importsByDefinition
                                .get(definition)) {
                            paths.add(getModuleResolver().resolveImport(from));
                        }
                    }
                    if (!paths.isEmpty()) {
                        modules.put(chunk, List.copyOf(paths));
                    }
                });
        return modules;
    }

    /**
     * Renders what registers the given modules of {@link JsDefinition}
     * interfaces when the file that holds the lines loads: an import of each
     * module and its assignment to the registry the generated functions look it
     * up in.
     */
    private static List<String> renderJsDefinitionModuleLines(
            List<String> paths) {
        List<String> lines = new ArrayList<>();
        if (paths.isEmpty()) {
            return lines;
        }
        String registry = TaskGenerateJsDefinitions.MODULE_REGISTRY;
        lines.add("window.Vaadin = window.Vaadin || {};");
        lines.add("window.Vaadin.Flow = window.Vaadin.Flow || {};");
        lines.add(registry + " = " + registry + " || {};");
        for (int i = 0; i < paths.size(); i++) {
            String variable = "$jsDefinitionModule_" + i;
            // Quoted as the generated functions quote the key they look up
            String path = TaskGenerateJsDefinitions.quote(paths.get(i));
            lines.add(String.format("import * as %s from %s;", variable, path));
            lines.add(renderJsDefinitionModuleRegistration(paths.get(i))
                    + variable + ";");
        }
        return lines;
    }

    private static String renderJsDefinitionModuleRegistration(String path) {
        return TaskGenerateJsDefinitions.MODULE_REGISTRY + "["
                + TaskGenerateJsDefinitions.quote(path) + "] = ";
    }

    /**
     * Finds which of the given modules of {@link JsDefinition} interfaces the
     * imports of the application and of its app shell, and optionally of its
     * chunks, register, as written by the last run of this task.
     *
     * @param frontendDirectory
     *            the frontend folder of the project, not <code>null</code>
     * @param paths
     *            the modules, by the path the generated files import them by,
     *            not <code>null</code>
     * @param withChunks
     *            whether a module that only a chunk of a lazy route registers
     *            counts
     * @return those of the given modules that are registered
     */
    static Set<String> findRegisteredJsDefinitionModules(File frontendDirectory,
            Collection<String> paths, boolean withChunks) {
        String content = readGeneratedImports(frontendDirectory, withChunks);
        return paths.stream()
                .filter(path -> content.indexOf(
                        renderJsDefinitionModuleRegistration(path)) >= 0)
                .collect(Collectors.toSet());
    }

    /**
     * Finds which of the given modules the imports of the application and of
     * its app shell, and optionally of its chunks, import, as written by the
     * last run of this task.
     *
     * @param frontendDirectory
     *            the frontend folder of the project, not <code>null</code>
     * @param paths
     *            the modules, by the path the generated files import them by,
     *            with the query a CSS import is made with, not
     *            <code>null</code>
     * @param withChunks
     *            whether a module that only a chunk of a lazy route imports
     *            counts
     * @return those of the given modules that are imported
     */
    static Set<String> findImportedModules(File frontendDirectory,
            Collection<String> paths, boolean withChunks) {
        String content = readGeneratedImports(frontendDirectory, withChunks);
        return paths.stream().filter(
                path -> content.contains(String.format(IMPORT_TEMPLATE, path))
                        || content.contains(" from '" + path + "';"))
                .collect(Collectors.toSet());
    }

    /**
     * Reads the imports that the application page loads - those of the
     * application and of its app shell, and optionally of its chunks - as
     * written by the last run of this task. A chunk is loaded only with the
     * route it was generated for. A file that can not be read is left out.
     */
    private static String readGeneratedImports(File frontendDirectory,
            boolean withChunks) {
        File imports = FrontendUtils.getFlowGeneratedImports(frontendDirectory);
        // The page also loads the app shell imports, which hold the CSS of
        // the app shell. The imports of exported web components are not
        // loaded by the page, so they are left out.
        List<File> files = new ArrayList<>(List.of(imports,
                new File(
                        FrontendUtils
                                .getFrontendGeneratedFolder(frontendDirectory),
                        FrontendUtils.APP_SHELL_IMPORTS_NAME)));
        File[] chunks = withChunks
                ? new File(imports.getParentFile(), CHUNKS_FOLDER).listFiles()
                : null;
        if (chunks != null) {
            files.addAll(List.of(chunks));
        }
        StringBuilder content = new StringBuilder();
        for (File file : files) {
            if (!file.isFile()) {
                continue;
            }
            try {
                content.append(Files.readString(file.toPath(),
                        StandardCharsets.UTF_8));
            } catch (IOException e) {
                LoggerFactory.getLogger(AbstractUpdateImports.class)
                        .debug("Could not read {}", file, e);
            }
        }
        return content.toString();
    }

    protected void writeOutput(Map<File, List<String>> outputFiles) {
        try {
            for (Entry<File, List<String>> output : outputFiles.entrySet()) {
                generatedFilesSupport.writeIfChanged(output.getKey(),
                        output.getValue());
            }
            if (chunkFolder.exists() && chunkFolder.isDirectory()) {
                for (File existingChunk : chunkFolder.listFiles()) {
                    if (!outputFiles.containsKey(existingChunk)) {
                        FileIOUtils.deleteQuietly(existingChunk);
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to update the generated Flow imports", e);
        }
    }

    // Visible for test
    List<String> filterWebComponentImports(List<String> lines) {
        if (lines != null) {
            // Exclude Lumo global imports for exported web-component
            List<String> copy = new ArrayList<>(lines);
            copy.add(0, IMPORT_WC_INJECT);
            copy.removeIf(VAADIN_LUMO_GLOBAL_IMPORT.asPredicate());
            // Add global CSS imports with a per-webcomponent registration
            final ListIterator<String> li = copy.listIterator();
            while (li.hasNext()) {
                adaptCssInjectForWebComponent(li, li.next());
            }
            return copy;
        }
        return lines;
    }

    private void adaptCssInjectForWebComponent(ListIterator<String> iterator,
            String line) {
        Matcher matcher = INJECT_CSS_PATTERN.matcher(line);
        if (matcher.matches()) {
            // Remove from body and only add to shadowroot
            iterator.remove();
            iterator.add(String.format(INJECT_WC_CSS, matcher.group(1)));
        }
    }

    private List<String> mergeWebComponentOutputLines(
            Map<File, List<String>> outputFiles) {
        List<String> merged = new ArrayList<>();
        merged.addAll(outputFiles.getOrDefault(appShellImports,
                Collections.emptyList()));
        merged.addAll(outputFiles.getOrDefault(generatedFlowWebComponentImports,
                Collections.emptyList()));
        merged.addAll(outputFiles.getOrDefault(generatedFlowImports,
                Collections.emptyList()));
        return removeDuplicateCssImports(merged);
    }

    /**
     * Removes duplicate CSS imports from the merged web component output. Moves
     * imports to the top, then scans for CSS import lines that share the same
     * file path but have different variable indices (from different output
     * files). Keeps only the first import for each path, remaps variable
     * references in duplicate processing lines to use the kept index, and
     * deduplicates lines that became identical after remapping.
     * <p>
     * Note: the same CSS file can be imported multiple times with different
     * processing instructions (e.g. {@code @CssImport(value="bar.css",
     * themeFor="x")} producing {@code registerStyles('x', $css_5, ...)} and
     * {@code @CssImport(value="bar.css", include="y")} producing
     * {@code addCssBlock(`<style include="y">${$css_5}</style>`)}). After
     * remapping, these lines remain distinct because their content differs, so
     * both registrations are preserved.
     */
    private static List<String> removeDuplicateCssImports(List<String> lines) {
        // Deduplicate identical lines and move imports to the top
        List<String> result = new ArrayList<>(
                lines.stream().distinct().toList());
        moveImportsToTop(result);

        Map<String, String> pathToFirstIndex = new LinkedHashMap<>();
        Map<String, String> remappedIndices = new LinkedHashMap<>();

        // Remove duplicate import lines immediately
        Iterator<String> it = result.iterator();
        while (it.hasNext()) {
            String line = it.next();
            if (!line.startsWith("import ") && !line.isBlank()) {
                break;
            }
            Matcher m = CSS_IMPORT_PATTERN.matcher(line);
            if (m.find()) {
                String first = pathToFirstIndex.putIfAbsent(m.group(2),
                        m.group(1));
                if (first != null) {
                    remappedIndices.put(m.group(1), first);
                    it.remove();
                }
            }
        }

        if (remappedIndices.isEmpty()) {
            return result;
        }

        // Build a single pattern matching all duplicate indices.
        // (?!\d) prevents _1 from matching _10
        String indexAlt = String.join("|", remappedIndices.keySet());
        Pattern pattern = Pattern
                .compile("(\\$cssFromFile_|\\$css_|flow_css_mod_)(" + indexAlt
                        + ")(?!\\d)");

        // Remap processing lines and deduplicate results
        LinkedHashSet<String> deduplicated = new LinkedHashSet<>();
        for (String line : result) {
            String remapped = pattern.matcher(line)
                    .replaceAll(mr -> Matcher.quoteReplacement(
                            mr.group(1) + remappedIndices.get(mr.group(2))));
            deduplicated.add(remapped);
        }
        return new ArrayList<>(deduplicated);
    }

    // Move all import lines to the top, before any non-import lines
    private static void moveImportsToTop(List<String> lines) {
        if (!lines.isEmpty()) {
            List<String> imports = new ArrayList<>(lines);
            imports.removeIf(line -> !line.startsWith("import "));
            lines.removeIf(line -> line.startsWith("import "));
            lines.addAll(0, imports);
        }
    }

    private void writeWebComponentImports(List<String> lines) {
        if (lines != null) {
            try {
                generatedFilesSupport.writeIfChanged(
                        generatedFlowWebComponentImports, lines);
            } catch (IOException e) {
                throw new IllegalStateException(
                        "Failed to update the generated Flow imports for exported web component",
                        e);
            }
        }
    }

    /**
     * Processes what the scanner found and produces a set of files to write to
     * the generated folder.
     *
     * @param css
     *            the css data found by the scanner
     * @param javascript
     *            the javascript imports found by the scanner
     * @param definitionModules
     *            the modules of the {@link JsDefinition} interfaces that each
     *            chunk registers
     * @return a map from file nane to the lines for that file
     */
    private Map<File, List<String>> process(Map<ChunkInfo, List<CssData>> css,
            Map<ChunkInfo, List<String>> javascript,
            Map<ChunkInfo, List<String>> definitionModules) {
        getLogger().debug("Start sorting imports to lazy and eager.");
        int cssLineOffset = 0;
        long start = System.nanoTime();

        Map<File, List<String>> files = new HashMap<>();

        Map<ChunkInfo, List<String>> lazyJavascript = new LinkedHashMap<>();
        List<String> eagerJavascript = new ArrayList<>();
        Map<ChunkInfo, List<String>> lazyCss = new LinkedHashMap<>();
        List<CssData> eagerCssData = new ArrayList<>();
        List<CssData> appShellCssData = new ArrayList<>();
        List<CssData> webComponentCssData = new ArrayList<>();
        for (Entry<ChunkInfo, List<String>> entry : javascript.entrySet()) {
            if (isLazyRoute(entry.getKey())) {
                lazyJavascript.put(entry.getKey(), entry.getValue());
            } else {
                eagerJavascript.addAll(entry.getValue());
            }
        }
        Map<ChunkInfo, List<String>> lazyDefinitionModules = new LinkedHashMap<>();
        Set<String> eagerDefinitionModules = new LinkedHashSet<>();
        definitionModules.forEach((chunk, paths) -> {
            if (isLazyRoute(chunk)) {
                lazyDefinitionModules.put(chunk, paths);
            } else {
                eagerDefinitionModules.addAll(paths);
            }
        });

        for (Entry<ChunkInfo, List<CssData>> entry : css.entrySet()) {
            boolean hasThemeFor = entry.getValue().stream()
                    .anyMatch(cssData -> cssData.getThemefor() != null);
            if (isLazyRoute(entry.getKey()) && !hasThemeFor) {
                List<String> cssLines = getCssLines(entry.getValue(),
                        cssLineOffset);
                cssLineOffset += cssLines.size();
                if (!cssLines.isEmpty()) {
                    lazyCss.put(entry.getKey(), cssLines);
                }
            } else {
                if (entry.getKey().equals(ChunkInfo.APP_SHELL)) {
                    appShellCssData.addAll(entry.getValue());
                } else if (entry.getKey().equals(ChunkInfo.WEB_COMPONENT)) {
                    webComponentCssData.addAll(entry.getValue());
                } else {
                    eagerCssData.addAll(entry.getValue());
                }
            }
        }

        getLogger().debug("Imports sorting took {} ms.",
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));

        List<String> chunkLoader = new ArrayList<>();

        if (!lazyJavascript.isEmpty() || !lazyCss.isEmpty()
                || !lazyDefinitionModules.isEmpty()) {
            getLogger().debug("Start generating lazy loaded chunks.");
            start = System.nanoTime();

            chunkLoader.add("");
            chunkLoader.add("const loadOnDemand = (key) => {" + "\n"
                    + "  const pending = [];");
            Set<ChunkInfo> mergedChunkKeys = merge(lazyJavascript.keySet(),
                    lazyCss.keySet());
            mergedChunkKeys.addAll(lazyDefinitionModules.keySet());
            Set<String> processedChunkHashes = new HashSet<>(
                    mergedChunkKeys.size());

            for (ChunkInfo chunkInfo : mergedChunkKeys) {
                List<String> chunkLines = new ArrayList<>();
                if (lazyJavascript.containsKey(chunkInfo)) {
                    chunkLines.addAll(
                            getModuleLines(lazyJavascript.get(chunkInfo)));
                }
                boolean hasLazyCss = lazyCss.containsKey(chunkInfo);
                if (hasLazyCss) {
                    chunkLines.add(IMPORT_INJECT);
                    chunkLines.add(THEMABLE_MIXIN_IMPORT);
                    chunkLines.addAll(lazyCss.get(chunkInfo));
                }
                chunkLines.addAll(
                        renderJsDefinitionModuleLines(lazyDefinitionModules
                                .getOrDefault(chunkInfo, List.of())));

                if (chunkLines.isEmpty()) {
                    continue;
                }

                String chunkContentHash = BundleUtils.getChunkHash(chunkLines);

                String chunkFilename = "chunk-" + chunkContentHash + ".js";

                String ifClauses = chunkInfo.getDependencyTriggers().stream()
                        .map(BundleUtils::getChunkId)
                        .map(hash -> String.format("key === '%s'", hash))
                        .collect(Collectors.joining(" || "));
                String codeBlock = String.format("  if (%s) {", ifClauses)
                        + "\n"
                        + String.format(
                                "    pending.push(import('./chunks/%s'));",
                                chunkFilename)
                        + "\n" + "  }";
                chunkLoader.add(codeBlock);

                boolean chunkNotExist = processedChunkHashes
                        .add(chunkContentHash);
                if (chunkNotExist) {
                    File chunkFile = new File(chunkFolder, chunkFilename);
                    files.put(chunkFile, chunkLines);
                }
            }

            chunkLoader.add("  return Promise.all(pending);" + "\n" + "}");
            chunkLoader.add("");

            getLogger().debug("Lazy chunks generation took {} ms.",
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        } else {
            chunkLoader.add(
                    "const loadOnDemand = (key) => { return Promise.resolve(0); }");
        }

        List<String> appShellLines = new ArrayList<>();
        List<String> appShellCssLines = getCssLines(appShellCssData,
                cssLineOffset);
        cssLineOffset += appShellCssLines.size();
        if (!appShellCssLines.isEmpty()) {
            appShellLines.add(IMPORT_INJECT);
            appShellLines.add(THEMABLE_MIXIN_IMPORT);
            appShellLines.addAll(appShellCssLines);
        }
        if (FrontendBuildUtils.isTailwindCssEnabled(options)) {
            String importPath = "Frontend/"
                    + options.getFrontendDirectory().toPath()
                            .relativize(options.getFrontendGeneratedFolder()
                                    .toPath())
                            .toString()
                    + "/" + FrontendUtils.TAILWIND_JS;
            appShellLines.add(String.format(IMPORT_TEMPLATE, importPath));
        }
        moveImportsToTop(appShellLines);
        files.put(appShellImports, appShellLines);
        files.put(appShellDefinitions, Collections.singletonList("export {}"));

        List<String> mainLines = new ArrayList<>();

        // Convert eager CSS data to JS and deduplicate it
        List<String> mainCssLines = getCssLines(eagerCssData, cssLineOffset);
        cssLineOffset += mainCssLines.size();
        if (!mainCssLines.isEmpty()) {
            mainLines.add(IMPORT_INJECT);
            mainLines.add(THEMABLE_MIXIN_IMPORT);
            mainLines.addAll(mainCssLines);
        }
        mainLines.addAll(getModuleLines(eagerJavascript));
        mainLines.addAll(renderJsDefinitionModuleLines(
                List.copyOf(eagerDefinitionModules)));

        if (!webComponentCssData.isEmpty()) {
            files.put(generatedFlowWebComponentImports,
                    getCssLines(webComponentCssData, cssLineOffset));
        }

        moveImportsToTop(mainLines);

        mainLines.addAll(chunkLoader);
        mainLines.add("window.Vaadin = window.Vaadin || {};");
        mainLines.add("window.Vaadin.Flow = window.Vaadin.Flow || {};");
        mainLines.add("window.Vaadin.Flow.loadOnDemand = loadOnDemand;");
        mainLines.add("window.Vaadin.Flow.resetFocus = " + RESET_FOCUS_JS);

        files.put(generatedFlowImports, mainLines);
        files.put(generatedFlowDefinitions,
                Collections.singletonList("export {}"));

        return files;
    }

    private boolean isLazyRoute(ChunkInfo key) {
        if (key.getType() != EntryPointType.ROUTE) {
            return false;
        }

        return !key.isEager();
    }

    /**
     * Get generated modules to import.
     *
     * @return generated modules
     */
    Collection<String> getGeneratedModules() {
        return NodeUpdater.getGeneratedModules(options.getFrontendDirectory());
    }

    /**
     * Get logger for this instance.
     *
     * @return a logger
     */
    protected abstract Logger getLogger();

    List<String> resolveModules(Collection<String> modules) {
        return modules.stream().filter(module -> !isLoadedAtRuntime(module))
                .map(module -> resolveResource(module)).toList();
    }

    /**
     * Whether the given module is left out of the generated imports because of
     * its protocol, as the browser loads it from where it is when the page
     * needs it.
     */
    static boolean isLoadedAtRuntime(String module) {
        return module.startsWith(ApplicationConstants.CONTEXT_PROTOCOL_PREFIX)
                || module.startsWith(ApplicationConstants.BASE_PROTOCOL_PREFIX)
                || UrlUtil.isExternal(module);
    }

    private Collection<? extends String> resolveGeneratedModules(
            Collection<String> generatedModules) {
        return generatedModules.stream()
                .map(module -> resolveGeneratedModule(module)).toList();
    }

    String resolveGeneratedModule(String module) {
        return FrontendUtils.FRONTEND_GENERATED_FLOW_IMPORT_PATH + module;
    }

    /**
     * Returns the JS code lines representing the CSS data provided as a
     * parameter.
     * <p>
     * Deduplicates the data so that each CSSData instance is loaded / injected
     * only once.
     *
     * @param css
     *            the CSS import data
     * @return the JS statements needed to import and apply the CSS data
     */
    private List<String> getCssLines(List<CssData> css, int startOffset) {
        List<String> lines = new ArrayList<>();

        Set<String> cssNotFound = new HashSet<>();
        LinkedHashSet<CssData> allCss = new LinkedHashSet<>(css);
        int i = startOffset;
        for (CssData cssData : allCss) {
            if (!addCssLines(lines, cssData, i)) {
                cssNotFound.add(cssData.getValue());
            }
            i++;
        }

        if (!cssNotFound.isEmpty()) {
            String prefix = String.format(
                    "Failed to find the following css files in the `node_modules` or `%s` directory tree:",
                    options.getFrontendDirectory().getPath());

            String suffix;
            if (options.getTokenFile() == null
                    && !options.getFrontendDirectory().exists()) {
                suffix = "Unable to locate frontend resources and missing token file. "
                        + "Please run the `prepare-frontend` Vaadin plugin goal before deploying the application";
            } else {
                suffix = String.format(
                        "Check that they exist or are installed. If you use a custom directory "
                                + "for your resource files instead of the default `frontend` folder "
                                + "then make sure it's correctly configured (e.g. set '%s' property)",
                        FrontendUtils.PARAM_FRONTEND_DIR);
            }

            boolean needsNodeModules = options.isFrontendHotdeploy()
                    || options.isBundleBuild();
            if (getLogger().isInfoEnabled() && needsNodeModules) {
                getLogger().info(notFoundMessage(cssNotFound, prefix, suffix));
            }
        }
        return lines;
    }

    protected String resolveResource(String importPath) {
        return getModuleResolver().resolveResource(importPath);
    }

    // Created when first used, since the logger of a subclass is not there
    // yet while this constructor runs
    private FrontendModuleResolver getModuleResolver() {
        if (moduleResolver == null) {
            moduleResolver = new FrontendModuleResolver(options, getLogger(),
                    () -> null);
        }
        return moduleResolver;
    }

    protected void addLines(Collection<String> lines, String content) {
        lines.addAll(Arrays.asList(content.split("\\R")));
    }

    protected String getThemeIdPrefix() {
        return "flow_css_mod";
    }

    protected abstract String getImportsNotFoundMessage();

    @SafeVarargs
    private Map<ChunkInfo, List<String>> mergeJavascript(
            Map<ChunkInfo, List<String>>... javascripts) {
        Map<ChunkInfo, List<String>> result = new LinkedHashMap<>();
        Collection<? extends String> generated = resolveGeneratedModules(
                getGeneratedModules());
        for (Map<ChunkInfo, List<String>> javascript : javascripts) {

            for (Entry<ChunkInfo, List<String>> entry : javascript.entrySet()) {
                result.computeIfAbsent(entry.getKey(), e -> new ArrayList<>())
                        .addAll(resolveModules(entry.getValue()));
            }
        }

        result.computeIfAbsent(ChunkInfo.GLOBAL, e -> new ArrayList<>())
                .addAll(generated);
        return result;

    }

    protected <T> List<String> merge(Map<T, List<String>> outputFiles) {
        List<String> result = new ArrayList<>();
        outputFiles.forEach((key, value) -> result.addAll(value));
        return result;
    }

    private Set<ChunkInfo> merge(Set<ChunkInfo> set1, Set<ChunkInfo> set2) {
        Set<ChunkInfo> set = new LinkedHashSet<>(set1);
        set.addAll(set2);
        return set;
    }

    private Set<String> getUniqueEs6ImportPaths(Collection<String> modules) {
        Set<String> npmNotFound = new HashSet<>();
        Set<String> resourceNotFound = new HashSet<>();
        Set<String> es6ImportPaths = new LinkedHashSet<>();
        AbstractTheme theme = options.getFrontendDependenciesScanner()
                .getTheme();

        Set<String> visited = new HashSet<>();

        for (String originalModulePath : modules) {
            String translatedModulePath = originalModulePath;
            String localModulePath = null;
            if (theme != null
                    && (originalModulePath.startsWith(theme.getBaseUrl())
                            || originalModulePath
                                    .startsWith("./" + theme.getBaseUrl()))) {
                translatedModulePath = theme.translateUrl(translatedModulePath);
                localModulePath = themeToLocalPathConverter
                        .apply(translatedModulePath);
            }

            if (localModulePath != null
                    && frontendFileExists(localModulePath)) {
                es6ImportPaths.add(toValidBrowserImport(localModulePath));
            } else if (isGeneratedFlowFile(translatedModulePath)) {
                es6ImportPaths.add(translatedModulePath);
            } else if (importedFileExists(translatedModulePath)) {
                es6ImportPaths.add(toValidBrowserImport(translatedModulePath));
            } else if (importedFileExists(originalModulePath)) {
                es6ImportPaths.add(toValidBrowserImport(originalModulePath));
            } else if (originalModulePath.startsWith("./")) {
                resourceNotFound.add(originalModulePath);
            } else {
                npmNotFound.add(originalModulePath);
                es6ImportPaths.add(originalModulePath);
            }

            handleImports(originalModulePath, theme, es6ImportPaths, visited);
        }

        if (!resourceNotFound.isEmpty()) {
            String prefix = "Failed to find the following files: ";
            String suffix;
            if (options.getTokenFile() == null
                    && !options.getFrontendDirectory().exists()) {
                suffix = "Unable to locate frontend resources and missing token file. "
                        + "Please run the `prepare-frontend` Vaadin plugin goal before deploying the application";
            } else {
                suffix = String.format("%n  Locations searched were:"
                        + "%n      - `%s` in this project"
                        + "%n      - `%s` in included JARs"
                        + "%n      - `%s` in included JARs"
                        + "%n%n  Please, double check that those files exist. If you use a custom directory "
                        + "for your resource files instead of default "
                        + "`frontend` folder then make sure you it's correctly configured "
                        + "(e.g. set '%s' property)",
                        options.getFrontendDirectory().getPath(),
                        Constants.RESOURCES_FRONTEND_DEFAULT,
                        COMPATIBILITY_RESOURCES_FRONTEND_DEFAULT,
                        FrontendUtils.PARAM_FRONTEND_DIR);
            }
            if (inMemoryCollection()) {
                es6ImportPaths.addAll(resourceNotFound);
                return es6ImportPaths;
            }
            throw new IllegalStateException(
                    notFoundMessage(resourceNotFound, prefix, suffix));
        }

        boolean needsNodeModules = options.isFrontendHotdeploy()
                || options.isBundleBuild();
        if (!npmNotFound.isEmpty() && getLogger().isInfoEnabled()
                && needsNodeModules) {
            getLogger().info(notFoundMessage(npmNotFound,
                    "Failed to find the following imports in the `node_modules` tree:",
                    getImportsNotFoundMessage()));
        }
        return es6ImportPaths;
    }

    private static UnaryOperator<String> createThemeToLocalPathConverter(
            AbstractTheme theme) {
        UnaryOperator<String> convertToLocalPath;
        if (theme != null) {
            // (#5964) Allows:
            // - custom @Theme with files placed in /frontend
            // - customize an already themed component
            // @vaadin/vaadin-grid/theme/lumo/vaadin-grid.js ->
            // theme/lumo/vaadin-grid.js
            String themePath = theme.getThemeUrl();
            Pattern themePattern = Pattern.compile("@.+" + themePath);
            convertToLocalPath = path -> themePattern.matcher(path)
                    .replaceFirst(themePath);
        } else {
            convertToLocalPath = UnaryOperator.identity();
        }
        return convertToLocalPath;
    }

    private boolean isGeneratedFlowFile(String localModulePath) {
        return localModulePath
                .startsWith(FrontendUtils.FRONTEND_GENERATED_FLOW_IMPORT_PATH);
    }

    /**
     * If in memory collection we are collecting for devBundle check.
     *
     * @return {@code true} if devBundle in memory collecting
     */
    protected boolean inMemoryCollection() {
        return false;
    }

    private List<String> getModuleLines(Collection<String> modules) {
        return getUniqueEs6ImportPaths(modules).stream()
                .map(path -> String.format(IMPORT_TEMPLATE, path)).toList();
    }

    private boolean frontendFileExists(String jsImport) {
        File file = getFile(options.getFrontendDirectory(), jsImport);
        return file.exists();
    }

    /**
     * Validate that the file {@code importName} can be found.
     *
     * @param importName
     *            name of the file
     * @return {@code true} if file is found
     */
    protected boolean importedFileExists(String importName) {
        File file = getImportedFrontendFile(importName);
        if (file != null) {
            return true;
        }

        // full path import e.g
        // /node_modules/@vaadin/vaadin-grid/vaadin-grid-column.js
        boolean found = isFile(options.getNodeModulesFolder(), importName);
        if (importName.toLowerCase().endsWith(".css")) {
            return found;
        }
        // omitted the .js extension e.g.
        // /node_modules/@vaadin/vaadin-grid/vaadin-grid-column
        found = found
                || isFile(options.getNodeModulesFolder(), importName + ".js");
        // has a package.json file e.g. /node_modules/package-name/package.json
        found = found || isFile(options.getNodeModulesFolder(), importName,
                PACKAGE_JSON);

        return found;
    }

    /**
     * Returns a file for the {@code jsImport} path ONLY if it's either in the
     * {@code frontend} or {@value FrontendUtils#JAR_RESOURCES_IMPORT} folder.
     * <p>
     * This method doesn't care about "published" WC paths (like
     * "@vaadin/vaadin-grid" and so on). See the
     * {@link #importedFileExists(String)} method implementation.
     *
     * @return a file on FS if it exists and it's inside the frontend folder or
     *         the jar resources folder, otherwise returns {@code null}
     */
    private File getImportedFrontendFile(String jsImport) {
        // file is in /frontend
        File file = getJsImportFile(options.getFrontendDirectory(), jsImport);
        if (file.exists()) {
            return file;
        }
        // file is a flow resource e.g.
        // Frontend/generated/addons/gridConnector.js
        file = getJsImportFile(getJarResourcesFolder(), jsImport);

        return file.exists() ? file : null;
    }

    private File getJarResourcesFolder() {
        return new File(options.getFrontendGeneratedFolder(),
                FrontendUtils.JAR_RESOURCES_FOLDER);
    }

    private File getJsImportFile(File base, String path) {
        File file = getFile(base, path);

        if (file.isDirectory()) {
            // import './foo' seems to be valid according to tools when 'foo' is
            // a directory. What is imported is 'foo/index.js'.
            file = new File(file, "index.js");
        }
        return file;
    }

    private File getFile(File base, String... path) {
        return new File(base, String.join("/", path));
    }

    private boolean isFile(File base, String... path) {
        return getFile(base, path).isFile();
    }

    /**
     * Adds CSS imports to the generated flow imports file based on the given
     * CssImport data.
     *
     * @param lines
     *            collection of generated file lines to add imports to
     * @param cssData
     *            CssImport data
     * @param i
     *            imported CSS counter
     * @return true if the imported CSS files does exist, false otherwise
     */
    protected boolean addCssLines(Collection<String> lines, CssData cssData,
            int i) {
        String cssFile = resolveResource(cssData.getValue());
        boolean found = importedFileExists(cssFile);
        String cssImport = toValidBrowserImport(cssFile);
        // Without this, Vite adds the CSS also to the document
        cssImport += INLINE_QUERY;

        Map<String, String> optionalsMap = new LinkedHashMap<>();
        if (cssData.getInclude() != null) {
            optionalsMap.put("include", cssData.getInclude());
        }
        if (cssData.getId() != null && cssData.getThemefor() != null) {
            throw new IllegalStateException(
                    "provide either id or themeFor for @CssImport of resource "
                            + cssData.getValue() + ", not both");
        }
        if (cssData.getId() != null) {
            optionalsMap.put("moduleId", cssData.getId());
        } else if (cssData.getThemefor() != null) {
            optionalsMap.put("moduleId", getThemeIdPrefix() + "_" + i);
        }
        String optionals = "";
        if (!optionalsMap.isEmpty()) {
            optionals = ", " + optionalsMap.keySet().stream()
                    .map(k -> k + ": '" + optionalsMap.get(k) + "'")
                    .collect(Collectors.joining(", ", "{", "}"));
        }

        if (cssData.getThemefor() != null || cssData.getId() != null) {
            String themeFor = cssData.getThemefor() != null
                    ? cssData.getThemefor()
                    : "";
            addLines(lines, String.format(REGISTER_STYLES_FOR_TEMPLATE, i,
                    cssImport, themeFor, optionals));
        } else if (cssData.getInclude() != null) {
            if (!lines.contains("function addCssBlock(block) {")) {
                addLines(lines, CSS_PREPARE);
            }
            String include = cssData.getInclude() != null
                    ? " include=\"" + cssData.getInclude() + "\""
                    : "";
            addLines(lines,
                    String.format(CSS_BASIC_TPL, i, cssImport, include));
        } else {
            addLines(lines, String.format(INJECT_CSS, i, cssImport));
        }
        return found || !options.isBundleBuild();
    }

    private String notFoundMessage(Set<String> files, String prefix,
            String suffix) {
        return String.format("%n%n  %s%n      - %s%n  %s%n%n", prefix,
                String.join("\n      - ", files), suffix);
    }

    private String toValidBrowserImport(String jsImport) {
        return getModuleResolver().toValidBrowserImport(jsImport);
    }

    private void visitImportsRecursively(Path filePath, String path,
            AbstractTheme theme, Collection<String> imports,
            Set<String> visitedImports) throws IOException {

        if (!resolvedImportPathsCache.containsKey(filePath)) {
            String content = null;
            try (final Stream<String> contentStream = Files.lines(filePath,
                    StandardCharsets.UTF_8)) {
                content = contentStream.collect(Collectors.joining("\n"));
            } catch (UncheckedIOException ioe) {
                if (ioe.getCause() instanceof MalformedInputException) {
                    getLogger().trace(
                            "Failed to read file '{}' found from Es6 import statements. "
                                    + "This is probably due to it being a binary file, "
                                    + "in which case it doesn't matter as imports are only in js/ts files.",
                            filePath.toString(), ioe);
                    return;
                }
                throw ioe;
            }
            ImportExtractor extractor = new ImportExtractor(content);
            resolvedImportPathsCache.put(filePath,
                    extractor.getImportedPaths().stream().map(importedPath -> {
                        // A CSS file imported with ?inline only provides its
                        // content as a string. Keep the query, or Vite also
                        // injects the CSS into the document.
                        String query = importedPath.endsWith(INLINE_QUERY)
                                ? INLINE_QUERY
                                : "";
                        // try to resolve path relatively to original filePath
                        // (inside user
                        // frontend folder)
                        importedPath = StringUtil.stripSuffix(importedPath,
                                INLINE_QUERY);
                        String resolvedPath = resolve(importedPath, filePath,
                                path);
                        File file = getImportedFrontendFile(resolvedPath);
                        if (file == null && !importedPath.startsWith("./")) {
                            // In case such file doesn't exist it may be
                            // external: inside node_modules folder
                            file = getFile(options.getNodeModulesFolder(),
                                    importedPath);
                            if (!file.exists()) {
                                file = null;
                            }
                            resolvedPath = importedPath;
                        }
                        if (file == null) {
                            // don't do anything if such file doesn't exist at
                            // all
                            return null;
                        }
                        return normalizePath(
                                resolvedPath.replaceAll("\\\\", "/")) + query;
                    }).filter(Objects::nonNull).toList());
        }
        List<String> resolvedPaths = resolvedImportPathsCache.get(filePath);

        for (String resolvedPathWithQuery : resolvedPaths) {
            String resolvedPath = StringUtil.stripSuffix(resolvedPathWithQuery,
                    INLINE_QUERY);
            String query = resolvedPathWithQuery
                    .substring(resolvedPath.length());
            if (theme != null && (resolvedPath.startsWith(theme.getBaseUrl())
                    || resolvedPath.startsWith("./" + theme.getBaseUrl()))) {
                String translatedPath = theme.translateUrl(resolvedPath);
                // With the query, as an import with ?inline does not apply
                // the CSS that an import without it does
                if (!visitedImports.contains(translatedPath + query)
                        && importedFileExists(translatedPath)) {
                    visitedImports.add(translatedPath + query);
                    imports.add(normalizeImportPath(translatedPath) + query);
                }
            } else {
                visitedImports.add(resolvedPath);
                imports.add(normalizeImportPath(resolvedPath) + query);
            }
            handleImports(resolvedPath, theme, imports, visitedImports);
        }
    }

    void handleImports(String path, AbstractTheme theme,
            Collection<String> imports, Set<String> visitedImports) {
        if (visitedImports.contains(path)) {
            return;
        }
        File file = getImportedFrontendFile(path);
        if (file == null) {
            return;
        }
        Path filePath = file.toPath();
        String normalizedPath = filePath.normalize().toString().replace("\\",
                "/");
        if (!visitedImports.add(normalizedPath)) {
            return;
        }
        try {
            visitImportsRecursively(filePath, path, theme, imports,
                    visitedImports);
        } catch (IOException exception) {
            getLogger().warn(
                    "Could not read file {}. Skipping "
                            + "applying theme for its imports",
                    file.getPath(), exception);
        }
    }

    /**
     * Resolves {@code importedPath} declared in the {@code moduleFile} whose
     * path (used in the app) is {@code path}.
     *
     * @param importedPath
     *            the path to resolve
     * @param moduleFile
     *            the path to file which contains the import
     * @param path
     *            the path which is used in the app for the {@code moduleFile}
     * @return resolved path to use in the application
     */
    private String resolve(String importedPath, Path moduleFile, String path) {
        String pathPrefix = moduleFile.toString();
        int pathLength = path.length();
        // path may have been resolved as `path/index.js`, if path points to a
        // directory
        if (!moduleFile.endsWith(path) && moduleFile.endsWith("index.js")) {
            pathLength += 9;
        }
        pathPrefix = pathPrefix.substring(0, pathPrefix.length() - pathLength);
        try {
            String resolvedPath = moduleFile.getParent().resolve(importedPath)
                    .toString();
            if (resolvedPath.startsWith(pathPrefix)) {
                resolvedPath = resolvedPath.substring(pathPrefix.length());
            }
            return resolvedPath;
        } catch (InvalidPathException ipe) {
            getLogger().error("Invalid import '{}' in file '{}'", importedPath,
                    moduleFile);
            getLogger().debug("Failed to resolve path.", ipe);
        }
        return importedPath;
    }

    private String normalizePath(String path) {
        boolean startsWithDotSlash = path.startsWith("./");
        File file = new File(path);
        String normalized = file.toPath().normalize().toString().replace("\\",
                "/");
        // Preserve the './' prefix if it was originally present
        if (startsWithDotSlash && !normalized.startsWith("./")) {
            normalized = "./" + normalized;
        }
        return normalized;
    }

    private String normalizeImportPath(String path) {
        return toValidBrowserImport(normalizePath(path));
    }

}
