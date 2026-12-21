/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.polymer2lit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ServerConverterTest {
    @Rule
    public final TemporaryFolder tmpDir = new TemporaryFolder();

    private ServerConverter serverConverter;

    @Before
    public void init() throws IOException {
        serverConverter = new ServerConverter();
    }

    @Test
    public void noModel() throws IOException {
        convertFile_outputFileMatchesExpectedOne("NoModel.java");
    }

    @Test
    public void basicGettersSetters() throws IOException {
        convertFile_outputFileMatchesExpectedOne("BasicGettersSetters.java");
    }

    private void convertFile_outputFileMatchesExpectedOne(String fileName)
            throws IOException {
        InputStream inputFileStream = getClass().getClassLoader()
                .getResourceAsStream("server/in/" + fileName);
        InputStream expectedFileStream = getClass().getClassLoader()
                .getResourceAsStream("server/expected/" + fileName);

        Path tmpInputFilePath = tmpDir.newFile().toPath();
        Files.copy(inputFileStream, tmpInputFilePath,
                StandardCopyOption.REPLACE_EXISTING);

        serverConverter.convertFile(tmpInputFilePath);

        String expectedContent = new String(expectedFileStream.readAllBytes(),
                StandardCharsets.UTF_8);
        String actualContent = Files.readString(tmpInputFilePath,
                StandardCharsets.UTF_8);

        // TIP: Uncomment if you would like to update snapshots.
        // @formatter:off
        // Files.writeString(
        //         Path.of("src/test/resources/server/expected/" + fileName),
        //         actualContent, StandardCharsets.UTF_8);
        // @formatter:on

        Assert.assertEquals(
                "The output " + fileName
                        + " file does not match the expected one.",
                expectedContent, actualContent);
    }
}
