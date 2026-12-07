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
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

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

import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.FrontendVersion;
import com.vaadin.flow.internal.Platform;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.flow.server.frontend.NodeResolver.ActiveNodeInstallation;
import com.vaadin.flow.testutil.FrontendStubs;

import static com.vaadin.flow.server.frontend.NodeInstallation.LAST_USED_FILE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * Covers how {@link NodeResolver} treats the installations in
 * {@code ~/.vaadin}, both the one it takes into use and the ones it cleans up.
 */
class NodeResolverTest {

    private static final String VERSION = "v24.19.0";

    private static final File GLOBAL_NODE_FOLDER = new File("/opt/node/bin");

    private static final Instant LONG_AGO = Instant.now()
            .minus(Duration.ofDays(400));
    private static final Instant RECENTLY = Instant.now()
            .minus(Duration.ofDays(3));

    @TempDir
    File vaadinHome;

    @TempDir
    File downloadRoot;

    @BeforeEach
    void requireShellStubs() {
        assumeFalse(FrontendUtils.isWindows(),
                "The node stub is a shell script, so it cannot be executed on Windows");
    }

    @Test
    void resolve_existingInstallation_isUsedWithoutInstalling()
            throws IOException {
        NodeInstallation installation = stubInstallation(VERSION);

        ActiveNodeInstallation active = resolve(VERSION);

        assertEquals(installation.getNodeExecutable().getAbsolutePath(),
                active.nodeExecutable());
        assertEquals(installation.getNpmCliScript().getAbsolutePath(),
                active.npmCliScript());
        assertEquals("24.19.0", active.nodeVersion());
    }

    @Test
    void resolve_existingInstallation_lastUsedMarkerIsRefreshed()
            throws IOException {
        NodeInstallation installation = stubInstallation(VERSION);
        Files.writeString(
                new File(installation.getDirectory(), LAST_USED_FILE).toPath(),
                LONG_AGO.toString(), StandardCharsets.UTF_8);

        resolve(VERSION);

        assertTrue(
                installation.getLastUsed().orElseThrow()
                        .isAfter(Instant.now().minus(Duration.ofMinutes(5))),
                "Taking an existing installation into use should refresh its last-used marker");
    }

    @Test
    void resolve_newVersionInstalled_installationsUnusedForOverSixMonthsAreRemoved()
            throws IOException {
        NodeInstallation stale = pruningCandidate("node-v20.0.0", LONG_AGO);
        NodeInstallation recent = pruningCandidate("node-v22.0.0", RECENTLY);
        prepareDownloadableNode(VERSION);

        ActiveNodeInstallation active = resolve(VERSION);

        NodeInstallation installed = NodeInstallation.forVersion(vaadinHome,
                VERSION);
        assertEquals(installed.getNodeExecutable().getAbsolutePath(),
                active.nodeExecutable());
        assertTrue(installed.getLastUsed().isPresent(),
                "A freshly installed version should be marked as used");
        assertFalse(stale.getDirectory().exists(),
                "An installation unused for over 6 months should be removed once a new version is installed");
        assertTrue(recent.getDirectory().isDirectory(),
                "A recently used installation should be kept");
    }

    @Test
    void resolve_whileAnotherBuildInstalls_waitsAndUsesItsInstallation()
            throws Exception {
        LockFile otherBuild = lockInstallOf(VERSION);
        otherBuild.acquire();
        // The other build is in the middle of copying, so the binary is
        // already there. Nothing is downloadable, so installing again would
        // fail.
        NodeInstallation installation = stubInstallation(VERSION);
        CompletableFuture<ActiveNodeInstallation> resolved = CompletableFuture
                .supplyAsync(() -> resolve(VERSION));

        Thread.sleep(200);
        assertFalse(resolved.isDone(),
                "Resolving should wait while another build is installing, even when the binary is already there");
        otherBuild.release();

        assertEquals(installation.getNodeExecutable().getAbsolutePath(),
                resolved.get(30, TimeUnit.SECONDS).nodeExecutable());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void resolve_incompleteInstallation_isInstalledAgain(boolean npmCliCopied)
            throws IOException {
        NodeInstallation partlyCopied = stubInstallation(VERSION);
        File npmCli = partlyCopied.getNpmCliScript();
        if (npmCliCopied) {
            // Died after npm-cli.js but before the rest of npm
            Files.writeString(
                    new File(partlyCopied.getDirectory(),
                            NodeInstallation.INSTALLING_FILE).toPath(),
                    "", StandardCharsets.UTF_8);
            Files.writeString(npmCli.toPath(), "partly copied",
                    StandardCharsets.UTF_8);
        } else {
            // Died before npm, as an older Flow version without a marker
            assertTrue(npmCli.delete());
        }
        prepareDownloadableNode(VERSION);

        ActiveNodeInstallation active = resolve(VERSION);

        assertEquals("", Files.readString(npmCli.toPath()),
                "Installing again should replace the partly copied npm");
        assertFalse(partlyCopied.isIncomplete(),
                "A completed install should no longer be marked incomplete");
        assertEquals(npmCli.getAbsolutePath(), active.npmCliScript());
    }

    @Test
    void resolve_whileAnotherBuildInstallsOtherVersion_installsWithoutWaiting()
            throws Exception {
        LockFile otherBuild = lockInstallOf("v22.0.0");
        otherBuild.acquire();
        prepareDownloadableNode(VERSION);
        try {
            ActiveNodeInstallation active = assertTimeoutPreemptively(
                    Duration.ofSeconds(30), () -> resolve(VERSION));

            assertEquals(
                    NodeInstallation.forVersion(vaadinHome, VERSION)
                            .getNodeExecutable().getAbsolutePath(),
                    active.nodeExecutable());
        } finally {
            otherBuild.release();
        }
    }

    private LockFile lockInstallOf(String version) {
        return new LockFile(NodeInstallation.forVersion(vaadinHome, version)
                .getInstallLockFile().toPath(), "test");
    }

    @Test
    void globalNode_versionsInTheSupportedRangeAreAccepted() {
        NodeResolver resolver = resolver(VERSION);

        assertTrue(resolver.isSupportedGlobalVersion(
                FrontendTools.SUPPORTED_NODE_VERSION, GLOBAL_NODE_FOLDER),
                "The minimum supported version should be accepted");
        assertTrue(
                resolver.isSupportedGlobalVersion(new FrontendVersion(
                        FrontendTools.MAX_SUPPORTED_NODE_MAJOR_VERSION, 99, 0),
                        GLOBAL_NODE_FOLDER),
                "A later release of the maximum supported major version should be accepted");
        assertTrue(
                resolver.isSupportedGlobalVersion(new FrontendVersion(26, 0, 0),
                        GLOBAL_NODE_FOLDER),
                "Node.js 26, the long-term support line after 24, should be accepted");
    }

    @Test
    void globalNode_versionOlderThanMinimumIsRejected() {
        NodeResolver resolver = resolver(VERSION);
        int minimumMajor = FrontendTools.SUPPORTED_NODE_VERSION
                .getMajorVersion();

        assertFalse(
                resolver.isSupportedGlobalVersion(
                        new FrontendVersion(minimumMajor - 1, 99, 0),
                        GLOBAL_NODE_FOLDER),
                "A version older than the minimum should be rejected");
    }

    @Test
    void globalNode_oddMajorVersionInTheSupportedRange_warnsHowToUseItAnyway() {
        int oddMajor = FrontendTools.MAX_SUPPORTED_NODE_MAJOR_VERSION - 1;
        Logger logger = spy(Logger.class);

        rejectGlobalVersion(oddMajor, logger);

        ArgumentCaptor<String> format = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor
                .forClass(Object[].class);
        verify(logger).warn(format.capture(), arguments.capture());
        assertTellsHowToUseGlobalNode(format, arguments, oddMajor);
    }

    @Test
    void globalNode_newerThanMaximumWithoutInstalledNode_warnsHowToUseItAnyway() {
        // The next even major version, as an odd one is rejected anyway
        int newerMajor = FrontendTools.MAX_SUPPORTED_NODE_MAJOR_VERSION + 2;
        Logger logger = spy(Logger.class);

        rejectGlobalVersion(newerMajor, logger);

        ArgumentCaptor<String> format = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor
                .forClass(Object[].class);
        verify(logger).warn(format.capture(), arguments.capture());
        assertTellsHowToUseGlobalNode(format, arguments, newerMajor);
    }

    @Test
    void globalNode_newerThanMaximumWithInstalledNode_isNotWarnedAbout()
            throws IOException {
        stubInstallation(VERSION);
        // The next even major version, as an odd one is rejected anyway
        int newerMajor = FrontendTools.MAX_SUPPORTED_NODE_MAJOR_VERSION + 2;
        Logger logger = spy(Logger.class);

        rejectGlobalVersion(newerMajor, logger);

        verify(logger, never()).warn(anyString(), any(Object[].class));
        ArgumentCaptor<String> format = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor
                .forClass(Object[].class);
        verify(logger).info(format.capture(), arguments.capture());
        assertTellsHowToUseGlobalNode(format, arguments, newerMajor);
    }

    private static void assertTellsHowToUseGlobalNode(
            ArgumentCaptor<String> format, ArgumentCaptor<Object[]> arguments,
            int major) {
        String message = MessageFormatter
                .arrayFormat(format.getValue(), arguments.getValue())
                .getMessage();
        assertTrue(message.contains("version " + major + ".x"),
                "The message should name the global Node.js version: "
                        + message);
        assertTrue(
                message.contains("set the '" + Constants.VAADIN_PREFIX
                        + InitParameters.NODE_FOLDER + "' property"),
                "The message should tell how to use the global Node.js anyway: "
                        + message);
        assertTrue(message.endsWith(GLOBAL_NODE_FOLDER.getAbsolutePath()),
                "The message should name the global Node.js folder: "
                        + message);
    }

    private void rejectGlobalVersion(int major, Logger logger) {
        NodeResolver resolver = resolver(VERSION);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory
                    .when(() -> LoggerFactory.getLogger(NodeResolver.class))
                    .thenReturn(logger);
            assertFalse(resolver.isSupportedGlobalVersion(
                    new FrontendVersion(major, 0, 0), GLOBAL_NODE_FOLDER));
        }
    }

    private ActiveNodeInstallation resolve(String nodeVersion) {
        return resolver(nodeVersion).resolve();
    }

    private NodeResolver resolver(String nodeVersion) {
        return new NodeResolver(vaadinHome.getAbsolutePath(), nodeVersion,
                downloadRoot.toURI(), true, List.of(), null);
    }

    /**
     * Creates an installation that is only there to be considered for removal,
     * of a version too old to be picked as a fallback.
     */
    private NodeInstallation pruningCandidate(String name, Instant lastUsed)
            throws IOException {
        File directory = new File(vaadinHome, name);
        assertTrue(new File(directory, "bin").mkdirs());
        Files.writeString(new File(directory, LAST_USED_FILE).toPath(),
                lastUsed.toString(), StandardCharsets.UTF_8);
        return new NodeInstallation(directory);
    }

    /**
     * Writes an archive holding a minimal Node.js distribution into the
     * download root, in the layout the installer downloads from.
     */
    private void prepareDownloadableNode(String version) throws IOException {
        Platform platform = Platform.guess();
        String prefix = "node-" + version + "-"
                + platform.getNodeClassifier(new FrontendVersion(version));
        File versionDirectory = new File(downloadRoot, version);
        assertTrue(versionDirectory.mkdirs());
        File archive = new File(versionDirectory,
                prefix + "." + platform.getArchiveExtension());

        String nodeScript = FrontendStubs.ToolStubInfo
                .builder(FrontendStubs.Tool.NODE)
                .withVersion(NodeInstallation.normalizeVersion(version)).build()
                .getScript();

        try (OutputStream out = Files.newOutputStream(archive.toPath());
                OutputStream gzip = new GzipCompressorOutputStream(out);
                TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            writeEntry(tar, prefix + "/bin/node", nodeScript);
            writeEntry(tar, prefix + "/lib/node_modules/npm/bin/npm-cli.js",
                    "");
        }
    }

    private static void writeEntry(TarArchiveOutputStream tar, String name,
            String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        TarArchiveEntry entry = new TarArchiveEntry(name);
        entry.setSize(bytes.length);
        tar.putArchiveEntry(entry);
        tar.write(bytes);
        tar.closeArchiveEntry();
    }

    private NodeInstallation stubInstallation(String version)
            throws IOException {
        return new NodeInstallation(FrontendStubs.createStubVersionedNode(
                version, vaadinHome.getAbsolutePath()));
    }
}
