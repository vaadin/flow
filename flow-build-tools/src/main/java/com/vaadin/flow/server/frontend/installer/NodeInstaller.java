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

import java.io.EOFException;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.internal.FileIOUtils;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.FrontendVersion;
import com.vaadin.flow.internal.MessageDigestUtil;
import com.vaadin.flow.internal.Pair;
import com.vaadin.flow.internal.Platform;
import com.vaadin.flow.server.Constants;
import com.vaadin.flow.server.InitParameters;
import com.vaadin.frontendtools.installer.ArchiveExtractionException;
import com.vaadin.frontendtools.installer.ArchiveExtractor;
import com.vaadin.frontendtools.installer.DefaultArchiveExtractor;
import com.vaadin.frontendtools.installer.VerificationException;

/**
 * Node installation class.
 * <p>
 * Derived from eirslett/frontend-maven-plugin
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 3.1
 */
public class NodeInstaller {

    public static final String INSTALL_PATH_PREFIX = "/node";

    public static final String SHA_SUMS_FILE = "SHASUMS256.txt";

    public static final String PROVIDED_VERSION = "provided";

    private static final int MAX_DOWNLOAD_ATTEMPS = 5;

    private static final int DOWNLOAD_ATTEMPT_DELAY = 5;
    public static final String ACCEPT_MISSING_SHA = "vaadin.node.download.acceptMissingSHA";
    public static final String DEFAULT_NODEJS_DOWNLOAD_ROOT = "https://nodejs.org/dist/";
    public static final String UNOFFICIAL_NODEJS_DOWNLOAD_ROOT = "https://unofficial-builds.nodejs.org/download/release/";

    private final Object lock = new Object();

    private String npmVersion = PROVIDED_VERSION;
    private String nodeVersion;
    private URI nodeDownloadRoot;
    private String userName;
    private String password;

    private final File installDirectory;
    private final Platform platform;

    private final ArchiveExtractor archiveExtractor;

    private final FileDownloader fileDownloader;

    /**
     * Create NodeInstaller with default extractor and downloader and guess
     * platform.
     *
     * @param installDirectory
     *            installation directory
     * @param proxies
     *            list of proxies
     */
    public NodeInstaller(File installDirectory,
            List<ProxyConfig.Proxy> proxies) {
        this(installDirectory, Platform.guess(), proxies);
    }

    /**
     * Create NoodeInstaller with default extractor and downloader.
     *
     * @param installDirectory
     *            installation directory
     * @param platform
     *            platform information
     * @param proxies
     *            list of proxies
     */
    public NodeInstaller(File installDirectory, Platform platform,
            List<ProxyConfig.Proxy> proxies) {
        this(installDirectory, platform, new DefaultArchiveExtractor(),
                new DefaultFileDownloader(new ProxyConfig(proxies)));
    }

    /**
     * Initialize a new NodeInstaller.
     *
     * @param installDirectory
     *            installation directory
     * @param platform
     *            platform information
     * @param archiveExtractor
     *            archive extractor
     * @param fileDownloader
     *            file downloader
     */
    public NodeInstaller(File installDirectory, Platform platform,
            ArchiveExtractor archiveExtractor, FileDownloader fileDownloader) {
        this.installDirectory = installDirectory;
        this.platform = platform;
        this.archiveExtractor = archiveExtractor;
        this.fileDownloader = fileDownloader;
    }

    /**
     * Set the node version to install. (given as "v16.0.0")
     *
     * @param nodeVersion
     *            version string
     * @return this
     */
    public NodeInstaller setNodeVersion(String nodeVersion) {
        this.nodeVersion = nodeVersion;
        return this;
    }

    /**
     * Set a custom download root.
     * <p>
     * This should be a url or directory under which we can find a directory
     * {@link #nodeVersion} and there should then exist the archived node
     * packages. For instance for v16.0.0 we should have under nodeDownloadRoot:
     * ./v16.0.0/node-v16.0.0-linux-x64.tar.xz
     * ./v16.0.0/node-v16.0.0-darwin-x64.tar.gz
     * ./v16.0.0/node-v16.0.0-win-x64.zip ./v16.0.0/node-v16.0.0-win-x86.zip
     *
     * @param nodeDownloadRoot
     *            custom download root
     * @return this
     */
    public NodeInstaller setNodeDownloadRoot(URI nodeDownloadRoot) {
        this.nodeDownloadRoot = nodeDownloadRoot;
        return this;
    }

    /**
     * Set user name to use.
     *
     * @param userName
     *            user name
     * @return this
     */
    public NodeInstaller setUserName(String userName) {
        this.userName = userName;
        return this;
    }

    /**
     * Set password to use.
     *
     * @param password
     *            password
     * @return this
     */
    public NodeInstaller setPassword(String password) {
        this.password = password;
        return this;
    }

    private boolean npmProvided() throws InstallationException {
        if (PROVIDED_VERSION.equals(npmVersion)) {
            if (Integer.parseInt(
                    nodeVersion.replace("v", "").split("[.]")[0]) < 4) {
                throw new InstallationException("npm version is '" + npmVersion
                        + "' but Node didn't include npm prior to v4.0.0");
            }
            return true;
        }
        return false;
    }

    /**
     * Install node and npm. This method unconditionally downloads and installs
     * the specified node version without checking if it already exists. Use
     * NodeResolver to check for existing installations before calling this.
     *
     * @throws InstallationException
     *             exception thrown when installation fails
     */
    public void install() throws InstallationException {
        // use lock object for a synchronized block
        synchronized (lock) {
            // If no download root defined use default root
            if (nodeDownloadRoot == null) {
                nodeDownloadRoot = URI.create(getDownloadRoot(platform));
            }

            getLogger().info("Installing node version {}", nodeVersion);
            if (!nodeVersion.startsWith("v")) {
                getLogger().warn(
                        "Node version does not start with naming convention 'v'. "
                                + "If download fails please add 'v' to the version string.");
            }
            InstallData data = new InstallData(nodeVersion, nodeDownloadRoot,
                    platform);
            installNode(data);

        }
    }

    private void installNode(InstallData data) throws InstallationException {
        try {

            downloadFileIfMissing(data.getDownloadUrl(), data.getArchive(),
                    userName, password);

            extractFile(data.getArchive(), data.getTmpDirectory());

            // The extracted distribution is all that is needed from here on,
            // so the archive is always removed to keep it from filling up the
            // install directory
            FileIOUtils.deleteQuietly(data.getArchive());
        } catch (DownloadException e) {
            throw new InstallationException(
                    "Node.js download failed. This may be due to loss of internet connection.\n"
                            + "If you are behind a proxy server you should configure your proxy settings.\n"
                            + "Verify connection and proxy settings or follow the https://nodejs.org/en/download/ guide to install Node.js globally.",
                    e);
        } catch (ArchiveExtractionException e) {
            throw new InstallationException(
                    "Could not extract the Node archive", e);
        }

        try {
            if (platform.isWindows()) {
                installNodeWindows(data);
            } else {
                installNodeUnix(data);
            }
        } catch (IOException e) {
            throw new InstallationException("Could not install Node", e);
        }

        getLogger().info("Local node installation successful.");
    }

    private void installNodeUnix(InstallData data)
            throws InstallationException, IOException {

        File extractedNodeDir = new File(data.getTmpDirectory(),
                data.getNodeFilename());

        // Verify the extraction created the expected directory
        if (!extractedNodeDir.exists() || !extractedNodeDir.isDirectory()) {
            throw new FileNotFoundException(
                    "Could not find the extracted Node.js directory at "
                            + extractedNodeDir);
        }

        // Verify the node binary exists in the extracted archive
        File nodeBinary = new File(extractedNodeDir,
                "bin" + File.separator + data.getNodeExecutable());

        if (!nodeBinary.exists()) {
            throw new FileNotFoundException(
                    "Could not find the downloaded Node.js binary in "
                            + nodeBinary);
        }

        File destinationDirectory = getNodeInstallDirectory();

        // Copy the entire Node.js distribution as-is, overwriting any existing
        // files
        getLogger().info(
                "Installing complete Node.js distribution from {} to {}",
                extractedNodeDir, destinationDirectory);
        FileIOUtils.copyDirectory(extractedNodeDir, destinationDirectory);

        // Make the node binary and npm scripts executable
        File installedNodeBinary = new File(destinationDirectory,
                "bin" + File.separator + data.getNodeExecutable());
        if (!installedNodeBinary.setExecutable(true, false)) {
            throw new InstallationException(
                    "Could not install Node: Was not allowed to make "
                            + installedNodeBinary + " executable.");
        }

        // Make npm and npx scripts executable
        makeScriptExecutable(destinationDirectory, "bin/npm");
        makeScriptExecutable(destinationDirectory, "bin/npx");
        makeScriptExecutable(destinationDirectory, "bin/corepack");

        deleteTempDirectory(data.getTmpDirectory());
    }

    private void makeScriptExecutable(File baseDirectory, String scriptPath) {
        File scriptFile = new File(baseDirectory, scriptPath);
        if (scriptFile.exists()) {
            boolean success = scriptFile.setExecutable(true, false);
            if (!success) {
                getLogger().debug("Failed to make '{}' executable.",
                        scriptFile.toPath());
            }
        }
    }

    private void installNodeWindows(InstallData data)
            throws InstallationException, IOException {

        File extractedNodeDir = new File(data.getTmpDirectory(),
                data.getNodeFilename());

        // Verify the node binary exists in the extracted archive
        File nodeBinary = new File(extractedNodeDir, data.getNodeExecutable());
        if (!nodeBinary.exists()) {
            throw new FileNotFoundException(
                    "Could not find the downloaded Node.js binary in "
                            + nodeBinary);
        }

        File destinationDirectory = getNodeInstallDirectory();

        // Copy the entire Node.js distribution as-is, overwriting any existing
        // files
        getLogger().info(
                "Installing complete Node.js distribution from {} to {}",
                extractedNodeDir, destinationDirectory);
        FileIOUtils.copyDirectory(extractedNodeDir, destinationDirectory);

        deleteTempDirectory(data.getTmpDirectory());
    }

    public String getInstallDirectory() {
        return getInstallDirectoryFile().getPath();
    }

    private File getInstallDirectoryFile() {
        return new File(installDirectory, getVersionedInstallPath());
    }

    private String getVersionedInstallPath() {
        if (nodeVersion == null || PROVIDED_VERSION.equals(nodeVersion)) {
            return INSTALL_PATH_PREFIX;
        }
        return INSTALL_PATH_PREFIX + "-" + nodeVersion;
    }

    private File getNodeInstallDirectory() {
        File nodeInstallDirectory = getInstallDirectoryFile();
        if (!nodeInstallDirectory.exists()) {
            getLogger().debug("Creating install directory {}",
                    nodeInstallDirectory);
            boolean success = nodeInstallDirectory.mkdirs();
            if (!success) {
                getLogger().debug("Failed to create install directory");
            }
        }
        return nodeInstallDirectory;
    }

    /**
     * Deletes the directory the archive was unpacked into. Node.js has been
     * installed by then, so a failure only leaves files behind and does not
     * fail the installation. On Windows another process, such as a virus
     * scanner checking the unpacked files, often still holds a file open.
     */
    private void deleteTempDirectory(File tmpDirectory) {
        if (tmpDirectory != null && tmpDirectory.exists()) {
            getLogger().debug("Deleting temporary directory {}", tmpDirectory);
            try {
                FileIOUtils.delete(tmpDirectory);
            } catch (IOException e) {
                // The message of the exception itself asks to run the build
                // again, which is not needed as Node.js is installed
                Throwable reason = e.getCause() != null ? e.getCause() : e;
                getLogger().warn(
                        "Node.js was installed, but its temporary directory {} "
                                + "could not be deleted: {}. It can be deleted "
                                + "by hand once no process uses it.",
                        tmpDirectory, reason.toString());
                getLogger().debug("Failed to delete temporary directory {}",
                        tmpDirectory, e);
            }
        }
    }

    private void extractFile(File archive, File destinationDirectory)
            throws ArchiveExtractionException {
        long size;
        try {
            size = Files.size(archive.toPath());
        } catch (IOException e) {
            throw new ArchiveExtractionException(
                    "Error determining archive size", e);
        }
        try {
            getLogger().info("Unpacking {} ({} bytes) into {}", archive, size,
                    destinationDirectory);
            archiveExtractor.extract(archive, destinationDirectory);
        } catch (ArchiveExtractionException e) {
            if (e.getCause() instanceof EOFException) {
                // https://github.com/eirslett/frontend-maven-plugin/issues/794
                // The downloading was probably interrupted and archive file is
                // incomplete:
                // delete it to retry from scratch
                getLogger().error(
                        "The archive file {} is corrupted and will be deleted. "
                                + "Please run the application again.",
                        archive.getPath());
                removeArchiveFile(archive);
                try {
                    FileIOUtils.delete(destinationDirectory);
                } catch (IOException ioe) {
                    getLogger().error("Failed to remove target directory '{}'",
                            destinationDirectory, ioe);
                }
            } else {
                removeArchiveFile(archive);
            }

            throw e;
        }
    }

    private static void removeArchiveFile(File archive) {
        try {
            FileIOUtils.delete(archive);
        } catch (IOException e) {
            getLogger().error("{} The archive file has to be removed before "
                    + "the application can be run.", e.getMessage(), e);
        }
    }

    private void downloadFileIfMissing(URI downloadUrl, File destination,
            String userName, String password)
            throws DownloadException, InstallationException {
        if (!destination.exists()) {
            getLogger().info("Downloading {} to {}", downloadUrl, destination);
            for (int i = 0; i < MAX_DOWNLOAD_ATTEMPS; i++) {
                try {
                    fileDownloader.download(downloadUrl, destination, userName,
                            password, null);

                    verifyArchive(destination);
                    return;
                } catch (InstallationException e) {
                    // A different archive of the default version is served,
                    // so downloading it again won't help
                    removeArchiveFile(destination);
                    throw e;
                } catch (DownloadException e) {
                    if (i == MAX_DOWNLOAD_ATTEMPS - 1) {
                        removeArchiveFile(destination);
                        throw e;
                    }

                    getLogger().debug("Error during downloading " + downloadUrl,
                            e);
                    getLogger().warn("Download failed, retrying in "
                            + DOWNLOAD_ATTEMPT_DELAY + "s...");
                    try {
                        Thread.sleep(DOWNLOAD_ATTEMPT_DELAY * 1000);
                    } catch (InterruptedException e1) {
                        Thread.currentThread().interrupt();
                    }
                } catch (VerificationException ve) {
                    getLogger().warn(
                            "SHA256 verification of downloaded node archive failed.");
                    if (i == MAX_DOWNLOAD_ATTEMPS - 1) {
                        removeArchiveFile(destination);
                        throw new DownloadException(
                                "Failed to download node matching SHA256.");
                    }
                }
            }
        } else {
            try {
                verifyArchive(destination);
            } catch (VerificationException | InstallationException e) {
                // Possibly left over from an interrupted download
                removeArchiveFile(destination);
                downloadFileIfMissing(downloadUrl, destination, userName,
                        password);
            }
        }
    }

    private void verifyArchive(File archive) throws DownloadException,
            VerificationException, InstallationException {
        try {
            URI shaSumsURL = nodeDownloadRoot
                    .resolve(nodeVersion + "/" + SHA_SUMS_FILE);
            if ("file".equalsIgnoreCase(shaSumsURL.getScheme())) {
                // The file is local so it can't be expected to have a SHA file
                return;
            }

            // Checksums shipped with Flow are trusted over the ones served by
            // the download root, so a mirror can't swap the default version.
            // Musl builds come from unofficial-builds, which has its own
            // checksums for archives also named like official ones.
            String archiveTargetSHA256 = (platform.isNodeSupportExperimental()
                    ? DefaultNodeChecksums.UNOFFICIAL_CHECKSUMS
                    : DefaultNodeChecksums.CHECKSUMS).get(archive.getName());
            boolean shippedChecksum = archiveTargetSHA256 != null;
            if (!shippedChecksum) {
                archiveTargetSHA256 = downloadChecksum(shaSumsURL, archive);
                if (archiveTargetSHA256 == null) {
                    return;
                }
            }

            String archiveSHA256 = MessageDigestUtil
                    .sha256Hex(Files.readAllBytes(archive.toPath()));

            if (shippedChecksum && !archiveSHA256.equals(archiveTargetSHA256)) {
                throw new InstallationException(String.format(
                        "The Node.js archive downloaded from %s does not match the checksum shipped with Vaadin for %s: expected SHA256 [%s], got [%s]. "
                                + "Only the Node.js archives published by nodejs.org and its unofficial-builds are installed. To use a custom Node.js build, install it separately and point to its folder with the '%s' property.",
                        nodeDownloadRoot, archive.getName(),
                        archiveTargetSHA256, archiveSHA256,
                        Constants.VAADIN_PREFIX + InitParameters.NODE_FOLDER));
            }
            if (!archiveSHA256.equals(archiveTargetSHA256)) {
                getLogger().error(
                        "Expected SHA256 [{}] for downloaded node archive, got [{}]",
                        archiveTargetSHA256, archiveSHA256);
                throw new VerificationException(
                        "SHA256 sums did not match for downloaded node");
            }
        } catch (IOException e) {
            throw new VerificationException("Failed to validate archive hash.",
                    e);
        }
    }

    /**
     * Downloads the checksum of the archive from the download root.
     *
     * @return the expected checksum, {@code "-1"} if the archive is not listed
     *         or {@code null} if the checksums could not be downloaded and
     *         {@link #ACCEPT_MISSING_SHA} allows skipping the verification
     */
    private String downloadChecksum(URI shaSumsURL, File archive)
            throws DownloadException, IOException {
        File shaSums = new File(installDirectory, "node-" + SHA_SUMS_FILE);

        getLogger().debug("Downloading {} to {}", shaSumsURL, shaSums);

        try {
            fileDownloader.download(shaSumsURL, shaSums, userName, password,
                    null);
        } catch (DownloadException e) {
            if (Boolean.getBoolean(ACCEPT_MISSING_SHA)) {
                getLogger().warn(
                        "Could not verify SHA256 sum of downloaded node in {}. Accepting missing checksum verification as set in '{}' system property.",
                        archive, ACCEPT_MISSING_SHA);
                return null;
            } else {
                getLogger().info(
                        "Download of {} failed. If failure persists, use system property '{}' to skip verification or download node manually.",
                        SHA_SUMS_FILE, ACCEPT_MISSING_SHA);
                throw e;
            }
        }

        try {
            return parseChecksums(Files.readAllLines(shaSums.toPath()))
                    .getOrDefault(archive.getName(), "-1");
        } finally {
            FileIOUtils.deleteQuietly(shaSums);
        }
    }

    /**
     * Parses the lines of a {@value #SHA_SUMS_FILE} file into a map from file
     * name to its SHA-256 checksum.
     *
     * @param lines
     *            lines in the {@code <checksum>  <file name>} format
     * @return checksums by file name
     */
    static Map<String, String> parseChecksums(List<String> lines) {
        Map<String, String> checksums = new HashMap<>();
        for (String line : lines) {
            String[] parts = line.trim().split("\\s+", 2);
            if (parts.length == 2) {
                checksums.put(parts[1], parts[0]);
            }
        }
        return checksums;
    }

    /**
     * Checksums of the
     * {@link com.vaadin.flow.server.frontend.FrontendTools#DEFAULT_NODE_VERSION}
     * archives from {@value #DEFAULT_NODEJS_DOWNLOAD_ROOT} and
     * {@value #UNOFFICIAL_NODEJS_DOWNLOAD_ROOT}, downloaded by
     * {@code scripts/updateNodeChecksums.sh}.
     */
    static final class DefaultNodeChecksums {
        static final String RESOURCE = "default-node-" + SHA_SUMS_FILE;
        static final String UNOFFICIAL_RESOURCE = "default-node-unofficial-"
                + SHA_SUMS_FILE;

        static final Map<String, String> CHECKSUMS = load(RESOURCE);
        static final Map<String, String> UNOFFICIAL_CHECKSUMS = load(
                UNOFFICIAL_RESOURCE);

        private DefaultNodeChecksums() {
        }

        private static Map<String, String> load(String resource) {
            try (InputStream stream = NodeInstaller.class
                    .getResourceAsStream(resource)) {
                if (stream == null) {
                    throw new IllegalStateException(
                            "Missing resource " + resource);
                }
                return Map
                        .copyOf(parseChecksums(new String(stream.readAllBytes(),
                                StandardCharsets.UTF_8).lines().toList()));
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to read " + resource, e);
            }
        }
    }

    private static FrontendVersion getVersion(String tool,
            List<String> versionCommand) throws InstallationException {
        try {
            Process process = FrontendUtils.createProcessBuilder(versionCommand)
                    .start();
            CompletableFuture<Pair<String, String>> streamConsumer = FrontendUtils
                    .consumeProcessStreams(process);
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new IOException("Process exited with non 0 exit code. ("
                        + exitCode + ")");
            }
            String version;
            try {
                version = streamConsumer.get(1, TimeUnit.SECONDS).getFirst();
            } catch (ExecutionException | TimeoutException e) {
                getLogger().debug("Cannot read {} version", tool, e);
                version = "";
            }
            return FrontendUtils.parseFrontendVersion(version);
        } catch (InterruptedException | IOException e) {
            throw new InstallationException(String.format(
                    "Unable to detect version of %s. %s", tool,
                    "Using command " + String.join(" ", versionCommand)), e);
        }
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger("NodeInstaller");
    }

    private class InstallData {
        String nodeFilename;
        URI downloadUrl;
        File tmpDirectory;
        File archive;
        String nodeExecutable;

        InstallData(String nodeVersion, URI nodeDownloadRoot,
                Platform platform) {
            nodeFilename = getLongNodeFilename(nodeVersion);
            downloadUrl = nodeDownloadRoot
                    .resolve(getNodeDownloadFilename(nodeVersion));
            tmpDirectory = getTempDirectory();
            archive = resolveArchive("node", nodeVersion,
                    platform.getNodeClassifier(
                            new FrontendVersion(nodeVersion)),
                    platform.getArchiveExtension());
            nodeExecutable = platform.isWindows() ? "node.exe" : "node";
        }

        public String getNodeFilename() {
            return nodeFilename;
        }

        public URI getDownloadUrl() {
            return downloadUrl;
        }

        public File getTmpDirectory() {
            return tmpDirectory;
        }

        public File getArchive() {
            return archive;
        }

        public String getNodeExecutable() {
            return nodeExecutable;
        }

        private File getTempDirectory() {
            File temporaryDirectory = new File(getNodeInstallDirectory(),
                    "tmp");
            if (!temporaryDirectory.exists()) {
                getLogger().debug("Creating temporary directory {}",
                        temporaryDirectory);
                boolean success = temporaryDirectory.mkdirs();
                if (!success) {
                    getLogger().debug("Failed to create temporary directory");
                }
            }
            return temporaryDirectory;
        }

        private String getNodeDownloadFilename(String nodeVersion) {
            return nodeVersion + "/" + getLongNodeFilename(nodeVersion) + "."
                    + platform.getOs().getArchiveExtension();
        }

        private String getLongNodeFilename(String nodeVersion) {
            return "node-" + nodeVersion + "-" + platform
                    .getNodeClassifier(new FrontendVersion(nodeVersion));
        }

        /**
         * Build archive file name and return archive file target location.
         *
         * @param name
         *            archive name
         * @param nodeVersion
         *            node version
         * @param classifier
         *            optional classifier
         * @param archiveExtension
         *            archive extension
         * @return archive {@link File} for archive
         */
        private File resolveArchive(String name, String nodeVersion,
                String classifier, String archiveExtension) {
            if (!installDirectory.exists()) {
                installDirectory.mkdirs();
            }

            StringBuilder filename = new StringBuilder().append(name)
                    .append("-").append(nodeVersion);
            if (classifier != null) {
                filename.append("-").append(classifier);
            }
            filename.append(".").append(archiveExtension);
            return new File(installDirectory, filename.toString());
        }
    }

    /**
     * Get the download root for the given platform.
     * 
     * @param platform
     *            platform to get download root for
     * @return the download root URL for the platform
     * @since 25.1
     */
    public static String getDownloadRoot(Platform platform) {
        if (platform.isNodeSupportExperimental()) {
            return UNOFFICIAL_NODEJS_DOWNLOAD_ROOT;
        }
        return DEFAULT_NODEJS_DOWNLOAD_ROOT;
    }
}
