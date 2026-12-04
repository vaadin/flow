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
import java.net.URL;
import java.nio.file.Files;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FrontendModuleResolverTest {

    @TempDir
    File frontendFolder;

    private ClassFinder classFinder;

    @BeforeEach
    void setUp() throws IOException {
        classFinder = mock(ClassFinder.class);
        URL somewhere = FrontendModuleResolverTest.class
                .getResource("FrontendModuleResolverTest.class");
        when(classFinder.getResource(
                Constants.RESOURCES_FRONTEND_DEFAULT + "/addon.js"))
                .thenReturn(somewhere);
        when(classFinder
                .getResource(Constants.COMPATIBILITY_RESOURCES_FRONTEND_DEFAULT
                        + "/legacy/index.mjs"))
                .thenReturn(somewhere);
        Files.writeString(new File(frontendFolder, "probe.ts").toPath(), "");
        Files.writeString(new File(frontendFolder, "styles.css").toPath(), "");
        new File(frontendFolder, "folder").mkdirs();
        Files.writeString(new File(frontendFolder, "folder/index.js").toPath(),
                "");
    }

    @ParameterizedTest
    @ValueSource(strings = { "./probe", "./probe.ts", "./styles.css?inline",
            "./folder", "./folder/", "./addon.js", "./legacy/index.mjs",
            "#internal", "declared", "declared/sub/path.js", "@scope/declared",
            "@scope/declared/sub", "Frontend/missing.js",
            "@vaadin/flow-frontend/missing.js", "../outside.js", "styles.css" })
    void foundOrNotToBeTold_resolvesAndNamesNoPackage(String module) {
        FrontendModuleResolver resolver = createResolver(
                Set.of("declared", "@scope/declared"));

        assertNull(resolver.findUnresolvableReason(module), module);
        assertNull(resolver.findUndeclaredPackage(module), module);
    }

    @ParameterizedTest
    @ValueSource(strings = { "./missing.js", "./probe.js", "./folder/other",
            "./styles.css.map?inline",
            // Imported from where the build copies jar files only as named
            "./addon", "./legacy" })
    void fileNotFound_saysWhereItWasLookedFor(String module) {
        String reason = createResolver(Set.of()).findUnresolvableReason(module);

        assertNotNull(reason, module);
        assertTrue(reason.contains(frontendFolder.getPath()), reason);
        assertTrue(reason.contains(Constants.RESOURCES_FRONTEND_DEFAULT),
                reason);
    }

    @ParameterizedTest
    @CsvSource({ "undeclared, undeclared", "undeclared/sub, undeclared",
            "@scope/undeclared/sub, @scope/undeclared",
            "@scope/declared-not, @scope/declared-not" })
    void packageNotDeclared_resolvesButNamesThePackage(String module,
            String packageName) {
        FrontendModuleResolver resolver = createResolver(
                Set.of("declared", "@scope/declared"));

        // It may be installed with another package or be a Vite alias
        assertNull(resolver.findUnresolvableReason(module), module);
        assertEquals(packageName, resolver.findUndeclaredPackage(module));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = { "@scope/pkg/connector, true",
            "@scope/pkg/connector?inline, true", "@scope/pkg/parts/grid, true",
            // An exact key or a longer pattern hides what a pattern exports
            "@scope/pkg/hidden, false", "@scope/pkg/parts/internal/x, false",
            "@scope/pkg/feature/x.js, true", "@scope/pkg/feature/x, false",
            "@scope/pkg/feature.js, true", "@scope/pkg/other, true",
            // Only the package itself, or a file the package holds
            "@scope/pkg, none", "conditions/connector, false",
            "stringexports/index.js, false", "noexports/connector, none",
            "absent/connector, none", "./connector.js, none" })
    void findSubpathExport_resolvesAsTheBundlerDoes(String path,
            Boolean exported) throws IOException {
        File nodeModules = new File(frontendFolder, "node_modules");
        writePackageJson(nodeModules, "@scope/pkg", "{\"exports\": {"
                + "\".\": \"./index.js\","
                + " \"./connector\": {\"import\": \"./dist/connector.js\"},"
                + " \"./*\": \"./src/*.js\", \"./hidden\": null,"
                + " \"./parts/*\": \"./dist/parts/*.js\","
                + " \"./parts/internal/*\": null,"
                + " \"./feature/*.js\": \"./dist/feature/*.js\","
                + " \"./feature/*\": null}}");
        writePackageJson(nodeModules, "conditions",
                "{\"exports\": {\"import\": \"./index.js\"}}");
        writePackageJson(nodeModules, "stringexports",
                "{\"exports\": \"./index.js\"}");
        writePackageJson(nodeModules, "noexports", "{\"main\": \"index.js\"}");

        assertEquals(exported,
                FrontendModuleResolver.findSubpathExport(nodeModules, path));
    }

    private static void writePackageJson(File nodeModules, String name,
            String content) throws IOException {
        File folder = new File(nodeModules, name);
        folder.mkdirs();
        Files.writeString(new File(folder, "package.json").toPath(), content);
    }

    @Test
    void packagesNotKnown_noPackageIsUndeclared() {
        assertNull(createResolver(null).findUndeclaredPackage("undeclared"));
    }

    private FrontendModuleResolver createResolver(Set<String> packages) {
        Options options = new Options(mock(Lookup.class), classFinder, null)
                .withFrontendDirectory(frontendFolder);
        return new FrontendModuleResolver(options,
                LoggerFactory.getLogger(FrontendModuleResolverTest.class),
                () -> packages);
    }
}
