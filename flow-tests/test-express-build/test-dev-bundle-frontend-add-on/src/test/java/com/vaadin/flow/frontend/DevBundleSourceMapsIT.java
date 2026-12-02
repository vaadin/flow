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
package com.vaadin.flow.frontend;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import com.vaadin.flow.server.Constants;
import com.vaadin.flow.testutil.ChromeBrowserTest;
import com.vaadin.flow.testutil.SourceMapTestUtil;

/**
 * Verifies that the dev bundle can be mapped back to the original sources. This
 * module builds it with {@code build.sourcemap} enabled, see
 * {@code vite.config.ts}.
 */
public class DevBundleSourceMapsIT extends ChromeBrowserTest {

    private static final String LIT_VIEW_SOURCE = "src/main/frontend/views/lit-view.ts";
    private static final String USAGE_STATISTICS_SOURCE = "src/main/frontend/vaadin-usage-statistics-stub.js";

    /**
     * A dev mode comment in a built chunk.
     */
    private static final Pattern DEV_MODE_COMMENT = Pattern.compile(
            "/\\*[*!]\\s+vaadin-dev-mode:start[\\s\\S]*?vaadin-dev-mode:end\\s+\\*\\*/");

    /**
     * The call that the usage statistics stub has in its dev mode comment.
     */
    private static final Pattern USAGE_STATISTICS_CALL = Pattern.compile(
            "console\\.log\\([\"']vaadin-usage-statistics-stub[\"']\\)");

    @Before
    public void init() {
        // Opening a view makes the application build the dev bundle
        open();
        $("lit-view").waitForFirst();
    }

    @Override
    protected String getTestPath() {
        return "/view/com.vaadin.flow.frontend.LitView";
    }

    /**
     * A build plugin that returns the code of a module without a sourcemap
     * makes the bundler leave that module out of the sourcemap of the chunk it
     * ends up in. A plugin that sees every module then leaves the emitted .map
     * files without any of the original sources.
     */
    @Test
    public void devBundleSourceMapsPointToOriginalSources() throws IOException {
        List<File> sourceMaps = getBundleFiles(".js.map");
        Assert.assertFalse(
                "The dev bundle should have been built with sourcemaps "
                        + "enabled, see vite.config.ts",
                sourceMaps.isEmpty());

        List<String> sources = new ArrayList<>();
        for (File sourceMap : sourceMaps) {
            sources.addAll(SourceMapTestUtil.assertSourceMapUsable(
                    sourceMap.getName(), read(sourceMap)));
        }

        assertHasSource(sources, LIT_VIEW_SOURCE);
        assertHasSource(sources, USAGE_STATISTICS_SOURCE);
    }

    /**
     * Taking the usage statistics code out of its dev mode comment is the one
     * thing the plugin does to the code. Left in the comment, the code would be
     * run with {@code new Function}, which a strict Content Security Policy
     * blocks.
     */
    @Test
    public void usageStatisticsCodeIsUncommentedInTheBundle()
            throws IOException {
        int uncommented = 0;
        for (File chunk : getBundleFiles(".js")) {
            String codeOutsideComments = DEV_MODE_COMMENT.matcher(read(chunk))
                    .replaceAll("");
            if (USAGE_STATISTICS_CALL.matcher(codeOutsideComments).find()) {
                uncommented++;
            }
        }
        Assert.assertNotEquals(
                "No chunk of the dev bundle has the usage statistics code "
                        + "outside a dev mode comment",
                0, uncommented);
    }

    private void assertHasSource(List<String> sources, String source) {
        Assert.assertTrue(
                "A sourcemap of the dev bundle should refer to " + source
                        + ", only found " + sources,
                sources.stream().anyMatch(name -> name.endsWith(source)));
    }

    /**
     * Returns the files of the built dev bundle whose name ends with the given
     * suffix.
     */
    private List<File> getBundleFiles(String suffix) {
        File buildFolder = new File(
                new File(System.getProperty("user.dir", "."),
                        "target/" + Constants.DEV_BUNDLE_LOCATION),
                "webapp/VAADIN/build");
        Assert.assertTrue("The dev bundle should have been built into "
                + buildFolder.getPath(), buildFolder.isDirectory());
        return List.of(
                buildFolder.listFiles((dir, name) -> name.endsWith(suffix)));
    }

    private String read(File file) throws IOException {
        return FileUtils.readFileToString(file, StandardCharsets.UTF_8);
    }

}
