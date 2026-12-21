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
import java.net.URI;

import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.server.frontend.installer.InstallationException;
import com.vaadin.flow.server.frontend.installer.NodeInstaller;
import com.vaadin.flow.server.frontend.installer.ProxyConfig;

/**
 * Test helper utilities for FrontendTools tests.
 */
public class FrontendToolsTestHelper {

    /**
     * Install node and npm to a specific directory without using NodeResolver.
     * This is a test utility that unconditionally installs the specified
     * version.
     *
     * @param installDir
     *            directory where node should be installed
     * @param proxies
     *            list of proxy configurations
     * @param nodeVersion
     *            node version to install
     * @param downloadRoot
     *            optional download root for downloading node. May be a
     *            filesystem file or a URL see
     *            {@link NodeInstaller#setNodeDownloadRoot(URI)}.
     * @return node installation path, or null if installation failed
     */
    public static String installNode(File installDir,
            java.util.List<ProxyConfig.Proxy> proxies, String nodeVersion,
            URI downloadRoot) {
        NodeInstaller nodeInstaller = new NodeInstaller(installDir, proxies)
                .setNodeVersion(nodeVersion);
        if (downloadRoot != null) {
            nodeInstaller.setNodeDownloadRoot(downloadRoot);
        }

        try {
            nodeInstaller.install();
        } catch (InstallationException e) {
            throw new IllegalStateException("Failed to install Node", e);
        }

        // Compute the path to the installed node executable
        String normalizedVersion = nodeVersion.startsWith("v")
                ? nodeVersion.substring(1)
                : nodeVersion;
        String versionedPath = "node-v" + normalizedVersion;
        String nodeBin = FrontendUtils.isWindows()
                ? versionedPath + "\\node.exe"
                : versionedPath + "/bin/node";
        File nodeExecutable = new File(installDir, nodeBin);
        return nodeExecutable.exists() ? nodeExecutable.getAbsolutePath()
                : null;
    }
}
