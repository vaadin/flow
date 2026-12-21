/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.page;

import java.io.Serializable;

/**
 * Represents the size of the browser window.
 *
 * @param width
 *            the window width in pixels
 * @param height
 *            the window height in pixels
 *
 * @author Vaadin Ltd
 * @since 25.1
 */
public record WindowSize(int width, int height) implements Serializable {
}
