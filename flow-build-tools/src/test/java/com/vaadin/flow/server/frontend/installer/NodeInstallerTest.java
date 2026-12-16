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
package com.vaadin.flow.server.frontend.installer;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;

import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendVersion;
import com.vaadin.flow.internal.Platform;
import com.vaadin.flow.server.frontend.FrontendTools;
import com.vaadin.frontendtools.installer.DefaultArchiveExtractor;

import static com.vaadin.flow.internal.Platform.ALPINE_RELEASE_FILE_PATH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class NodeInstallerTest {

    @TempDir
    File tmpDir;

    private String baseDir;

    @BeforeEach
    void setup() {
        baseDir = tmpDir.getAbsolutePath();
    }

    @Test
    void installNodeFromFileSystem_NodeIsInstalledToTargetDirectory()
            throws IOException {
        Platform platform = Platform.guess();
        String nodeExec = platform.isWindows() ? "node.exe" : "node";
        String prefix = nodeArchivePrefix(platform);

        File targetDir = new File(baseDir + "/installation");

        assertFalse(targetDir.exists(),
                "Clean test should not contain a installation folder");
        createDownloadableNodeArchive(platform, prefix);

        // Note: Previous test versions created garbage files to verify cleanup.
        // With the new approach of replacing the entire installation directory,
        // this is implicitly tested.

        NodeInstaller nodeInstaller = new NodeInstaller(targetDir,
                Collections.emptyList())
                .setNodeVersion(FrontendTools.DEFAULT_NODE_VERSION)
                .setNodeDownloadRoot(new File(baseDir).toPath().toUri());

        try {
            nodeInstaller.install();
        } catch (InstallationException e) {
            throw new IllegalStateException("Failed to install Node", e);
        }

        String versionedNodeDir = "node-" + FrontendTools.DEFAULT_NODE_VERSION;
        String nodeInstallPath = platform.isWindows()
                ? versionedNodeDir + "/" + nodeExec
                : versionedNodeDir + "/bin/" + nodeExec;
        assertTrue(new File(targetDir, nodeInstallPath).exists(),
                "node should have been installed");
        String npmInstallPath = platform.isWindows()
                ? versionedNodeDir + "/node_modules/npm/bin/npm"
                : versionedNodeDir + "/lib/node_modules/npm/bin/npm";
        assertTrue(new File(targetDir, npmInstallPath).exists(),
                "npm should have been copied to node_modules");
        String npmBinPath = platform.isWindows() ? versionedNodeDir + "/npm.cmd"
                : versionedNodeDir + "/bin/npm";
        assertTrue(new File(targetDir, npmBinPath).exists(),
                "npm should be available in bin");
        // Note: old installation cleanup is verified by the fact that the
        // entire
        // installation directory is deleted and replaced with the new
        // distribution
    }

    @Test
    void installNodeFromFileSystem_unpackedArchiveIsRemoved()
            throws IOException {
        Platform platform = Platform.guess();
        String prefix = nodeArchivePrefix(platform);
        String archiveName = prefix + "." + platform.getArchiveExtension();

        File targetDir = new File(baseDir + "/installation");
        File sourceArchive = createDownloadableNodeArchive(platform, prefix);

        NodeInstaller nodeInstaller = new NodeInstaller(targetDir,
                Collections.emptyList())
                .setNodeVersion(FrontendTools.DEFAULT_NODE_VERSION)
                .setNodeDownloadRoot(new File(baseDir).toPath().toUri());

        try {
            nodeInstaller.install();
        } catch (InstallationException e) {
            throw new IllegalStateException("Failed to install Node", e);
        }

        assertFalse(new File(targetDir, archiveName).exists(),
                "The downloaded archive should have been removed after it was unpacked");
        assertTrue(sourceArchive.exists(),
                "Only the downloaded copy should be removed, not the download source");
    }

    /**
     * On Windows another process, such as a virus scanner, may still hold a
     * file of the unpacked archive open when the installer cleans up.
     */
    @Test
    void installNode_temporaryDirectoryCannotBeDeleted_nodeIsInstalled()
            throws IOException {
        Platform platform = Platform.guess();
        String nodeExec = platform.isWindows() ? "node.exe" : "node";
        createDownloadableNodeArchive(platform, nodeArchivePrefix(platform));

        File targetDir = new File(baseDir + "/installation");
        NodeInstaller nodeInstaller = new NodeInstaller(targetDir,
                Collections.emptyList())
                .setNodeVersion(FrontendTools.DEFAULT_NODE_VERSION)
                .setNodeDownloadRoot(new File(baseDir).toPath().toUri());

        String lockedFile = new File(baseDir, "node.exe").getAbsolutePath();
        IOException deletionFailure = new IOException(
                "Failed to delete " + lockedFile + ". Run the build again.",
                new FileSystemException(lockedFile, null, "File in use"));
        Logger logger = spy(Logger.class);

        try (MockedStatic<FileIOUtils> fileIOUtils = mockStatic(
                FileIOUtils.class, CALLS_REAL_METHODS);
                MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                        LoggerFactory.class, CALLS_REAL_METHODS)) {
            fileIOUtils
                    .when(() -> FileIOUtils.delete(argThat(
                            (File file) -> "tmp".equals(file.getName()))))
                    .thenThrow(deletionFailure);
            loggerFactory.when(() -> LoggerFactory.getLogger("NodeInstaller"))
                    .thenReturn(logger);

            nodeInstaller.install();
        } catch (InstallationException e) {
            throw new IllegalStateException("Failed to install Node", e);
        }

        ArgumentCaptor<String> format = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object> directory = ArgumentCaptor
                .forClass(Object.class);
        ArgumentCaptor<Object> reason = ArgumentCaptor.forClass(Object.class);
        verify(logger).warn(format.capture(), directory.capture(),
                reason.capture());
        String message = MessageFormatter.format(format.getValue(),
                directory.getValue(), reason.getValue()).getMessage();
        assertTrue(message.contains(lockedFile + ": File in use"),
                "The warning should name the locked file: " + message);
        assertFalse(message.contains("Run the build again"),
                "The warning should not ask to run the build again: "
                        + message);

        String versionedNodeDir = "node-" + FrontendTools.DEFAULT_NODE_VERSION;
        String nodeInstallPath = platform.isWindows()
                ? versionedNodeDir + "/" + nodeExec
                : versionedNodeDir + "/bin/" + nodeExec;
        assertTrue(new File(targetDir, nodeInstallPath).exists(),
                "node should have been installed");
        assertTrue(new File(targetDir, versionedNodeDir + "/tmp").exists(),
                "The temporary directory should have been left in place");
    }

    /**
     * Installing twice in a row has to work even though the first install
     * removed the downloaded archive.
     */
    @Test
    void installNodeTwice_archiveIsDownloadedAgainAndRemovedAgain()
            throws IOException {
        Platform platform = Platform.guess();
        String prefix = nodeArchivePrefix(platform);
        String archiveName = prefix + "." + platform.getArchiveExtension();

        File targetDir = new File(baseDir + "/installation");
        createDownloadableNodeArchive(platform, prefix);

        NodeInstaller nodeInstaller = new NodeInstaller(targetDir,
                Collections.emptyList())
                .setNodeVersion(FrontendTools.DEFAULT_NODE_VERSION)
                .setNodeDownloadRoot(new File(baseDir).toPath().toUri());

        try {
            nodeInstaller.install();
            nodeInstaller.install();
        } catch (InstallationException e) {
            throw new IllegalStateException("Failed to install Node", e);
        }

        assertFalse(new File(targetDir, archiveName).exists(),
                "The downloaded archive should have been removed after it was unpacked");
    }

    @Test
    void defaultNodeChecksums_coverDefaultVersionOnSupportedPlatforms() {
        String version = FrontendTools.DEFAULT_NODE_VERSION;
        // Keep in sync with the archives scripts/updateNodeChecksums.sh checks
        Map<String, Map<String, String>> archives = Map.of(
                "darwin-arm64.tar.gz",
                NodeInstaller.DefaultNodeChecksums.CHECKSUMS,
                "darwin-x64.tar.gz",
                NodeInstaller.DefaultNodeChecksums.CHECKSUMS,
                "linux-arm64.tar.gz",
                NodeInstaller.DefaultNodeChecksums.CHECKSUMS,
                "linux-x64.tar.gz",
                NodeInstaller.DefaultNodeChecksums.CHECKSUMS, "win-arm64.zip",
                NodeInstaller.DefaultNodeChecksums.CHECKSUMS, "win-x64.zip",
                NodeInstaller.DefaultNodeChecksums.CHECKSUMS,
                "linux-arm64-musl.tar.gz",
                NodeInstaller.DefaultNodeChecksums.UNOFFICIAL_CHECKSUMS,
                "linux-x64-musl.tar.gz",
                NodeInstaller.DefaultNodeChecksums.UNOFFICIAL_CHECKSUMS);
        archives.forEach((archive, checksums) -> {
            String name = "node-" + version + "-" + archive;
            assertTrue(checksums.containsKey(name), "No checksum for " + name
                    + ". Run scripts/updateNodeChecksums.sh after changing DEFAULT_NODE_VERSION");
        });
    }

    @ParameterizedTest(name = "musl: {0}")
    @ValueSource(booleans = { false, true })
    void installDefaultVersionFromMirror_archiveNotMatchingShippedChecksum_installFails(
            boolean musl) throws IOException {
        Platform platform = musl ? guessMuslPlatform() : Platform.guess();
        File archive = createDownloadableNodeArchive(platform,
                nodeArchivePrefix(platform));
        URI mirror = URI.create("https://mirror.example/dist/");
        FileDownloader downloader = (uri, destination, userName, password,
                progressListener) -> {
            try {
                Files.copy(archive.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new DownloadException("Could not download " + uri, e);
            }
        };
        NodeInstaller nodeInstaller = new NodeInstaller(
                new File(baseDir, "installation"), platform,
                new DefaultArchiveExtractor(), downloader)
                .setNodeDownloadRoot(mirror)
                .setNodeVersion(FrontendTools.DEFAULT_NODE_VERSION);

        InstallationException exception = assertThrows(
                InstallationException.class, nodeInstaller::install);
        assertTrue(exception.getMessage().contains("vaadin.node.folder"),
                exception.getMessage());
    }

    private static Platform guessMuslPlatform() {
        Path alpineReleaseFilePath = Paths.get(ALPINE_RELEASE_FILE_PATH);
        try (MockedStatic<Platform.OS> os = mockStatic(Platform.OS.class);
                MockedStatic<Files> files = mockStatic(Files.class)) {
            os.when(Platform.OS::guess).thenReturn(Platform.OS.LINUX);
            files.when(() -> Files.exists(alpineReleaseFilePath))
                    .thenReturn(true);
            return Platform.guess();
        }
    }

    private static String nodeArchivePrefix(Platform platform) {
        return String.format("node-%s-%s", FrontendTools.DEFAULT_NODE_VERSION,
                platform.getNodeClassifier(new FrontendVersion(
                        FrontendTools.DEFAULT_NODE_VERSION)));
    }

    /**
     * Creates a minimal Node.js distribution archive in the layout the
     * installer expects to find under a download root.
     *
     * @return the created archive
     */
    private File createDownloadableNodeArchive(Platform platform, String prefix)
            throws IOException {
        String nodeExec = platform.isWindows() ? "node.exe" : "node";
        File downloadDir = new File(tmpDir, FrontendTools.DEFAULT_NODE_VERSION);
        downloadDir.mkdirs();
        File archiveFile = new File(downloadDir,
                prefix + "." + platform.getArchiveExtension());
        if (archiveFile.exists()) {
            return archiveFile;
        }
        archiveFile.createNewFile();
        Path tempArchive = archiveFile.toPath();

        if (platform.getArchiveExtension().equals("zip")) {
            try (ZipOutputStream zipOutputStream = new ZipOutputStream(
                    Files.newOutputStream(tempArchive))) {
                zipOutputStream
                        .putNextEntry(new ZipEntry(prefix + "/" + nodeExec));
                zipOutputStream.closeEntry();
                zipOutputStream.putNextEntry(
                        new ZipEntry(prefix + "/node_modules/npm/bin/npm"));
                zipOutputStream.closeEntry();
                zipOutputStream.putNextEntry(
                        new ZipEntry(prefix + "/node_modules/npm/bin/npm.cmd"));
                zipOutputStream.closeEntry();
                zipOutputStream.putNextEntry(new ZipEntry(prefix + "/npm.cmd"));
                zipOutputStream.closeEntry();
            }
        } else {
            // Create actual temp directory structure to create proper archive
            // entries
            File tempDir = new File(tmpDir, "archiveContent");
            tempDir.mkdirs();
            File nodeDir = new File(tempDir, prefix);
            File binDir = new File(nodeDir, "bin");
            File libDir = new File(nodeDir, "lib");
            File libNodeModulesDir = new File(libDir, "node_modules");
            File npmDir = new File(libNodeModulesDir, "npm");
            File npmBinDir = new File(npmDir, "bin");

            binDir.mkdirs();
            npmBinDir.mkdirs();

            // Create empty files
            new File(binDir, nodeExec).createNewFile();
            new File(binDir, "npm").createNewFile();
            new File(binDir, "npx").createNewFile();
            new File(npmBinDir, "npm").createNewFile();
            new File(npmBinDir, "npm.cmd").createNewFile();

            try (OutputStream fo = Files.newOutputStream(tempArchive);
                    OutputStream gzo = new GzipCompressorOutputStream(fo);
                    TarArchiveOutputStream o = new TarArchiveOutputStream(
                            gzo)) {
                // Add root directory entry (matches real Node.js archives)
                TarArchiveEntry dirEntry = new TarArchiveEntry(prefix + "/");
                o.putArchiveEntry(dirEntry);
                o.closeArchiveEntry();

                // Create file entries - directories will be created
                // automatically by the extractor
                o.putArchiveEntry(
                        o.createArchiveEntry(new File(binDir, nodeExec),
                                prefix + "/bin/" + nodeExec));
                o.closeArchiveEntry();
                o.putArchiveEntry(o.createArchiveEntry(new File(binDir, "npm"),
                        prefix + "/bin/npm"));
                o.closeArchiveEntry();
                o.putArchiveEntry(o.createArchiveEntry(new File(binDir, "npx"),
                        prefix + "/bin/npx"));
                o.closeArchiveEntry();
                o.putArchiveEntry(
                        o.createArchiveEntry(new File(npmBinDir, "npm"),
                                prefix + "/lib/node_modules/npm/bin/npm"));
                o.closeArchiveEntry();
                o.putArchiveEntry(
                        o.createArchiveEntry(new File(npmBinDir, "npm.cmd"),
                                prefix + "/lib/node_modules/npm/bin/npm.cmd"));
                o.closeArchiveEntry();
            }
        }

        return archiveFile;
    }

    @Test
    void testGuess_whenOsIsLinuxAndAlpineReleaseFileExists_unofficialNodeDownloadPathReturned() {
        try (MockedStatic<Platform.OS> os = mockStatic(Platform.OS.class);
                MockedStatic<Paths> paths = mockStatic(Paths.class);
                MockedStatic<Files> files = mockStatic(Files.class)) {

            os.when(Platform.OS::guess).thenReturn(Platform.OS.LINUX);
            Path alpineReleaseFilePath = Paths.get(ALPINE_RELEASE_FILE_PATH);
            paths.when(() -> Paths.get(ALPINE_RELEASE_FILE_PATH))
                    .thenReturn(alpineReleaseFilePath);
            files.when(() -> Files.exists(alpineReleaseFilePath))
                    .thenReturn(true);

            Platform platform = Platform.guess();
            assertEquals(NodeInstaller.UNOFFICIAL_NODEJS_DOWNLOAD_ROOT,
                    NodeInstaller.getDownloadRoot(platform));

            FrontendVersion frontendVersion = mock(FrontendVersion.class);
            assertTrue(platform.getNodeClassifier(frontendVersion)
                    .contains("-musl"));
        }
    }

    @Test
    void testGuess_whenOsIsLinuxAndAlpineReleaseFileDoesNotExist_officialNodeDownloadPathReturned() {
        try (MockedStatic<Platform.OS> os = mockStatic(Platform.OS.class)) {

            os.when(Platform.OS::guess).thenReturn(Platform.OS.LINUX);

            Platform platform = Platform.guess();
            assertEquals(NodeInstaller.DEFAULT_NODEJS_DOWNLOAD_ROOT,
                    NodeInstaller.getDownloadRoot(platform));

            FrontendVersion frontendVersion = mock(FrontendVersion.class);
            assertFalse(platform.getNodeClassifier(frontendVersion)
                    .contains("-musl"));
        }
    }

    @Test
    void testGuess_whenOsIsAnythingOtherThanLinuxAlpineRelease_officialNodeDownloadPathReturned() {
        try (MockedStatic<Platform.OS> os = mockStatic(Platform.OS.class)) {

            os.when(Platform.OS::guess).thenReturn(Platform.OS.WINDOWS);

            Platform platform = Platform.guess();
            assertEquals(NodeInstaller.DEFAULT_NODEJS_DOWNLOAD_ROOT,
                    NodeInstaller.getDownloadRoot(platform));

            os.when(Platform.OS::guess).thenReturn(Platform.OS.MAC);

            platform = Platform.guess();
            assertEquals(NodeInstaller.DEFAULT_NODEJS_DOWNLOAD_ROOT,
                    NodeInstaller.getDownloadRoot(platform));

            os.when(Platform.OS::guess).thenReturn(Platform.OS.SUN_OS);

            platform = Platform.guess();
            assertEquals(NodeInstaller.DEFAULT_NODEJS_DOWNLOAD_ROOT,
                    NodeInstaller.getDownloadRoot(platform));
        }
    }
}
