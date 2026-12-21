/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.trigger.internal;

import java.io.Serializable;

/**
 * Represents a 2D pixel size with a width and a height.
 *
 * @param width
 *            the width in pixels
 * @param height
 *            the height in pixels
 * @since 25.2
 */
public record Size(int width, int height) implements Serializable {
}
