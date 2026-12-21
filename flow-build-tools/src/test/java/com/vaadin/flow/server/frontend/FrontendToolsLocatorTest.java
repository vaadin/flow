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
import java.util.Optional;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class FrontendToolsLocatorTest {
    private final FrontendToolsLocator locator = new FrontendToolsLocator();

    @Test
    void toolLocated() {
        Optional<File> echoLocation = locator.tryLocateTool("mvn");
        assertTrue(echoLocation.isPresent(),
                "Should be able to find 'mvn' binary");
    }

    @Test
    void toolLocated_verificationFailed() {
        assumeFalse(locator.isWindows(), "Cannot run the test on Windows");
        Optional<File> sedLocation = locator.tryLocateTool("sed");
        assertFalse(sedLocation.isPresent(),
                "Sed location should not be available due to lack of '-v' flag support");
    }

    @Test
    void toolNotLocated() {
        Optional<File> unknownToolLocation = locator
                .tryLocateTool("sdhajgsdiasg!");
        assertFalse(unknownToolLocation.isPresent(),
                "Unknown tool should not be found in the system");
    }

    @Test
    void nonExistentTool_notVerified() {
        assertFalse(locator.verifyTool(new File("whatever!")),
                "Non-existent tool should not be a valid one");
    }
}
