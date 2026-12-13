/*
 * Copyright (C) 2000-2024 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.frontend;

import java.io.File;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

import com.vaadin.experimental.FeatureFlags;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.FrontendDependencies;

import elemental.json.Json;
import elemental.json.JsonArray;
import elemental.json.JsonObject;
import static com.vaadin.flow.server.Constants.TARGET;
import static com.vaadin.flow.server.frontend.NodeUpdater.DEV_DEPENDENCIES;
import static com.vaadin.flow.server.frontend.WebpackPluginsUtil.PLUGIN_TARGET;
import static java.nio.charset.StandardCharsets.UTF_8;

public class TaskInstallWebpackPluginsTest {

    public static final String BUILD_DIRECTORY = TARGET;
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private File rootFolder;

    private TaskInstallWebpackPlugins task;

    @Before
    public void init() throws IOException {
        rootFolder = temporaryFolder.newFolder();
        task = new TaskInstallWebpackPlugins(
                new File(rootFolder, BUILD_DIRECTORY));
    }

    @Test
    public void getPluginsReturnsExpectedList() {
        String[] expectedPlugins = new String[] { "application-theme-plugin",
                "theme-loader", "theme-live-reload-plugin",
                "build-status-plugin", "rollup-plugin-postcss-lit-custom" };
        final List<String> plugins = WebpackPluginsUtil.getPlugins();
        Assert.assertEquals(
                "Unexpected amount of plugins in 'webpack-plugins.json'",
                expectedPlugins.length, plugins.size());

        for (String plugin : expectedPlugins) {
            Assert.assertTrue(
                    "'webpack-plugins.json' didn't contain '" + plugin + "'",
                    plugins.contains(plugin));
        }
    }

    @Test
    public void webpackPluginsAreCopied() throws IOException {
        task.execute();

        assertPlugins();
    }

    @Test
    public void pluginFilesUpToDate_filesNotRewritten() throws IOException {
        task.execute();
        File pluginFolder = getPluginFolder("theme-loader");
        File scriptFile = new File(pluginFolder, "theme-loader-utils.js");
        File packageJson = new File(pluginFolder, "package.json");
        long lastModified = 1000L;
        Assert.assertTrue(scriptFile.setLastModified(lastModified));
        Assert.assertTrue(packageJson.setLastModified(lastModified));

        task.execute();

        Assert.assertEquals(
                "Unchanged plugin file should not be written, as Vite restarts when it changes",
                lastModified, scriptFile.lastModified());
        Assert.assertEquals(
                "Unchanged plugin package.json should not be written",
                lastModified, packageJson.lastModified());
    }

    @Test
    public void pluginsDefineAllScriptFiles() throws IOException {
        for (String plugin : WebpackPluginsUtil.getPlugins()) {
            verifyPluginScriptFilesAreDefined(plugin);
        }
    }

    @Test
    public void pluginsNotAddedToPackageJson() throws IOException {
        ClassFinder finder = Mockito.mock(ClassFinder.class);
        NodeUpdater nodeUpdater = new NodeUpdater(finder,
                Mockito.mock(FrontendDependencies.class), rootFolder,
                new File(""), BUILD_DIRECTORY,
                Mockito.mock(FeatureFlags.class)) {

            @Override
            public void execute() {
            }
        };

        task.execute();

        final JsonObject packageJson = nodeUpdater.getPackageJson();

        final JsonObject devDependencies = packageJson
                .getObject(DEV_DEPENDENCIES);
        for (String plugin : WebpackPluginsUtil.getPlugins()) {
            Assert.assertFalse("Plugin " + plugin + " added to packageJson",
                    devDependencies.hasKey("@vaadin/" + plugin));
        }
    }

    private void assertPlugins() throws IOException {
        Assert.assertTrue("No @vaadin folder created",
                Paths.get(rootFolder.toString(), BUILD_DIRECTORY, PLUGIN_TARGET)
                        .toFile().exists());
        for (String plugin : WebpackPluginsUtil.getPlugins()) {
            assertPlugin(plugin);
        }
    }

    private void assertPlugin(String plugin) throws IOException {
        final File pluginFolder = getPluginFolder(plugin);

        final JsonArray files = getPluginFiles(pluginFolder);
        for (int i = 0; i < files.length(); i++) {
            Assert.assertTrue(
                    "Missing plugin file " + files.getString(i) + " for "
                            + plugin,
                    new File(pluginFolder, files.getString(i)).exists());
        }
    }

    private void verifyPluginScriptFilesAreDefined(String plugin)
            throws IOException {
        final File pluginFolder = new File(this.getClass().getClassLoader()
                .getResource(PLUGIN_TARGET + "/" + plugin).getFile());

        final JsonArray files = getPluginFiles(pluginFolder);
        List<String> fileNames = new ArrayList<>(files.length());
        for (int i = 0; i < files.length(); i++) {
            Assert.assertTrue(
                    "Missing plugin file " + files.getString(i) + " for "
                            + plugin,
                    new File(pluginFolder, files.getString(i)).exists());
            fileNames.add(files.getString(i));
        }
        final List<String> pluginFiles = Arrays
                .stream(pluginFolder.listFiles((dir, name) -> FilenameUtils
                        .getExtension(name).equals("js")))
                .map(file -> file.getName()).collect(Collectors.toList());
        for (String fileName : pluginFiles) {
            Assert.assertTrue(String.format(
                    "Plugin '%s' doesn't define script file '%s' in package.json files",
                    plugin, fileName), fileNames.contains(fileName));
        }
    }

    /**
     * Get the expected plugin files from package.json
     *
     * @param pluginFolder
     * @return
     * @throws IOException
     */
    private JsonArray getPluginFiles(File pluginFolder) throws IOException {
        final JsonObject packageJson = Json.parse(FileUtils.readFileToString(
                new File(pluginFolder, "package.json"), UTF_8));
        return packageJson.getArray("files");
    }

    private File getPluginFolder(String plugin) {
        final String pluginString = Paths
                .get(BUILD_DIRECTORY, PLUGIN_TARGET, plugin).toString();
        final File pluginFolder = new File(rootFolder, pluginString);

        Assert.assertTrue("Missing plugin folder for " + plugin,
                pluginFolder.exists());
        Assert.assertTrue("Missing package.json for " + plugin,
                new File(pluginFolder, "package.json").exists());
        return pluginFolder;
    }

}
