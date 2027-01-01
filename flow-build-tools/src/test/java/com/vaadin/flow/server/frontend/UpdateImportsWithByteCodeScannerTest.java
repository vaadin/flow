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
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.io.IOUtils;
import org.hamcrest.Matcher;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.internal.BundleUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.StringUtil;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsModuleInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.internal.DependencyTrigger;
import com.vaadin.flow.server.LoadDependenciesOnStartup;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.CoreMatchers.allOf;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateImportsWithByteCodeScannerTest extends AbstractUpdateImportsTest {

    private final static String CHUNK_PATTERN_STRING = "chunks\\/chunk-";

    private final static Pattern CHUNK_PATTERN = Pattern
            .compile(CHUNK_PATTERN_STRING);

    @Override
    protected FrontendDependenciesScanner getScanner(ClassFinder finder) {
        return new FrontendDependenciesScanner.FrontendDependenciesScannerFactory()
                .createScanner(false, finder, true, null, true, false);
    }

    @Test
    void assertFullSortOrder() throws MalformedURLException {
        List<String> expectedJsModuleImports = new ArrayList<>();
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-mixed-component.js';");
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-something-else.js';");
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-something-else';");
        expectedJsModuleImports.add(
                "import '@vaadin/vaadin-mixed-component/src/vaadin-custom-themed-component.js';");
        expectedJsModuleImports.add("import 'Frontend/local-p3-template.js';");
        expectedJsModuleImports.add("import 'jsmodule/h.js';");
        expectedJsModuleImports.add("import 'jsmodule/g.js';");
        super.assertFullSortOrder(expectedJsModuleImports);
    }

    @JavaScript("./lazy-component-javascript.js")
    @JsModule("./lazy-component-jsmodule.js")
    @CssImport("./lazy-component-cssimport.css")
    public static class LazyComponent extends Component {

    }

    @JavaScript("./eager-component-javascript.js")
    @JsModule("./eager-component-jsmodule-2.js")
    @JsModule("./eager-component-jsmodule-1.js")
    @CssImport("./eager-component-cssimport.css")
    public static class EagerComponent extends Component {

    }

    @Route(value = "lazy")
    static class LazyRoute extends Component {
        LazyComponent lazyComponent;
    }

    @Route(value = "eager")
    static class EagerRoute extends Component {
        EagerComponent eagerComponent;
    }

    public static class TriggerClass1 extends Component {
    }

    public static class TriggerClass2 extends Component {
    }

    @Route(value = "lazy")
    @DependencyTrigger(TriggerClass1.class)
    static class LazyRouteWithOtherTrigger extends Component {
        LazyComponent lazyComponent;
    }

    @Route(value = "lazy")
    @DependencyTrigger({ TriggerClass1.class, TriggerClass2.class })
    static class LazyRouteWithOtherTriggers extends Component {
        LazyComponent lazyComponent;
    }

    @LoadDependenciesOnStartup(EagerRoute.class)
    static class LazyEagerAppConf implements AppShellConfigurator {
    }

    @LoadDependenciesOnStartup(MainView.class)
    static class LazyAppConf implements AppShellConfigurator {
    }

    @Test
    void lazyRouteIsLazyLoaded() throws Exception {
        Class<?>[] testClasses = { MainView.class, LazyAppConf.class,
                NodeTestComponents.TranslatedImports.class,
                NodeTestComponents.LocalP3Template.class, LazyRoute.class,
                UI.class };

        createExpectedLazyImports();
        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();

        File flowGeneratedFolder = FrontendUtils
                .getFlowGeneratedFolder(frontendDirectory);
        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        File flowGeneratedImportsDTs = new File(flowGeneratedFolder,
                FrontendUtils.IMPORTS_D_TS_NAME);

        assertTrue(output.containsKey(flowGeneratedImports));
        assertTrue(output.containsKey(flowGeneratedImportsDTs));

        Optional<File> chunkFile = findOptionalChunkFile(output);
        assertTrue(chunkFile.isPresent());
        assertTrue(output.containsKey(chunkFile.get()));

        String mainImportContent = String.join("\n",
                output.get(flowGeneratedImports));
        String lazyChunkContent = String.join("\n",
                output.get(chunkFile.get()));

        assertImports(mainImportContent, lazyChunkContent,
                new String[] { "Frontend/local-p3-template.js", },
                new String[] { "Frontend/lazy-component-javascript.js",
                        "Frontend/lazy-component-jsmodule.js",
                        "Frontend/lazy-component-cssimport.css" });
    }

    @Test
    void lazyAndEagerRoutesProperlyHandled() throws Exception {
        Class<?>[] testClasses = { LazyRoute.class, EagerRoute.class,
                LazyEagerAppConf.class, UI.class };

        createExpectedLazyImports();
        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();

        File flowGeneratedFolder = FrontendUtils
                .getFlowGeneratedFolder(frontendDirectory);
        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        File flowGeneratedImportsDTs = new File(flowGeneratedFolder,
                FrontendUtils.IMPORTS_D_TS_NAME);

        assertTrue(output.containsKey(flowGeneratedImports));
        assertTrue(output.containsKey(flowGeneratedImportsDTs));

        Optional<File> chunkFile = findOptionalChunkFile(output);
        assertTrue(chunkFile.isPresent());
        assertTrue(output.containsKey(chunkFile.get()));

        String mainImportContent = String.join("\n",
                output.get(flowGeneratedImports));
        String lazyChunkContent = String.join("\n",
                output.get(chunkFile.get()));

        assertImports(mainImportContent, lazyChunkContent,
                new String[] { "Frontend/eager-component-cssimport.css",
                        "Frontend/eager-component-javascript.js",
                        "Frontend/eager-component-jsmodule-2.js",
                        "Frontend/eager-component-jsmodule-1.js" },
                new String[] { "Frontend/lazy-component-cssimport.css",
                        "Frontend/lazy-component-javascript.js",
                        "Frontend/lazy-component-jsmodule.js", });
    }

    private void createExpectedLazyImports() throws IOException {
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./lazy-component-javascript.js");
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./lazy-component-jsmodule.js");
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./lazy-component-cssimport.css");
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./eager-component-javascript.js");
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./eager-component-jsmodule-2.js");
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./eager-component-jsmodule-1.js");
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./eager-component-cssimport.css");
    }

    @Test
    void lazyRouteTriggeredByOtherComponent() throws Exception {
        createExpectedLazyImports();

        Class<?>[] testClasses = { LazyRouteWithOtherTrigger.class,
                LazyAppConf.class, UI.class };

        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();
        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        String mainImportContent = String.join("\n",
                output.get(flowGeneratedImports));

        // Chunk named after route
        assertEquals(1,
                CHUNK_PATTERN.matcher(mainImportContent).results().count());

        // Trigger is only trigger and not route
        String routeHash = StringUtil.getHash(
                LazyRouteWithOtherTrigger.class.getName(),
                StandardCharsets.UTF_8);
        String triggerHash = StringUtil.getHash(TriggerClass1.class.getName(),
                StandardCharsets.UTF_8);
        assertTrue(mainImportContent.contains("key === '" + triggerHash + "'"));
        assertFalse(mainImportContent.contains("key === '" + routeHash + "'"));
    }

    @Test
    void lazyRouteTriggeredByOtherComponents() throws Exception {
        createExpectedLazyImports();

        Class<?>[] testClasses = { LazyRouteWithOtherTriggers.class,
                LazyAppConf.class, UI.class };

        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();
        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        String mainImportContent = String.join("\n",
                output.get(flowGeneratedImports));

        String routeHash = StringUtil.getHash(
                LazyRouteWithOtherTriggers.class.getName(),
                StandardCharsets.UTF_8);
        String trigger1Hash = StringUtil.getHash(TriggerClass1.class.getName(),
                StandardCharsets.UTF_8);
        String trigger2Hash = StringUtil.getHash(TriggerClass2.class.getName(),
                StandardCharsets.UTF_8);
        // Chunk named after route
        assertEquals(1,
                CHUNK_PATTERN.matcher(mainImportContent).results().count());

        // Trigger is only trigger and not route
        assertTrue(
                mainImportContent.contains("key === '" + trigger1Hash + "'"));
        assertTrue(
                mainImportContent.contains("key === '" + trigger2Hash + "'"));
        assertFalse(mainImportContent.contains("key === '" + routeHash + "'"));
    }

    @Test
    void cssImportFromAppShellAndThemeWork() throws Exception {
        Class<?>[] testClasses = { ThemeCssImport.class, UI.class };
        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();

        assertNotNull(output);
        assertEquals(4, output.size());

        Optional<File> appShellFile = output.keySet().stream()
                .filter(file -> file.getName().endsWith("app-shell-imports.js"))
                .findAny();
        assertTrue(appShellFile.isPresent());
        List<String> appShellLines = output.get(appShellFile.get());

        assertOnce(
                "import { injectGlobalCss } from 'Frontend/generated/jar-resources/theme-util.js';",
                appShellLines);
        assertOnce("from 'Frontend/foo.css?inline';", appShellLines);
        assertOnce("from 'lumo-css-import.css?inline';", appShellLines);

        Optional<File> appShellDTsFile = output.keySet().stream().filter(
                file -> file.getName().endsWith("app-shell-imports.d.ts"))
                .findAny();
        assertTrue(appShellDTsFile.isPresent());
        List<String> appShellDTsLines = output.get(appShellDTsFile.get());
        assertEquals(1, appShellDTsLines.size());
        assertOnce("export {}", appShellDTsLines);
    }

    @Test
    void cssInLazyChunkWorks() throws Exception {
        Class<?>[] testClasses = { FooCssImport.class, UI.class };
        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();

        assertNotNull(output);
        assertEquals(5, output.size());

        Optional<File> chunkFile = findOptionalChunkFile(output);
        assertTrue(chunkFile.isPresent());

        List<String> chunkLines = output.get(chunkFile.get());
        assertOnce("import { injectGlobalCss } from", chunkLines);
        assertOnce("from 'Frontend/foo.css?inline';", chunkLines);
        assertOnce("import $cssFromFile_0 from", chunkLines);
        assertOnce("injectGlobalCss($cssFromFile_0", chunkLines);

        // assert lines order is preserved
        assertEquals(
                "import { injectGlobalCss } from 'Frontend/generated/jar-resources/theme-util.js';\n",
                chunkLines.get(0));
        assertEquals(
                "import { css, unsafeCSS, registerStyles } from '@vaadin/vaadin-themable-mixin';",
                chunkLines.get(1));
    }

    private static Optional<File> findOptionalChunkFile(
            Map<File, List<String>> output) {
        return output.keySet().stream()
                .filter(file -> file.getName().contains("chunk-")).findAny();
    }

    private void assertImports(String mainImportContent,
            String lazyImportContent, String[] mainImports,
            String[] lazyImports) {

        for (String mainImport : mainImports) {
            assertTrue(mainImportContent.contains(mainImport),
                    "Main import should contain " + mainImport);
            assertFalse(lazyImportContent.contains(mainImport),
                    "Lazy import should not contain " + mainImport);
        }

        for (String lazyImport : lazyImports) {
            assertFalse(mainImportContent.contains(lazyImport),
                    "Main import should not contain " + lazyImport);
            assertTrue(lazyImportContent.contains(lazyImport),
                    "Lazy import should contain " + lazyImport);
        }

    }

    @Route("")
    public static class RootView extends Component {

    }

    @Route("login")
    public static class LoginView extends Component {

    }

    @Route("other")
    @JavaScript("./lazy-component-javascript.js")
    public static class OtherView extends Component {

    }

    @Route("clone")
    @JavaScript("./lazy-component-javascript.js")
    public static class CloneView extends Component {

    }

    @Route("order-1")
    @JavaScript("./lazy-component-javascript.js")
    public static class OrderView1 extends Component {

    }

    @Route("order-2")
    @JavaScript("./lazy-component-javascript.js")
    public static class OrderView2 extends Component {

    }

    @Route("order-3")
    @JavaScript("./lazy-component-javascript.js")
    public static class OrderView3 extends Component {

    }

    @Route("order-4")
    @JavaScript("./lazy-component-javascript.js")
    public static class OrderView4 extends Component {

    }

    @Route("order-5")
    @JavaScript("./lazy-component-javascript.js")
    public static class OrderView5 extends Component {

    }

    @Route("order-6")
    @JavaScript("./lazy-component-javascript.js")
    public static class OrderView6 extends Component {

    }

    @JsDefinition
    @JsDefinitionImport(from = "./connector.js")
    // Without an extension, as the bundler finds it
    @JsDefinitionImport(from = "./connector-helper", exports = "format")
    // A file of a jar
    @JsDefinitionImport(from = "./jar-exact.js", exports = "exact")
    // Files of an npm package, one found as pkg-connector.ts and one not
    // installed, which is imported anyway, as a @JsModule is
    @JsDefinitionImport(from = "@vaadin/test-pkg/pkg-connector", exports = "pkg")
    @JsDefinitionImport(from = "@vaadin/test-pkg/missing-connector", exports = "missingPkg")
    // A quote, which ended the string in the generated chunk
    @JsDefinitionImport(from = "./it's-connector.js", exports = "quoted")
    public interface ConnectorJs extends JsModuleInvokers {
        void initLazy(String id);
    }

    @JsDefinition
    @JsDefinitionImport(from = "./project.js", namespace = "project")
    public interface ProjectJs extends JsInvokers {
        @JsExpression("project.run(this)")
        void run();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./format.js", exports = "format")
    public interface FormatSnippetsJs extends JsSnippets {
        @JsExpression("return format($0);")
        JsFunction createFormatter(String pattern);
    }

    // Reached by no route, so no chunk registers its module
    @JsDefinition
    @JsDefinitionImport(from = "./unreached.js", exports = "unreached")
    public interface UnreachedJs extends JsInvokers {
        @JsExpression("unreached(this)")
        void run();
    }

    @Route("connector")
    public static class ConnectorView extends Component {
        ConnectorJs connector;
        ProjectJs project;
        FormatSnippetsJs format;
    }

    @JsDefinition
    @JsDefinitionImport(from = "./root-connector.js")
    public interface RootConnectorJs extends JsModuleInvokers {
        void initLazy(String id);
    }

    // Eager, as the root route is by default
    @Route("")
    public static class RootConnectorView extends Component {
        RootConnectorJs connector;
    }

    @Test
    void definitionImports_registeredByTheChunkOfTheRouteReachingIt()
            throws Exception {
        createExpectedLazyImports();
        for (String module : List.of("./connector.js", "./connector-helper.ts",
                "./project.js", "./format.js", "./it's-connector.js",
                "@vaadin/test-pkg/pkg-connector.ts", "./root-connector.js",
                "./unreached.js")) {
            createExpectedImport(frontendDirectory, nodeModulesPath, module);
        }
        Class<?>[] testClasses = { ConnectorJs.class, ProjectJs.class,
                FormatSnippetsJs.class, ConnectorView.class,
                RootConnectorJs.class, RootConnectorView.class, OtherView.class,
                UI.class };
        // As the jars hold them and the build copies them
        File jarResources = new File(
                new File(frontendDirectory, FrontendUtils.GENERATED),
                FrontendUtils.JAR_RESOURCES_FOLDER);
        ClassFinder classFinder = Mockito.spy(getClassFinder(testClasses));
        File copied = new File(jarResources, "jar-exact.js");
        Files.writeString(copied.toPath(), "");
        Mockito.doReturn(copied.toURI().toURL()).when(classFinder)
                .getResource("META-INF/resources/frontend/jar-exact.js");

        Options options = createOptions(classFinder);
        updater = new UpdateImports(options);
        updater.run();

        Map<File, List<String>> output = updater.getOutput();
        // What tells a hotswapped definition whose module is not registered
        // reads the files as they are written
        for (Map.Entry<File, List<String>> file : output.entrySet()) {
            Files.createDirectories(file.getKey().getParentFile().toPath());
            Files.write(file.getKey().toPath(), file.getValue());
        }
        assertEquals(List.of(UnreachedJs.class),
                TaskGenerateJsDefinitions.findUnregisteredImports(options,
                        List.of(ConnectorJs.class, ProjectJs.class,
                                RootConnectorJs.class, UnreachedJs.class)));
        // Without the chunks, only what the main imports register counts
        assertEquals(
                List.of(ConnectorJs.class, ProjectJs.class, UnreachedJs.class),
                TaskGenerateJsDefinitions.findUnregisteredImports(options,
                        List.of(ConnectorJs.class, ProjectJs.class,
                                RootConnectorJs.class, UnreachedJs.class),
                        false));
        List<String> connectorChunk = output.entrySet().stream()
                .filter(entry -> entry.getKey().getName().contains("chunk-"))
                .map(Map.Entry::getValue)
                .filter(lines -> lines.stream().anyMatch(
                        line -> line.contains("\"Frontend/connector.js\"")))
                .findAny().orElseThrow();
        // The imports of the definitions the route reaches, by definition
        // and then by module, also those of a definition that runs on an
        // element and those of snippets
        List<String> registrations = List.of("Frontend/connector-helper",
                "Frontend/connector.js", "Frontend/it's-connector.js",
                "Frontend/generated/jar-resources/jar-exact.js",
                "@vaadin/test-pkg/missing-connector",
                "@vaadin/test-pkg/pkg-connector", "Frontend/format.js",
                "Frontend/project.js");
        for (int i = 0; i < registrations.size(); i++) {
            // Written as the generated functions write the key they look up
            String path = "\"" + registrations.get(i) + "\"";
            assertOnce("import * as $jsDefinitionModule_" + i + " from " + path
                    + ";", connectorChunk);
            assertOnce(
                    "window.Vaadin.Flow.jsDefinitionModules[" + path
                            + "] = $jsDefinitionModule_" + i + ";",
                    connectorChunk);
        }
        List<String> mainLines = output
                .get(FrontendUtils.getFlowGeneratedImports(frontendDirectory));
        assertOnce(
                "import * as $jsDefinitionModule_0 from \"Frontend/root-connector.js\";",
                mainLines);
        assertOnce(
                "window.Vaadin.Flow.jsDefinitionModules[\"Frontend/root-connector.js\"] = $jsDefinitionModule_0;",
                mainLines);
        output.forEach((file, lines) -> {
            // Neither the main imports nor the chunk of the other route
            if (lines != connectorChunk) {
                assertFalse(lines.stream().anyMatch(
                        line -> line.contains("\"Frontend/connector.js\"")
                                || line.contains("\"Frontend/project.js\"")),
                        file.getName());
            }
            // Not in a chunk, since the root route is loaded eagerly
            if (lines != mainLines) {
                assertFalse(
                        lines.stream().anyMatch(
                                line -> line.contains("root-connector.js")),
                        file.getName());
            }
        });
    }

    // Added after the imports were written
    @JsModule("./lazy-component-jsmodule.js")
    @JsModule("./new-component.js")
    public static class NewJsModuleComponent extends Component {
    }

    @CssImport("./new-component.css")
    public static class NewCssImportComponent extends Component {
    }

    @JavaScript("./new-component-javascript.js")
    public static class NewJavaScriptComponent extends Component {
    }

    // Declares only what the imports already load, eagerly or in the chunk
    // of the lazy route
    @JsModule("./lazy-component-jsmodule.js")
    @JavaScript("./eager-component-javascript.js")
    @CssImport("./eager-component-cssimport.css")
    public static class ReusingComponent extends Component {
    }

    // Loaded by the page rather than bundled
    @JavaScript("context://runtime.js")
    @JavaScript(value = "./runtime-module.js", type = JavaScript.Type.MODULE)
    @JsModule("https://example.com/external.js")
    @JsModule("/root-relative.js")
    public static class RuntimeOnlyComponent extends Component {
    }

    // Not a component, so the scanner bundles even a runtime URL
    @JsModule("/root-relative.js")
    public static class NotAComponent {
    }

    // The first class to use a supertype whose module nothing loaded
    public static class InheritingComponent extends NewJsModuleComponent {
    }

    // Inherits only what the imports already load, beside a loaded module of
    // its own
    @JsModule("./eager-component-jsmodule-1.js")
    public static class ExtendingLazyComponent extends LazyComponent {
    }

    @JsModule("./new-mixin.js")
    public interface NewMixin {
    }

    // Inherits through an interface what the imports do not load
    public static class MixinComponent extends Component implements NewMixin {
    }

    // The app shell's CSS is written to a file of its own
    @LoadDependenciesOnStartup(EagerRoute.class)
    @CssImport("./app-shell.css")
    public static class CssAppShell implements AppShellConfigurator {
    }

    @Test
    void frontendImports_unregisteredOnlyWhenNoGeneratedImportLoadsThem()
            throws Exception {
        createExpectedLazyImports();
        createExpectedImport(frontendDirectory, nodeModulesPath,
                "./app-shell.css");
        Class<?>[] testClasses = { LazyRoute.class, EagerRoute.class,
                CssAppShell.class, UI.class };
        updater = new UpdateImports(options.withFrontendDependenciesScanner(
                getScanner(getClassFinder(testClasses))));
        updater.run();
        // Read from the files, as a running application has them
        for (Map.Entry<File, List<String>> file : updater.getOutput()
                .entrySet()) {
            Files.createDirectories(file.getKey().getParentFile().toPath());
            Files.write(file.getKey().toPath(), file.getValue());
        }

        List<Class<?>> classes = List.of(LazyComponent.class,
                EagerComponent.class, NewJsModuleComponent.class,
                NewCssImportComponent.class, NewJavaScriptComponent.class,
                ReusingComponent.class, RuntimeOnlyComponent.class,
                InheritingComponent.class, CssAppShell.class,
                NotAComponent.class, ExtendingLazyComponent.class,
                MixinComponent.class);
        assertEquals(
                List.of(NewJsModuleComponent.class, NewCssImportComponent.class,
                        NewJavaScriptComponent.class, InheritingComponent.class,
                        NotAComponent.class, MixinComponent.class),
                TaskUpdateImports.findUnregisteredImports(options, classes,
                        true));
        // A chunk is loaded only with its route, so what only the chunk of
        // the lazy route loads does not count without it
        assertEquals(
                List.of(LazyComponent.class, NewJsModuleComponent.class,
                        NewCssImportComponent.class,
                        NewJavaScriptComponent.class, ReusingComponent.class,
                        InheritingComponent.class, NotAComponent.class,
                        ExtendingLazyComponent.class, MixinComponent.class),
                TaskUpdateImports.findUnregisteredImports(options, classes,
                        false));
    }

    @Test
    void loginAndRootEagerByDefault() throws Exception {
        createExpectedLazyImports();

        Class<?>[] testClasses = { RootView.class, LoginView.class,
                OtherView.class, UI.class };

        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();

        List<File> lazyChunks = output.keySet().stream()
                .filter(file -> file.getName().contains("chunk-")).toList();

        assertEquals(1, lazyChunks.size());

        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        String mainImportContent = String.join("\n",
                output.get(flowGeneratedImports));

        assertEquals(1,
                CHUNK_PATTERN.matcher(mainImportContent).results().count());
    }

    @Test
    void onlyOneChunkForLazyViewsWithSameContent() throws Exception {
        createExpectedLazyImports();

        Class<?>[] testClasses = { OtherView.class, CloneView.class };

        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();

        List<File> lazyChunks = output.keySet().stream()
                .filter(file -> file.getName().contains("chunk-")).toList();

        // One chunk file is expected and two imports referring the same chunk
        assertEquals(1, lazyChunks.size());

        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        String mainImportContent = String.join("\n",
                output.get(flowGeneratedImports));

        assertEquals(2,
                CHUNK_PATTERN.matcher(mainImportContent).results().count());
    }

    // Test for https://github.com/vaadin/flow/issues/22656
    @Test
    void onlyOneChunkForLazyViewsWithSameContent_generatedWebComponentsImports()
            throws Exception {
        createExpectedLazyImports();

        Class<?>[] testClasses = { OtherView.class, CloneView.class };

        ClassFinder classFinder = getClassFinder(testClasses);
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        Map<File, List<String>> output = updater.getOutput();

        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);

        var ifList = output.get(flowGeneratedImports).stream()
                .filter(line -> line.trim().startsWith("if (key === '")
                        && line.trim().endsWith("') {"))
                .toList();
        var importChunkList = output.get(flowGeneratedImports).stream()
                .filter(line -> line.trim()
                        .startsWith("pending.push(import('./chunks/chunk-"))
                .toList();

        // verify that generated web components file contains expected imports
        String generatedWebComponentsImports = IOUtils
                .toString(FrontendUtils.getFlowGeneratedWebComponentsImports(
                        options.getFrontendDirectory()).toURI(), UTF_8);

        List<Matcher<String>> matchers = new ArrayList<>();
        for (String ifLine : ifList) {
            matchers.add(containsString(
                    ifLine + "\n" + importChunkList.get(ifList.indexOf(ifLine))
                            + "\n" + "  }"));
        }
        assertThat(generatedWebComponentsImports,
                allOf(matchers.toArray(Matcher[]::new)));
    }

    @Test
    void lazyChunksAreLoadedInRouteScanOrder() throws Exception {
        createExpectedLazyImports();

        List<Class<?>> routes = new ArrayList<>(
                List.of(OtherView.class, CloneView.class, OrderView1.class,
                        OrderView2.class, OrderView3.class, OrderView4.class,
                        OrderView5.class, OrderView6.class));
        assertEquals(chunkIds(routes), loadOnDemandKeys(routes));

        Collections.reverse(routes);
        assertEquals(chunkIds(routes), loadOnDemandKeys(routes));
    }

    private List<String> chunkIds(List<Class<?>> routes) {
        return routes.stream().map(Class::getName).map(BundleUtils::getChunkId)
                .toList();
    }

    private List<String> loadOnDemandKeys(List<Class<?>> routes)
            throws Exception {
        ClassFinder classFinder = getClassFinder(
                routes.toArray(Class<?>[]::new));
        updater = new UpdateImports(options
                .withFrontendDependenciesScanner(getScanner(classFinder)));
        updater.run();

        File flowGeneratedImports = FrontendUtils
                .getFlowGeneratedImports(frontendDirectory);
        return updater.getOutput().get(flowGeneratedImports).stream()
                .map(String::trim)
                .filter(line -> line.startsWith("if (key === '"))
                .map(line -> line.substring("if (key === '".length(),
                        line.indexOf("')")))
                .toList();
    }
}
