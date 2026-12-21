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
import java.io.InputStream;

import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.StringUtil;

/**
 * Generate <code>tailwind.js</code> wrapper if it is missing in the generated
 * frontend folder.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @since 25.0
 */
public class TaskGenerateTailwindJs extends AbstractTaskClientGenerator {

    private final File tailwindJs;

    /**
     * Create a task to generate <code>tailwind.css</code> integration file.
     *
     * @param options
     *            the task options
     */
    TaskGenerateTailwindJs(Options options) {
        tailwindJs = new File(options.getFrontendGeneratedFolder(),
                FrontendUtils.TAILWIND_JS);
    }

    @Override
    protected String getFileContent() throws IOException {
        try (InputStream indexStream = getClass()
                .getResourceAsStream(FrontendUtils.TAILWIND_JS)) {
            var template = StringUtil.toUTF8String(indexStream);
            return template;
        }
    }

    @Override
    protected File getGeneratedFile() {
        return tailwindJs;
    }

    @Override
    protected boolean shouldGenerate() {
        return true;
    }
}
