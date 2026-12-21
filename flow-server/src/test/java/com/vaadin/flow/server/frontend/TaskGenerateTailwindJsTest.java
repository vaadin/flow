/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.frontend;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

import com.vaadin.flow.di.Lookup;

import static com.vaadin.flow.server.frontend.FrontendUtils.TAILWIND_JS;

public class TaskGenerateTailwindJsTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private File npmFolder;
    private File frontendGeneratedFolder;
    private TaskGenerateTailwindJs taskGenerateTailwindJs;

    @Before
    public void setUp() throws IOException {
        npmFolder = temporaryFolder.newFolder();
        frontendGeneratedFolder = new File(npmFolder, "src/frontend-generated");
        frontendGeneratedFolder.mkdirs();
        Options options = new Options(Mockito.mock(Lookup.class), npmFolder)
                .withFrontendGeneratedFolder(frontendGeneratedFolder);
        taskGenerateTailwindJs = new TaskGenerateTailwindJs(options);
    }

    @Test
    public void should_haveCorrectFileContent() throws Exception {
        verifyTailwindJs(taskGenerateTailwindJs.getFileContent());
    }

    @Test
    public void should_generateTailwindCss() throws Exception {
        File tailwindjs = new File(frontendGeneratedFolder, TAILWIND_JS);
        taskGenerateTailwindJs.execute();
        Assert.assertEquals("Should have correct tailwind.js file path",
                tailwindjs, taskGenerateTailwindJs.getGeneratedFile());
        verifyTailwindJs(getTailwindCssFileContent());
        Assert.assertTrue(
                "Should generate tailwind.js in the frontend generated folder",
                taskGenerateTailwindJs.shouldGenerate());
    }

    @Test
    public void should_updateExistingTailwindCss() throws Exception {
        File tailwindcss = new File(frontendGeneratedFolder, TAILWIND_JS);
        Files.writeString(tailwindcss.toPath(), "OLD CONTENT");
        taskGenerateTailwindJs.execute();
        Assert.assertTrue(
                "Should generate tailwind.css in the frontend generated folder",
                taskGenerateTailwindJs.shouldGenerate());
        var tailwindCssContent = getTailwindCssFileContent();
        Assert.assertEquals("Should update content in tailwind.css",
                taskGenerateTailwindJs.getFileContent(), tailwindCssContent);
    }

    private void verifyTailwindJs(String tailwindJsContent) {
        Assert.assertTrue("Should have tailwind.css import",
                tailwindJsContent.contains(
                        "import tailwindCss from './tailwind.css?inline';"
                                + System.lineSeparator()));
        Assert.assertTrue("Should define applyTailwindCss function",
                tailwindJsContent.contains("function applyTailwindCss(css)"));
        Assert.assertTrue("Should apply Tailwind CSS",
                tailwindJsContent.contains("applyTailwindCss(tailwindCss);"
                        + System.lineSeparator()));
        Assert.assertTrue("Should inject as global CSS",
                tailwindJsContent.contains(
                        "injectGlobalCss(css.toString(), 'CSSImport end', document);"
                                + System.lineSeparator()));
        Assert.assertTrue("Should support hot module reload", tailwindJsContent
                .contains("import.meta.hot.accept('./tailwind.css?inline',"));
    }

    private String getTailwindCssFileContent() throws IOException {
        return Files
                .readString(taskGenerateTailwindJs.getGeneratedFile().toPath());
    }
}
