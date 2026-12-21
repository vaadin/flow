/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component.screenorientation;

import java.io.Serializable;

/**
 * The current screen orientation, as reported by
 * {@link ScreenOrientation#orientationSignal()}: both its
 * {@link ScreenOrientationType type} (portrait or landscape, primary or
 * secondary) and its rotation angle.
 *
 * @param type
 *            the screen orientation type; never {@code null}
 * @param angle
 *            how far the screen is rotated from its natural orientation,
 *            clockwise in degrees (typically {@code 0}, {@code 90},
 *            {@code 180}, or {@code 270}). The natural orientation is
 *            device-dependent: on a phone it is usually portrait, on many
 *            tablets and desktops landscape, so the same angle can mean
 *            different orientations on different devices — use {@link #type()}
 *            to reason about the orientation itself.
 * @since 25.2
 */
public record ScreenOrientationData(ScreenOrientationType type,
        int angle) implements Serializable {
}
