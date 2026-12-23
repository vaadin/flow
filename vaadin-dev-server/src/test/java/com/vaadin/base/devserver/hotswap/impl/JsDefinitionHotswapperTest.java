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

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.dynamic.loading.ClassReloadingStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.base.devserver.hotswap.HotswapClassEvent;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.ReflectionCache;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.frontend.Options;
import com.vaadin.flow.server.frontend.TaskGenerateJsDefinitions;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.server.startup.ApplicationConfigurationFactory;
import com.vaadin.flow.shared.Registration;
import com.vaadin.tests.util.MockDeploymentConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JsDefinitionHotswapperTest {

    @JsDefinition
    interface GreeterJs extends JsInvokers {
        @JsExpression("window.alert($0); this.focus()")
        void showGreeting(String greeting);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./greeting.js", exports = "greet")
    interface ImportingGreeterJs extends JsInvokers {
        @JsExpression("greet(this, $0)")
        void showGreeting(String greeting);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./missing-greeting.js", exports = "greet")
    interface MissingModuleGreeterJs extends JsInvokers {
        @JsExpression("greet(this, $0)")
        void showGreeting(String greeting);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./js-definition-hotswap-addon.js", exports = "greet")
    interface JarImportingGreeterJs extends JsInvokers {
        @JsExpression("greet(this, $0)")
        void showGreeting(String greeting);
    }

    @JsDefinition
    interface CounterJs extends JsInvokers {
        @JsExpression("this.count = ($0 || 0) + 1")
        void count(Integer from);
    }

    @JsDefinition
    @JsStringFallback
    interface FallbackJs extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsFunctionParameterNames({ "item" })
    interface TemplateSnippet extends JsSnippet {
    }

    @JsDefinition
    interface TemplateJs extends JsSnippets {
        @JsExpression("return item.name + $0;")
        TemplateSnippet label(String suffix);
    }

    // Only extended, so not a definition itself
    interface ScrollableJs extends JsInvokers {
        @JsExpression("this.scrollTop = $0")
        void scrollTo(int top);
    }

    // Only extended, and imports what its JavaScript calls
    @JsDefinitionImport(from = "./scroll.js", namespace = "scroll")
    interface ImportingScrollableJs extends JsInvokers {
        @JsExpression("scroll.to(this, $0)")
        void scrollTo(int top);
    }

    // What ImportingScrollableJs is redefined to: only the import changes
    @JsDefinitionImport(from = "./smooth-scroll.js", namespace = "scroll")
    interface EditedImportingScrollableJs extends JsInvokers {
        @JsExpression("scroll.to(this, $0)")
        void scrollTo(int top);
    }

    @JsDefinition
    interface ImportingScrollingListJs extends ImportingScrollableJs {
    }

    // What ScrollableJs is redefined to
    interface EditedScrollableJs extends JsInvokers {
        @JsExpression("this.scrollLeft = $0")
        void scrollTo(int top);
    }

    // Only extended, and declares JavaScript without @JsExpression
    interface PopoverJs extends JsInvokers {
        void showPopover();
    }

    @JsDefinition
    interface PopoverMenuJs extends PopoverJs {
        @JsExpression("this.scrollTop = 0")
        void scrollToTop();
    }

    @JsDefinition
    interface ScrollingListJs extends ScrollableJs {
        @JsExpression("this.scrollTop = this.scrollHeight")
        void scrollToEnd();
    }

    // Annotations are not inherited, so it needs its own
    @JsDefinition
    interface DetailedListJs extends ScrollingListJs {
        @JsExpression("this.dataset.detail = $0")
        void showDetail(String detail);
    }

    static class NotADefinition {
    }

    // Records what a change is warned about. A missing definition is not
    // logged; an import the application did not load still is, so that a
    // case can check what the developer is told.
    private static class TestHotswapper extends JsDefinitionHotswapper {
        private final List<String> reported = new ArrayList<>();
        private final List<String> unregistered = new ArrayList<>();
        private final List<String> notSentAsStrings = new ArrayList<>();
        // Most cases are about which definitions a change reaches, so every
        // missing one counts, as if none could be sent as a string
        private boolean everyDefinitionNeedsTheBundle = true;
        // The functions the development bundle has, none unless a case says
        private Set<String> bundledFunctionIds = Set.of();

        @Override
        boolean lacksJsFunction(String functionId, VaadinService service) {
            return !bundledFunctionIds.contains(functionId);
        }

        @Override
        List<Class<?>> findRequiringBundle(Options options,
                List<Class<?>> missing) {
            return everyDefinitionNeedsTheBundle ? missing
                    : super.findRequiringBundle(options, missing);
        }

        @Override
        void warnAboutMissingDefinitions(List<Class<?>> definitions) {
            definitions.stream().map(Class::getName).forEach(reported::add);
        }

        @Override
        void warnAboutDefinitionsNotSentAsStrings(List<Class<?>> definitions) {
            definitions.stream().map(Class::getName)
                    .forEach(notSentAsStrings::add);
        }

        @Override
        void warnAboutUnregisteredImports(List<Class<?>> definitions) {
            definitions.stream().map(Class::getName).forEach(unregistered::add);
            super.warnAboutUnregisteredImports(definitions);
        }
    }

    @TempDir
    File projectFolder;

    private TestHotswapper hotswapper;
    private MockVaadinServletService service;
    private File frontendFolder;
    private ApplicationConfiguration configuration;

    @BeforeEach
    void setUp() throws IOException {
        hotswapper = new TestHotswapper();

        MockDeploymentConfiguration deploymentConfiguration = new MockDeploymentConfiguration();
        deploymentConfiguration.setProjectFolder(projectFolder);
        service = new MockVaadinServletService(deploymentConfiguration);
        // Resolved the way the production code resolves it, so a case writes
        // the file where the hotswapper looks for it
        frontendFolder = FrontendUtils
                .getProjectFrontendDir(deploymentConfiguration);
        // What the importing definitions import from the project, as a module
        // that can not be found is not written
        Files.createDirectories(frontendFolder.toPath());
        for (String module : List.of("greeting.js", "scroll.js",
                "smooth-scroll.js")) {
            Files.writeString(frontendFolder.toPath().resolve(module), "");
        }

        configuration = mock(ApplicationConfiguration.class);
        // What a browser runs without the frontend dev server is a bundle,
        // which a case has to opt out of to get the file written again.
        when(configuration.getMode()).thenReturn(Mode.DEVELOPMENT_BUNDLE);
        when(service.getLookup().lookup(ApplicationConfigurationFactory.class))
                .thenReturn(context -> configuration);
    }

    /**
     * Puts the frontend dev server in play, which is what can replace the
     * generated file in a running browser.
     */
    private void withFrontendDevServer() {
        when(configuration.getMode())
                .thenReturn(Mode.DEVELOPMENT_FRONTEND_LIVERELOAD);
    }

    private File generatedFile() {
        return new File(
                FrontendUtils.getFrontendGeneratedFolder(frontendFolder),
                FrontendUtils.JS_DEFINITIONS_FILE_NAME);
    }

    private String readGeneratedDefinitions() throws IOException {
        return Files.readString(generatedFile().toPath(),
                StandardCharsets.UTF_8);
    }

    /**
     * Writes the file as a build writes it for the given interface, where the
     * hotswapper looks for it, which is what a browser would be running.
     */
    private void writeGeneratedDefinitionsFor(Class<?> definition) {
        Options options = new Options(mock(Lookup.class),
                new ClassFinder.DefaultClassFinder(getClass().getClassLoader()),
                null).withFrontendDirectory(frontendFolder);
        TaskGenerateJsDefinitions.updateJsDefinitions(options,
                List.of(definition));
    }

    /**
     * Writes the generated imports of the application as the build writes them
     * when it starts, registering the given modules by the path the generated
     * functions look them up by.
     */
    private void registerModules(String... paths) throws IOException {
        File imports = FrontendUtils.getFlowGeneratedImports(frontendFolder);
        Files.createDirectories(imports.getParentFile().toPath());
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < paths.length; i++) {
            lines.add("import * as $jsDefinitionModule_" + i + " from \""
                    + paths[i] + "\";");
            lines.add("window.Vaadin.Flow.jsDefinitionModules[\"" + paths[i]
                    + "\"] = $jsDefinitionModule_" + i + ";");
        }
        Files.write(imports.toPath(), lines, StandardCharsets.UTF_8);
    }

    /**
     * Edits the written file, to make it the older version of the declarations
     * that a browser would still be running.
     */
    private void editGeneratedDefinitions(String declared, String previously)
            throws IOException {
        Files.writeString(generatedFile().toPath(),
                readGeneratedDefinitions().replace(declared, previously),
                StandardCharsets.UTF_8);
    }

    private void classesChanged(Class<?>... classes) {
        hotswapper.onClassesChange(
                new HotswapClassEvent(service, Set.of(classes), true));
    }

    @Test
    void fileCarriesTheDeclarations_nothingReported() {
        writeGeneratedDefinitionsFor(GreeterJs.class);

        classesChanged(GreeterJs.class);

        assertTrue(hotswapper.reported.isEmpty(),
                "a browser running what the interface declares needs nothing said about it: "
                        + hotswapper.reported);
    }

    @Test
    void fileDoesNotCarryTheDeclarations_reported() {
        classesChanged(GreeterJs.class);

        assertEquals(List.of(GreeterJs.class.getName()), hotswapper.reported,
                "without the dev server only a build can put them there, so say so");
    }

    @Test
    void fileDoesNotCarryTheDeclarations_onlyWhatNeedsTheBundleReported() {
        hotswapper.everyDefinitionNeedsTheBundle = false;

        classesChanged(GreeterJs.class, ImportingGreeterJs.class,
                DynamicImportGreeterJs.class);

        assertEquals(Stream
                .of(ImportingGreeterJs.class, DynamicImportGreeterJs.class)
                .map(Class::getName).sorted().toList(),
                hotswapper.reported.stream().sorted().toList(),
                "only the build resolves what these import, while the server sends the JavaScript of the other as a string");
        assertTrue(hotswapper.notSentAsStrings.isEmpty(),
                hotswapper.notSentAsStrings::toString);
    }

    // The file is written at every start, while the bundle is kept when it
    // lacks only JavaScript that can run as a string, so only the bundle tells
    // whether such a call finds its function
    @ParameterizedTest
    @CsvSource({ "WARN, false, false, true", "STRICT, false, false, true",
            "WARN, true, false, true", "STRICT, true, true, false",
            "WARN, false, true, false" })
    void policyKeepsStringsFromBeingSent_warnedWhenTheBundleLacksTheFunction(
            ContentSecurityPolicyMode mode, boolean fileCarriesIt,
            boolean bundleHasIt, boolean warned) {
        hotswapper.everyDefinitionNeedsTheBundle = false;
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setContentSecurityPolicyMode(mode);
        if (fileCarriesIt) {
            writeGeneratedDefinitionsFor(GreeterJs.class);
        }
        if (bundleHasIt) {
            hotswapper.bundledFunctionIds = TaskGenerateJsDefinitions
                    .findFunctionsRunningWithoutBundle(GreeterJs.class);
        }

        classesChanged(GreeterJs.class, ImportingGreeterJs.class);

        assertEquals(warned ? List.of(GreeterJs.class.getName()) : List.of(),
                hotswapper.notSentAsStrings,
                "the policy keeps the server from sending its JavaScript as a string");
        assertEquals(List.of(ImportingGreeterJs.class.getName()),
                hotswapper.reported);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void warnAboutDefinitionsNotSentAsStrings_namesTheDefinitionsWhenWarningsAreLogged(
            boolean warnEnabled) {
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(warnEnabled);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(JsDefinitionHotswapper.class))
                    .thenReturn(logger);
            new JsDefinitionHotswapper().warnAboutDefinitionsNotSentAsStrings(
                    List.of(GreeterJs.class, ImportingGreeterJs.class));
        }

        verify(logger, times(warnEnabled ? 1 : 0)).warn(
                contains("Restart the application, which rebuilds the bundle"),
                eq(GreeterJs.class.getName() + ", "
                        + ImportingGreeterJs.class.getName()));
    }

    // Only the method that can run as a string changed, so the file still has
    // what the bundle was built from for the one that needs the bundle
    @ParameterizedTest
    @CsvSource({ "OFF, false, false", "WARN, false, true",
            "WARN, true, false" })
    void mixedDefinition_onlyStringMethodChanged_notReportedAndWarnedPerFunction(
            ContentSecurityPolicyMode mode, boolean bundleHasStringFunction,
            boolean warned) throws IOException, NoSuchMethodException {
        hotswapper.everyDefinitionNeedsTheBundle = false;
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setContentSecurityPolicyMode(mode);
        writeGeneratedDefinitionsFor(MixedGreeterJs.class);
        editGeneratedDefinitions("'current'", "'previous'");
        // The bundle was built with the function that needs it
        Set<String> bundled = new HashSet<>(Set.of(
                JsCall.functionId(MixedGreeterJs.class.getMethod("greet"))));
        if (bundleHasStringFunction) {
            bundled.addAll(TaskGenerateJsDefinitions
                    .findFunctionsRunningWithoutBundle(MixedGreeterJs.class));
        }
        hotswapper.bundledFunctionIds = bundled;

        classesChanged(MixedGreeterJs.class);

        assertTrue(hotswapper.reported.isEmpty(),
                hotswapper.reported::toString);
        assertEquals(
                warned ? List.of(MixedGreeterJs.class.getName()) : List.of(),
                hotswapper.notSentAsStrings);
    }

    @JsDefinition
    interface BuildConstantJs extends JsInvokers {
        // The build replaces the constant, which the browser does not know
        @JsExpression(value = "this.hidden = !VITE_ENABLED", requiresBundle = true)
        void hide();
    }

    // Adding the attribute leaves the text of the function in the file as it
    // was, while the bundle lacks the function, which ran as a string before
    @ParameterizedTest
    @CsvSource({ "false, true", "true, false" })
    void requiresBundleAddedByHotswap_reportedWhenTheBundleLacksIt(
            boolean bundled, boolean reported) throws NoSuchMethodException {
        hotswapper.everyDefinitionNeedsTheBundle = false;
        writeGeneratedDefinitionsFor(BuildConstantJs.class);
        if (bundled) {
            hotswapper.bundledFunctionIds = Set.of(
                    JsCall.functionId(BuildConstantJs.class.getMethod("hide")));
        }

        classesChanged(BuildConstantJs.class);

        assertEquals(
                reported ? List.of(BuildConstantJs.class.getName()) : List.of(),
                hotswapper.reported);
    }

    @ParameterizedTest
    @EnumSource(value = ContentSecurityPolicyMode.class, names = { "OFF",
            "WARN" })
    void mixedDefinition_bundleOnlyMethodChanged_reported(
            ContentSecurityPolicyMode mode) throws IOException {
        hotswapper.everyDefinitionNeedsTheBundle = false;
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setContentSecurityPolicyMode(mode);
        writeGeneratedDefinitionsFor(MixedGreeterJs.class);
        editGeneratedDefinitions("module.greet(this)", "module.greet()");
        // The bundle has every function, so only the file tells the change
        Set<String> bundled = new HashSet<>(TaskGenerateJsDefinitions
                .findFunctionsRunningWithoutBundle(MixedGreeterJs.class));
        bundled.addAll(TaskGenerateJsDefinitions
                .findFunctionsRequiringBundle(MixedGreeterJs.class));
        hotswapper.bundledFunctionIds = bundled;

        classesChanged(MixedGreeterJs.class);

        assertEquals(List.of(MixedGreeterJs.class.getName()),
                hotswapper.reported);
        assertTrue(hotswapper.notSentAsStrings.isEmpty(),
                hotswapper.notSentAsStrings::toString);
    }

    @Test
    void dynamicImportOnlyTheBuildResolves_policyKeepsStringsFromBeingSent_reportedNotWarned() {
        hotswapper.everyDefinitionNeedsTheBundle = false;
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setContentSecurityPolicyMode(ContentSecurityPolicyMode.WARN);

        classesChanged(DynamicImportGreeterJs.class);

        assertEquals(List.of(DynamicImportGreeterJs.class.getName()),
                hotswapper.reported);
        assertTrue(hotswapper.notSentAsStrings.isEmpty(),
                hotswapper.notSentAsStrings::toString);
    }

    @JsDefinition
    interface MixedGreeterJs extends JsInvokers {
        @JsExpression("import('./greeting.js').then(module => module.greet(this))")
        void greet();

        @JsExpression("this.title = 'current'")
        void setTitle();
    }

    @JsDefinition
    interface DynamicImportGreeterJs extends JsInvokers {
        @JsExpression("import('./greeting.js').then(module => module.greet(this))")
        void greet();
    }

    @Test
    void frontendDevServerRunning_appliedInsteadOfReported()
            throws IOException {
        writeGeneratedDefinitionsFor(GreeterJs.class);
        editGeneratedDefinitions("window.alert($0); this.focus()",
                "window.alert($0)");
        withFrontendDevServer();

        classesChanged(GreeterJs.class);

        assertTrue(hotswapper.reported.isEmpty(),
                "with the dev server the change is applied, not reported: "
                        + hotswapper.reported);
        assertTrue(
                readGeneratedDefinitions()
                        .contains("window.alert($0); this.focus()"),
                "and what the browser reloads is what the interface declares now");
    }

    @Test
    void importingDefinitionChanged_frontendDevServerRunning_appliedWithItsImports()
            throws IOException {
        writeGeneratedDefinitionsFor(ImportingGreeterJs.class);
        editGeneratedDefinitions("greet(this, $0)", "greet($0)");
        registerModules("Frontend/greeting.js");
        withFrontendDevServer();

        classesChanged(ImportingGreeterJs.class);

        assertTrue(hotswapper.reported.isEmpty(),
                "the module of the import resolves as the build resolves it: "
                        + hotswapper.reported);
        assertTrue(hotswapper.unregistered.isEmpty(),
                "the module was loaded when the application started: "
                        + hotswapper.unregistered);
        String generated = readGeneratedDefinitions();
        assertTrue(generated.contains("greet(this, $0)"), generated);
        assertTrue(generated.contains("\"Frontend/greeting.js\""), generated);
    }

    @Test
    void jarImportingDefinitionChanged_frontendDevServerRunning_importsTheCopiedFile()
            throws IOException {
        writeGeneratedDefinitionsFor(JarImportingGreeterJs.class);
        editGeneratedDefinitions("greet(this, $0)", "greet($0)");
        registerModules(
                "Frontend/generated/jar-resources/js-definition-hotswap-addon.js");
        withFrontendDevServer();

        classesChanged(JarImportingGreeterJs.class);

        assertTrue(hotswapper.reported.isEmpty(),
                hotswapper.reported::toString);
        // Found in META-INF/frontend on the class path of the application,
        // as the build finds it
        String generated = readGeneratedDefinitions();
        assertTrue(generated.contains("greet(this, $0)"), generated);
        assertTrue(generated.contains(
                "\"Frontend/generated/jar-resources/js-definition-hotswap-addon.js\""),
                generated);
        assertTrue(hotswapper.unregistered.isEmpty(),
                hotswapper.unregistered::toString);
    }

    @Test
    void definitionImportingAModuleNotFound_notWrittenAndReported()
            throws IOException, NoSuchMethodException {
        withFrontendDevServer();

        classesChanged(MissingModuleGreeterJs.class);

        assertTrue(hotswapper.reported.isEmpty(),
                "a restart stops on the module too: " + hotswapper.reported);
        String functionId = JsCall.functionId(MissingModuleGreeterJs.class
                .getMethod("showGreeting", String.class));
        assertFalse(readGeneratedDefinitions().contains(functionId),
                "the dev server would fail on the import");
    }

    @JsDefinition
    interface MixedMissingModuleJs extends JsInvokers {
        @JsExpression("import('./missing-greeting.js').then(module => module.greet(this))")
        void greet();

        @JsExpression("this.title = 'current'")
        void setTitle();
    }

    @ParameterizedTest
    @EnumSource(ContentSecurityPolicyMode.class)
    void definitionImportingAModuleNotFound_withoutDevServer_notReported(
            ContentSecurityPolicyMode mode) {
        hotswapper.everyDefinitionNeedsTheBundle = false;
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setContentSecurityPolicyMode(mode);

        classesChanged(MixedMissingModuleJs.class);

        // The bundle lacks both functions, but a restart stops on the module
        assertEquals(List.of(), hotswapper.reported);
        assertEquals(List.of(), hotswapper.notSentAsStrings);
    }

    @Test
    void frontendDevServerRunningAndFileUpToDate_fileLeftAlone() {
        writeGeneratedDefinitionsFor(GreeterJs.class);
        // A moment in the past, so that a write of the same content shows
        generatedFile().setLastModified(System.currentTimeMillis() - 60_000);
        long untouched = generatedFile().lastModified();
        withFrontendDevServer();

        classesChanged(GreeterJs.class);

        assertTrue(hotswapper.reported.isEmpty(),
                "the browser is running what the interface declares: "
                        + hotswapper.reported);
        assertEquals(untouched, generatedFile().lastModified(),
                "a redefinition that changes no JavaScript should leave the file alone, or the dev server replaces the module in every browser for nothing");
    }

    @Test
    void frontendDevServerRunningButNothingCanBeWritten_reported() {
        // A directory where the file belongs: the change cannot be applied, so
        // it is reported rather than passing as applied
        generatedFile().mkdirs();
        withFrontendDevServer();

        classesChanged(GreeterJs.class);

        assertEquals(List.of(GreeterJs.class.getName()), hotswapper.reported);
    }

    @Test
    void snippetTypeChanged_definitionsReturningItReportedAndCacheCleared()
            throws IOException {
        writeGeneratedDefinitionsFor(GreeterJs.class);
        writeGeneratedDefinitionsFor(TemplateJs.class);
        // What the file holds for the definition when the type declared
        // other names than it does now
        editGeneratedDefinitions("return function (item) {",
                "return function (row) {");
        // A definition that is no longer on the class path, which is skipped
        Files.writeString(generatedFile().toPath(),
                "window.Vaadin.Flow.jsDefinitionNames[\"gone\"] = \"com.example.GoneJs.run/0\";"
                        + System.lineSeparator(),
                StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        List<Class<?>> cleared = new ArrayList<>();
        Registration registration = ReflectionCache
                .addClearAllAction(cleared::add);

        try {
            classesChanged(TemplateSnippet.class);

            assertEquals(List.of(TemplateJs.class.getName()),
                    hotswapper.reported,
                    "the definition returning the type now declares other JavaScript than the bundle carries");
            assertTrue(cleared.contains(TemplateJs.class),
                    "what was cached of the definition depends on the type: "
                            + cleared);
            assertFalse(cleared.contains(GreeterJs.class),
                    "a definition not returning the type is left alone");
        } finally {
            registration.remove();
        }
    }

    @Test
    void snippetTypeChangedWithADefinitionReturningIt_reportedOnce()
            throws IOException {
        writeGeneratedDefinitionsFor(TemplateJs.class);
        editGeneratedDefinitions("return function (item) {",
                "return function (row) {");

        classesChanged(TemplateSnippet.class, TemplateJs.class);

        assertEquals(List.of(TemplateJs.class.getName()), hotswapper.reported);
    }

    @Test
    void snippetTypeChanged_frontendDevServerRunning_definitionsReturningItApplied()
            throws IOException {
        writeGeneratedDefinitionsFor(TemplateJs.class);
        editGeneratedDefinitions("return function (item) {",
                "return function (row) {");
        withFrontendDevServer();

        classesChanged(TemplateSnippet.class);

        assertTrue(hotswapper.reported.isEmpty(),
                hotswapper.reported::toString);
        assertTrue(
                readGeneratedDefinitions().contains("return function (item) {"),
                "what the browser reloads is called with the names the type declares now");
    }

    @Test
    void extendedInterfaceChanged_definitionsExtendingItReported()
            throws IOException {
        writeGeneratedDefinitionsFor(GreeterJs.class);
        writeGeneratedDefinitionsFor(ScrollingListJs.class);
        // What the file holds when the extended interface declared other
        // JavaScript than it does now
        editGeneratedDefinitions("this.scrollTop = $0", "this.scrollLeft = $0");

        List<Class<?>> cleared = new ArrayList<>();
        Registration registration = ReflectionCache
                .addClearAllAction(cleared::add);

        try {
            classesChanged(ScrollableJs.class);

            assertEquals(List.of(ScrollingListJs.class.getName()),
                    hotswapper.reported,
                    "the definition extending the interface now declares other JavaScript than the bundle carries");
            assertTrue(cleared.contains(ScrollingListJs.class),
                    "what was cached of the definition depends on the interface: "
                            + cleared);
            assertFalse(cleared.contains(GreeterJs.class),
                    "a definition not extending the interface is left alone");
        } finally {
            registration.remove();
        }
    }

    @Test
    void extendedInterfaceWithoutExpressions_definitionsExtendingItReported()
            throws IOException {
        writeGeneratedDefinitionsFor(PopoverMenuJs.class);
        // What the file holds when the extended interface declared another
        // method than it does now
        editGeneratedDefinitions("return this.showPopover();",
                "return this.hidePopover();");

        classesChanged(PopoverJs.class);

        assertEquals(List.of(PopoverMenuJs.class.getName()),
                hotswapper.reported,
                "a method without @JsExpression declares JavaScript too");
    }

    @Test
    void extendedInterfaceRedefinedInPlace_definitionsExtendingItSeeTheNewJavaScript() {
        // Copies, so that the redefinition leaves the classes of the other
        // cases alone. Defined without a code source, so a coverage agent does
        // not add members that the redefinition would then remove.
        Map<String, Class<?>> copies = new ByteBuddy()
                .redefine(ScrollableJs.class).make()
                .include(new ByteBuddy().redefine(ScrollingListJs.class).make())
                .load(new URLClassLoader(new URL[0],
                        getClass().getClassLoader()),
                        ClassLoadingStrategy.Default.CHILD_FIRST)
                .getAllLoaded().values().stream()
                .collect(Collectors.toMap(Class::getName, type -> type));
        Class<?> parent = copies.get(ScrollableJs.class.getName());
        Class<?> definition = copies.get(ScrollingListJs.class.getName());
        // What the bundle was built from, which also has the definition list
        // its methods before the redefinition
        writeGeneratedDefinitionsFor(definition);
        new JsCall(definition, "scrollTo", List.of(1)).getFunctionId();

        // In place, as the JVM redefines a class: the definition keeps the
        // copies of the inherited methods it made before
        ByteBuddyAgent.install();
        new ByteBuddy().redefine(EditedScrollableJs.class)
                .name(ScrollableJs.class.getName()).make()
                .load(parent.getClassLoader(),
                        ClassReloadingStrategy.fromInstalledAgent());
        // Done by ReflectionCacheHotswapper before the hotswappers run
        ReflectionCache.clearAll(parent);

        // The loader of the application, which is what the definitions the
        // generated file names are loaded with
        Thread thread = Thread.currentThread();
        ClassLoader contextClassLoader = thread.getContextClassLoader();
        thread.setContextClassLoader(parent.getClassLoader());
        try {
            classesChanged(parent);
        } finally {
            thread.setContextClassLoader(contextClassLoader);
        }

        assertEquals(List.of(definition.getName()), hotswapper.reported,
                "the definition now inherits other JavaScript than the bundle carries");
        assertEquals(JsCall.functionId("this.scrollLeft = $0", 1, false),
                new JsCall(definition, "scrollTo", List.of(1)).getFunctionId(),
                "a call should name the function of the JavaScript the interface declares now");
    }

    @Test
    void extendedInterfaceImportRedefinedInPlace_definitionsExtendingItImportTheNewModule()
            throws IOException, NoSuchMethodException {
        // Copies, so that the redefinition leaves the classes of the other
        // cases alone, as above
        Map<String, Class<?>> copies = new ByteBuddy()
                .redefine(ImportingScrollableJs.class).make()
                .include(new ByteBuddy()
                        .redefine(ImportingScrollingListJs.class).make())
                .load(new URLClassLoader(new URL[0],
                        getClass().getClassLoader()),
                        ClassLoadingStrategy.Default.CHILD_FIRST)
                .getAllLoaded().values().stream()
                .collect(Collectors.toMap(Class::getName, type -> type));
        Class<?> parent = copies.get(ImportingScrollableJs.class.getName());
        Class<?> definition = copies
                .get(ImportingScrollingListJs.class.getName());
        writeGeneratedDefinitionsFor(definition);
        new JsCall(definition, "scrollTo", List.of(1)).getFunctionId();
        registerModules("Frontend/scroll.js");
        withFrontendDevServer();

        // Only the annotation of the interface changes, in place
        ByteBuddyAgent.install();
        new ByteBuddy().redefine(EditedImportingScrollableJs.class)
                .name(ImportingScrollableJs.class.getName()).make()
                .load(parent.getClassLoader(),
                        ClassReloadingStrategy.fromInstalledAgent());
        ReflectionCache.clearAll(parent);

        Thread thread = Thread.currentThread();
        ClassLoader contextClassLoader = thread.getContextClassLoader();
        thread.setContextClassLoader(parent.getClassLoader());
        Logger logger = mock(Logger.class);
        when(logger.isWarnEnabled()).thenReturn(true);
        try (MockedStatic<LoggerFactory> loggerFactory = Mockito
                .mockStatic(LoggerFactory.class, Mockito.CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(JsDefinitionHotswapper.class))
                    .thenReturn(logger);
            classesChanged(parent);
        } finally {
            thread.setContextClassLoader(contextClassLoader);
        }

        assertTrue(hotswapper.reported.isEmpty(),
                hotswapper.reported::toString);
        // Only the module of the import before the change was loaded when the
        // application started, so the developer is told which definition
        // needs a restart
        verify(logger).warn(contains("until the application is restarted"),
                eq(definition.getName()));
        assertTrue(
                readGeneratedDefinitions()
                        .contains("\"Frontend/smooth-scroll.js\""),
                "the definition extending the interface should use the module it imports now");
        assertEquals(
                JsCall.functionId(EditedImportingScrollableJs.class
                        .getMethod("scrollTo", int.class)),
                new JsCall(definition, "scrollTo", List.of(1)).getFunctionId(),
                "a call should name the function of the imports the interface declares now");
    }

    @Test
    void extendedDefinitionChanged_definitionsExtendingItReported()
            throws IOException {
        writeGeneratedDefinitionsFor(ScrollingListJs.class);
        writeGeneratedDefinitionsFor(DetailedListJs.class);
        editGeneratedDefinitions("this.scrollTop = this.scrollHeight",
                "this.scrollTop = 0");

        classesChanged(ScrollingListJs.class);

        assertEquals(
                Set.of(ScrollingListJs.class.getName(),
                        DetailedListJs.class.getName()),
                Set.copyOf(hotswapper.reported),
                "an annotated interface carries its JavaScript into the definitions extending it too");
    }

    @Test
    void noDefinitionChanged_nothingReported() {
        classesChanged(NotADefinition.class);

        assertTrue(hotswapper.reported.isEmpty(),
                "a class that declares no JavaScript is not a frontend change");
    }

    @JsDefinition
    @JsStringFallback
    interface ImportingFallbackJs extends JsInvokers {
        @JsExpression("import('./greeting.js').then(module => module.greet(this))")
        void greet();
    }

    // The bundle has the function that needs it under the identifier the
    // build gives it, which differs from that of the call for a fallback
    @ParameterizedTest
    @CsvSource({ "BUILD, false", "NONE, true", "CALL, true" })
    void stringFallbackChanged_reportedOnlyWhenTheBundleLacksTheBuildFunction(
            String bundledId, boolean reported) throws NoSuchMethodException {
        hotswapper.everyDefinitionNeedsTheBundle = false;
        writeGeneratedDefinitionsFor(ImportingFallbackJs.class);
        Set<String> buildIds = TaskGenerateJsDefinitions
                .findFunctionsRequiringBundle(ImportingFallbackJs.class);
        Method greet = ImportingFallbackJs.class.getMethod("greet");
        String callId = JsCall.functionId(greet);
        hotswapper.bundledFunctionIds = switch (bundledId) {
        case "BUILD" -> buildIds;
        case "CALL" -> Set.of(callId);
        default -> Set.of();
        };

        classesChanged(ImportingFallbackJs.class);

        assertEquals(reported ? List.of(ImportingFallbackJs.class.getName())
                : List.of(), hotswapper.reported);
    }

    @Test
    void stringFallbackChanged_listedForTheServer() throws IOException {
        classesChanged(FallbackJs.class);

        File list = Path.of(projectFolder.getPath(), "target", "classes",
                Constants.VAADIN_SERVLET_RESOURCES,
                Constants.JS_STRING_FALLBACKS_FILE).toFile();
        assertTrue(Files.readString(list.toPath())
                .contains(FallbackJs.class.getName()), list::toString);
    }

    @Test
    void stringFallbackChanged_gradleProject_listedWithGradleResources()
            throws IOException {
        ((MockDeploymentConfiguration) service.getDeploymentConfiguration())
                .setApplicationOrSystemProperty(InitParameters.BUILD_FOLDER,
                        "build");
        // What Gradle has on the class path of the running application
        File gradleResources = Path
                .of(projectFolder.getPath(), "build", "resources", "main")
                .toFile();
        gradleResources.mkdirs();

        classesChanged(FallbackJs.class);

        File list = new File(gradleResources, Constants.VAADIN_SERVLET_RESOURCES
                + Constants.JS_STRING_FALLBACKS_FILE);
        assertTrue(Files.readString(list.toPath())
                .contains(FallbackJs.class.getName()), list::toString);
    }
}
