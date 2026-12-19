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

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.PwaConfiguration;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependenciesScanner;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TaskGeneratePWAIconsTest {

    @TempDir
    File temporaryFolder;
    private final TestPwaConfiguration pwaConfiguration = new TestPwaConfiguration();
    private TaskGeneratePWAIcons task;
    private Path resourcesDirectory;
    private Path iconsOutDirectory;

    @BeforeEach
    void setUp() throws Exception {
        // creating non-existing folder to make sure the execute() creates
        // the folder if missing
        File projectDirectory = new File(temporaryFolder, "my-project");
        projectDirectory.mkdirs();
        resourcesDirectory = new File(temporaryFolder, "my-project/out/classes")
                .toPath();
        Files.createDirectories(resourcesDirectory);
        Path resourceOutDirectory = projectDirectory.toPath()
                .resolve(Path.of("out", "VAADIN"));
        Path wabappResourceOutDirectory = resourceOutDirectory
                .resolve("wabapp");
        iconsOutDirectory = wabappResourceOutDirectory
                .resolve(Constants.VAADIN_PWA_ICONS);

        FrontendDependenciesScanner scanner = mock(
                FrontendDependenciesScanner.class);
        when(scanner.getPwaConfiguration()).then(i -> pwaConfiguration);

        URLClassLoader classFinderClassLoader = new URLClassLoader(
                new URL[] { resourcesDirectory.toUri().toURL() }, null);
        ClassFinder classFinder = new ClassFinder.DefaultClassFinder(
                classFinderClassLoader);
        Options options = new Options(mock(Lookup.class), classFinder,
                projectDirectory)
                .withBuildResultFolders(wabappResourceOutDirectory.toFile(),
                        resourceOutDirectory.toFile());
        task = new TaskGeneratePWAIcons(options, pwaConfiguration);
    }

    @Test
    void execute_PWA_disabled_iconsNotGenerated()
            throws ExecutionFailedException {
        pwaConfiguration.enabled = false;
        task.execute();
        assertFalse(Files.exists(iconsOutDirectory),
                "PWA icons should not have been generated");
    }

    @Test
    void execute_PWA_iconInClassPath_generateIcons()
            throws ExecutionFailedException, IOException {
        createBaseIcon(resourcesDirectory);
        task.execute();
        assertIconsGenerated();
    }

    @Test
    void execute_PWA_iconInMetaInfResourcesFolder_generateIcons()
            throws ExecutionFailedException, IOException {
        createBaseIcon(
                resourcesDirectory.resolve(Path.of("META-INF", "resources")));
        task.execute();
        assertIconsGenerated();
    }

    @ParameterizedTest
    @CsvSource({ "custom/icons/logo.png, false", "icons/icon.png, true" })
    void execute_PWA_baseIconNotFound_generateIconsFromDefaultLogoAndLogLocations(
            String iconPath, boolean defaultIconPath)
            throws ExecutionFailedException, IOException {
        pwaConfiguration.iconPath = iconPath;
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(TaskGeneratePWAIcons.class))
                    .thenReturn(logger);
            task.execute();
        }
        assertIconsGenerated();
        List<String> locations = List.of(iconPath,
                "META-INF/resources/" + iconPath);
        // Most applications using the default icon path have no icon of
        // their own, so only a missing custom icon is a warning
        if (defaultIconPath) {
            verify(logger).info(anyString(), eq(iconPath), eq(locations));
            verify(logger, never()).warn(anyString(), any(), any());
        } else {
            verify(logger).warn(anyString(), eq(iconPath), eq(locations));
        }
    }

    @Test
    void execute_PWA_invalidBaseIconNotFound_throws() throws IOException {
        createBaseIcon(
                resourcesDirectory.resolve(Path.of("META-INF", "resources")),
                new ByteArrayInputStream("NOT AN IMAGE".getBytes()));
        ExecutionFailedException exception = assertThrows(
                ExecutionFailedException.class, task::execute);
        assertTrue(exception.getMessage().contains("Cannot load PWA icon"));
        assertFalse(Files.exists(iconsOutDirectory),
                "PWA icons should not have been generated");
    }

    private void createBaseIcon(Path resourcesFolder) throws IOException {
        createBaseIcon(resourcesFolder, getClass()
                .getResourceAsStream("/META-INF/resources/icons/icon.png"));
    }

    private void createBaseIcon(Path resourcesFolder, InputStream data)
            throws IOException {
        Path baseIcon = resourcesFolder.resolve(resourcesFolder)
                .resolve(pwaConfiguration.getIconPath().replace('/',
                        File.separatorChar));
        Files.createDirectories(baseIcon.getParent());
        Files.copy(data, baseIcon);
    }

    private void assertIconsGenerated() throws IOException {
        String iconPath = pwaConfiguration.getIconPath();
        Path generatedIconsPath = iconsOutDirectory
                .resolve(iconPath.replace('/', File.separatorChar)).getParent();
        assertTrue(Files.exists(generatedIconsPath),
                "PWA icons folder should have been generated");
        String iconName = iconPath.substring(iconPath.lastIndexOf("/") + 1,
                iconPath.lastIndexOf("."));
        String iconExt = iconPath.substring(iconPath.lastIndexOf(".") + 1);
        Predicate<String> iconNamePattern = Pattern
                .compile(iconName + "-\\d+x\\d+\\." + iconExt).asPredicate();
        List<String> generatedIcons = Files.list(generatedIconsPath)
                .map(p -> p.getFileName().toString()).toList();
        assertFalse(generatedIcons.isEmpty(),
                "Expected PWA icons to be generated");
        List<String> invalidIcons = generatedIcons.stream()
                .filter(iconNamePattern.negate()).toList();
        assertTrue(invalidIcons.isEmpty(),
                "Generated icons have invalid names: " + invalidIcons);

    }

    private static class TestPwaConfiguration extends PwaConfiguration {
        private Boolean enabled;
        private String iconPath;

        public TestPwaConfiguration() {
            super(true, DEFAULT_NAME, "Flow PWA", "", DEFAULT_BACKGROUND_COLOR,
                    DEFAULT_THEME_COLOR, "custom/icons/logo.png", DEFAULT_PATH,
                    DEFAULT_OFFLINE_PATH, DEFAULT_DISPLAY, DEFAULT_START_URL,
                    new String[] {}, false);
        }

        @Override
        public boolean isEnabled() {
            return enabled != null ? enabled : super.isEnabled();
        }

        @Override
        public String getIconPath() {
            return iconPath != null ? iconPath : super.getIconPath();
        }

    }
}
